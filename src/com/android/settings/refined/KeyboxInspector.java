/*
 * Copyright (C) 2026 The Los-Refined Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.settings.refined;

import android.security.trickystore.KeyBoxManager;
import android.util.Base64;
import android.util.Xml;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Local keybox inspection plus an explicit online Google status check. */
final class KeyboxInspector {
    private static final String STATUS_URL =
            "https://android.googleapis.com/attestation/status?encrypted=0";
    private static final String ROOTS_URL = "https://android.googleapis.com/attestation/root";
    private static final long EXPIRY_WARNING_MS = 14L * 24L * 60L * 60L * 1000L;
    private static final int MAX_XML_CHARS = 1024 * 1024;
    private static final int MAX_ENCODED_PAYLOAD_CHARS = (MAX_XML_CHARS * 4 / 3) + 4096;
    private static final int MAX_REMOTE_BYTES = 2 * 1024 * 1024;

    private KeyboxInspector() {}

    enum Status {
        VALID, EXPIRING_SOON, REVOKED, SUSPENDED, EXPIRED, CHAIN_INVALID,
        UNTRUSTED_ROOT, UNVERIFIED
    }

    static final class Report {
        final Status status;
        final String reason;

        Report(Status status, String reason) {
            this.status = status;
            this.reason = reason == null ? "" : reason;
        }
    }

    static final class Summary {
        final int keyCount;
        final int certificateCount;
        final String algorithms;
        final long earliestExpiry;

        Summary(int keyCount, int certificateCount, String algorithms, long earliestExpiry) {
            this.keyCount = keyCount;
            this.certificateCount = certificateCount;
            this.algorithms = algorithms;
            this.earliestExpiry = earliestExpiry;
        }
    }

    private static final class KeyChain {
        final String algorithm;
        final List<X509Certificate> certificates;

        KeyChain(String algorithm, List<X509Certificate> certificates) {
            this.algorithm = algorithm;
            this.certificates = certificates;
        }
    }

    static String decode(String payload) {
        if (payload == null || payload.trim().isEmpty()) return null;
        if (payload.length() > MAX_ENCODED_PAYLOAD_CHARS) return null;
        String trimmed = sanitize(payload);
        if (isKeyboxXml(trimmed)) return trimmed;
        try {
            byte[] encoded = Base64.decode(trimmed, Base64.DEFAULT);
            String xml = decodeUtf8(encoded).trim();
            xml = sanitize(xml);
            return isKeyboxXml(xml) ? xml : null;
        } catch (IllegalArgumentException e) {
            try {
                String xml = decodeUtf8(Base64.decode(trimmed, Base64.URL_SAFE)).trim();
                xml = sanitize(xml);
                return isKeyboxXml(xml) ? xml : null;
            } catch (Exception ignored) {
                return null;
            }
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    static String hashOf(String xml) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(xml.trim().getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte b : digest) result.append(String.format(Locale.US, "%02x", b));
            return result.toString().substring(0, 24);
        } catch (Exception e) {
            return "unknown";
        }
    }

    static Summary describe(String xml) {
        try {
            List<KeyChain> chains = parseChains(xml);
            if (chains.isEmpty()) return null;
            int certificates = 0;
            long earliest = Long.MAX_VALUE;
            List<String> algorithms = new ArrayList<>();
            for (KeyChain chain : chains) {
                algorithms.add(normalizeAlgorithm(chain.algorithm));
                certificates += chain.certificates.size();
                for (X509Certificate certificate : chain.certificates) {
                    earliest = Math.min(earliest, certificate.getNotAfter().getTime());
                }
            }
            return new Summary(chains.size(), certificates,
                    String.join(", ", algorithms), earliest == Long.MAX_VALUE ? 0 : earliest);
        } catch (Exception e) {
            return null;
        }
    }

    static Report inspect(String xml) {
        final long now = System.currentTimeMillis();
        final List<KeyChain> chains;
        try {
            String validation = KeyBoxManager.validate(xml);
            if (validation != null) {
                return new Report(Status.CHAIN_INVALID, validation);
            }
            List<KeyChain> parsed = parseChains(xml);
            chains = new ArrayList<>(parsed.size());
            for (KeyChain chain : parsed) {
                // KeyBoxManager is authoritative and has already matched each private key to
                // its leaf. Keep the explicit order/signature pass here as a defense-in-depth
                // check for the status UI and to match Evolution-X's chain inspection path.
                List<X509Certificate> ordered = orderChain(chain.certificates);
                verifyOrderedChain(ordered);
                chains.add(new KeyChain(chain.algorithm, ordered));
            }
        } catch (Exception e) {
            return new Report(Status.CHAIN_INVALID, validationFailure(e));
        }
        if (chains.isEmpty()) return new Report(Status.CHAIN_INVALID, "No certificates");

        JSONObject statusEntries = fetchStatusEntries();
        boolean offline = statusEntries == null;
        for (KeyChain chain : chains) {
            for (X509Certificate certificate : chain.certificates) {
                String serialHex = certificate.getSerialNumber().toString(16);
                String serialDec = certificate.getSerialNumber().toString();
                JSONObject entry = statusEntries == null ? null : statusEntries.optJSONObject(serialHex);
                if (entry == null && statusEntries != null) {
                    entry = statusEntries.optJSONObject(serialHex.toUpperCase(Locale.US));
                }
                if (entry == null && statusEntries != null) {
                    entry = statusEntries.optJSONObject(serialDec);
                }
                if (entry == null) continue;
                String state = entry.optString("status", "").toUpperCase(Locale.US);
                String reason = entry.optString("reason", state);
                if ("REVOKED".equals(state)) return new Report(Status.REVOKED, reason);
                if ("SUSPENDED".equals(state)) return new Report(Status.SUSPENDED, reason);
            }
        }

        long earliestExpiry = Long.MAX_VALUE;
        for (KeyChain chain : chains) {
            for (X509Certificate certificate : chain.certificates) {
                earliestExpiry = Math.min(earliestExpiry, certificate.getNotAfter().getTime());
            }
        }

        if (earliestExpiry < now) {
            return new Report(Status.EXPIRED, formatDate(earliestExpiry));
        }
        List<X509Certificate> roots = fetchRoots();
        if (roots == null || roots.isEmpty()) {
            return new Report(Status.UNVERIFIED, offline ? "Status and roots unavailable" : "Roots unavailable");
        }
        for (KeyChain chain : chains) {
            if (!matchesPublicKey(findChainRoots(chain.certificates), roots)) {
                return new Report(Status.UNTRUSTED_ROOT, "Root is not in Google's attestation root list");
            }
        }
        if (earliestExpiry - now < EXPIRY_WARNING_MS) {
            return new Report(Status.EXPIRING_SOON, formatDate(earliestExpiry));
        }
        return offline ? new Report(Status.UNVERIFIED, "Revocation status unavailable")
                : new Report(Status.VALID, "Google root and certificate chain verified");
    }

    private static List<KeyChain> parseChains(String xml) throws Exception {
        if (xml == null || xml.trim().isEmpty()) return Collections.emptyList();
        if (xml.length() > MAX_XML_CHARS) throw new IllegalArgumentException("Keybox XML is too large");
        XmlPullParser parser = Xml.newPullParser();
        parser.setInput(new StringReader(sanitize(xml)));
        List<KeyChain> result = new ArrayList<>();
        String algorithm = null;
        List<X509Certificate> certificates = null;
        boolean inKey = false;
        boolean inCertificateChain = false;
        boolean inCertificate = false;
        StringBuilder certificateText = null;
        int event = parser.getEventType();
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                String name = parser.getName();
                if ("Key".equals(name)) {
                    inKey = true;
                    algorithm = parser.getAttributeValue(null, "algorithm");
                    certificates = new ArrayList<>();
                } else if ("CertificateChain".equals(name) && inKey) {
                    inCertificateChain = true;
                } else if ("Certificate".equals(name) && inCertificateChain) {
                    inCertificate = true;
                    certificateText = new StringBuilder();
                }
            } else if ((event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT)
                    && inCertificate && certificateText != null) {
                certificateText.append(parser.getText());
            } else if (event == XmlPullParser.END_TAG) {
                String name = parser.getName();
                if ("Certificate".equals(name) && inCertificate) {
                    X509Certificate certificate = parseCertificate(certificateText.toString());
                    if (certificates == null || certificate == null) {
                        throw new IllegalArgumentException("Invalid certificate encoding");
                    }
                    certificates.add(certificate);
                    inCertificate = false;
                    certificateText = null;
                } else if ("CertificateChain".equals(name)) {
                    inCertificateChain = false;
                } else if ("Key".equals(name) && inKey) {
                    if (algorithm != null && certificates != null && !certificates.isEmpty()) {
                        result.add(new KeyChain(algorithm, certificates));
                    }
                    inKey = false;
                    algorithm = null;
                    certificates = null;
                }
            }
            event = parser.next();
        }
        return result;
    }

    private static X509Certificate parseCertificate(String pem) {
        try {
            String body = pem.replaceAll("-----BEGIN [^-]+-----", "")
                    .replaceAll("-----END [^-]+-----", "")
                    .replaceAll("\\s", "");
            byte[] der = Base64.decode(body, Base64.DEFAULT);
            return (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(der));
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Orders a certificate path from leaf to issuer without replacing the framework validator.
     * Unordered chains are made inspectable, while ambiguous/disconnected paths remain for the
     * explicit verification pass (and are rejected there). A chain may end at an intermediate;
     * a self-signed root is checked only when the last certificate is actually self-issued.
     */
    private static List<X509Certificate> orderChain(List<X509Certificate> input) throws Exception {
        List<X509Certificate> unique = new ArrayList<>();
        for (X509Certificate certificate : input) {
            if (!unique.contains(certificate)) unique.add(certificate);
        }
        if (unique.size() < 2) return unique;

        List<X509Certificate> leaves = new ArrayList<>();
        for (X509Certificate candidate : unique) {
            boolean issuesAnother = false;
            for (X509Certificate child : unique) {
                if (candidate == child || !candidate.getSubjectX500Principal().equals(
                        child.getIssuerX500Principal())) {
                    continue;
                }
                try {
                    child.verify(candidate.getPublicKey());
                    issuesAnother = true;
                    break;
                } catch (Exception ignored) {
                }
            }
            if (!issuesAnother) leaves.add(candidate);
        }
        if (leaves.size() != 1) return unique;

        List<X509Certificate> ordered = new ArrayList<>(unique.size());
        List<X509Certificate> remaining = new ArrayList<>(unique);
        X509Certificate current = leaves.get(0);
        while (current != null) {
            ordered.add(current);
            remaining.remove(current);
            X509Certificate issuer = null;
            for (X509Certificate candidate : remaining) {
                if (!current.getIssuerX500Principal().equals(
                        candidate.getSubjectX500Principal())) continue;
                try {
                    current.verify(candidate.getPublicKey());
                } catch (Exception ignored) {
                    continue;
                }
                if (issuer != null) {
                    throw new CertificateException("Ambiguous certificate issuer");
                }
                issuer = candidate;
            }
            current = issuer;
        }
        return remaining.isEmpty() ? ordered : unique;
    }

    /** Verifies every ordered link and validity interval; does not require a root certificate. */
    private static void verifyOrderedChain(List<X509Certificate> certificates) throws Exception {
        if (certificates.isEmpty()) throw new CertificateException("No certificates");
        for (int i = 0; i < certificates.size(); i++) {
            X509Certificate certificate = certificates.get(i);
            certificate.checkValidity();
            if (i + 1 >= certificates.size()) continue;
            X509Certificate issuer = certificates.get(i + 1);
            if (!certificate.getIssuerX500Principal().equals(issuer.getSubjectX500Principal())) {
                throw new CertificateException("Certificate issuer does not match the chain");
            }
            certificate.verify(issuer.getPublicKey());
        }
        X509Certificate root = certificates.get(certificates.size() - 1);
        if (root.getSubjectX500Principal().equals(root.getIssuerX500Principal())) {
            root.verify(root.getPublicKey());
        }
    }

    private static JSONObject fetchStatusEntries() {
        try {
            JSONObject root = new JSONObject(fetchJson(STATUS_URL));
            return root.optJSONObject("entries");
        } catch (Exception e) {
            return null;
        }
    }

    private static List<X509Certificate> fetchRoots() {
        try {
            JSONArray roots = new JSONArray(fetchJson(ROOTS_URL));
            List<X509Certificate> result = new ArrayList<>();
            for (int i = 0; i < roots.length(); i++) {
                X509Certificate certificate = parseCertificate(roots.getString(i));
                if (certificate != null) result.add(certificate);
            }
            return result.isEmpty() ? null : result;
        } catch (Exception e) {
            return null;
        }
    }

    private static String fetchJson(String endpoint) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint
                + (endpoint.contains("?") ? "&" : "?") + "_=" + System.nanoTime()).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(15_000);
        connection.setUseCaches(false);
        connection.setRequestProperty("Cache-Control", "no-cache");
        connection.setRequestProperty("Accept-Encoding", "identity");
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IllegalStateException("HTTP " + connection.getResponseCode());
            }
            long contentLength = connection.getContentLengthLong();
            if (contentLength > MAX_REMOTE_BYTES) {
                throw new IllegalStateException("Attestation response is too large");
            }
            try (java.io.InputStream input = connection.getInputStream()) {
                java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int total = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (count > MAX_REMOTE_BYTES - total) {
                        throw new IllegalStateException("Attestation response is too large");
                    }
                    total += count;
                    output.write(buffer, 0, count);
                }
                return decodeUtf8(output.toByteArray());
            }
        } finally {
            connection.disconnect();
        }
    }

    private static boolean matchesPublicKey(List<X509Certificate> candidates,
            List<X509Certificate> anchors) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (X509Certificate candidate : candidates) {
                byte[] key = digest.digest(candidate.getPublicKey().getEncoded());
                for (X509Certificate anchor : anchors) {
                    byte[] anchorKey = digest.digest(anchor.getPublicKey().getEncoded());
                    if (MessageDigest.isEqual(key, anchorKey)) return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /** Returns certificates whose issuer is not present in this chain. */
    private static List<X509Certificate> findChainRoots(List<X509Certificate> certificates) {
        if (certificates.size() < 2) return certificates;
        List<X509Certificate> roots = new ArrayList<>();
        for (X509Certificate candidate : certificates) {
            boolean hasIssuer = false;
            for (X509Certificate issuer : certificates) {
                if (candidate == issuer || !candidate.getIssuerX500Principal().equals(
                        issuer.getSubjectX500Principal())) {
                    continue;
                }
                try {
                    candidate.verify(issuer.getPublicKey());
                    hasIssuer = true;
                    break;
                } catch (Exception ignored) {
                }
            }
            if (!hasIssuer) roots.add(candidate);
        }
        return roots.isEmpty() ? certificates : roots;
    }

    private static String sanitize(String xml) {
        // Keep cleanup aligned with the framework loader. In particular, zero-width characters
        // inside a PEM block must not make a certificate disappear from this inspector while
        // KeyBoxManager accepts the same document.
        return KeyBoxManager.sanitizeXml(xml);
    }

    static boolean isKeyboxXml(String xml) {
        if (xml == null || xml.length() > MAX_XML_CHARS) return false;
        String value = sanitize(xml);
        int start = value.indexOf("<AndroidAttestation");
        if (start < 0) return false;
        int after = start + "<AndroidAttestation".length();
        return after < value.length() && (value.charAt(after) == '>'
                || Character.isWhitespace(value.charAt(after)));
    }

    private static String decodeUtf8(byte[] bytes) throws CharacterCodingException {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        return decoder.decode(ByteBuffer.wrap(bytes)).toString();
    }

    private static String validationFailure(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            String message = current.getMessage();
            if (message != null && !message.trim().isEmpty()) {
                if (message.contains("Invalid certificate encoding")) {
                    return "Invalid certificate encoding";
                }
                if (message.contains("too large")) return "Keybox XML is too large";
                return message.trim();
            }
            current = current.getCause();
        }
        return "Malformed certificate XML";
    }

    private static String normalizeAlgorithm(String algorithm) {
        if ("ec".equalsIgnoreCase(algorithm) || "ecdsa".equalsIgnoreCase(algorithm)) {
            return "ECDSA";
        }
        return algorithm == null ? "Unknown" : algorithm.toUpperCase(Locale.US);
    }

    private static String formatDate(long millis) {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(millis));
    }
}
