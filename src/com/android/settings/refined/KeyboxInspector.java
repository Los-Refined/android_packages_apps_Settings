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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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
        String trimmed = payload.trim();
        if (trimmed.startsWith("<") || trimmed.startsWith("\uFEFF<")) return trimmed;
        try {
            String xml = new String(Base64.decode(trimmed, Base64.DEFAULT), StandardCharsets.UTF_8)
                    .trim();
            return xml.startsWith("<") || xml.startsWith("\uFEFF<") ? xml : null;
        } catch (IllegalArgumentException e) {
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
                if (!chain.certificates.isEmpty()) {
                    earliest = Math.min(earliest, chain.certificates.get(0).getNotAfter().getTime());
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
                chains.add(new KeyChain(chain.algorithm, orderChain(chain.certificates)));
            }
        } catch (Exception e) {
            return new Report(Status.CHAIN_INVALID, "Malformed certificate XML");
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
            if (chain.certificates.size() < 2) {
                return new Report(Status.CHAIN_INVALID, "Certificate chain is too short");
            }
            earliestExpiry = Math.min(earliestExpiry,
                    chain.certificates.get(0).getNotAfter().getTime());
            for (int i = 0; i + 1 < chain.certificates.size(); i++) {
                try {
                    chain.certificates.get(i).verify(chain.certificates.get(i + 1).getPublicKey());
                } catch (Exception e) {
                    return new Report(Status.CHAIN_INVALID, "Certificate signature mismatch");
                }
            }
            X509Certificate root = chain.certificates.get(chain.certificates.size() - 1);
            if (root.getSubjectX500Principal().equals(root.getIssuerX500Principal())) {
                try {
                    root.verify(root.getPublicKey());
                } catch (Exception e) {
                    return new Report(Status.CHAIN_INVALID, "Root is not self-signed");
                }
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
            X509Certificate root = chain.certificates.get(chain.certificates.size() - 1);
            if (!matchesPublicKey(root, roots)) {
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
            } else if (event == XmlPullParser.TEXT && inCertificate && certificateText != null) {
                certificateText.append(parser.getText());
            } else if (event == XmlPullParser.END_TAG) {
                String name = parser.getName();
                if ("Certificate".equals(name) && inCertificate) {
                    X509Certificate certificate = parseCertificate(certificateText.toString());
                    if (certificate != null && certificates != null) certificates.add(certificate);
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

    private static List<X509Certificate> orderChain(List<X509Certificate> input) {
        if (input.size() < 2) return input;

        X509Certificate leaf = null;
        for (X509Certificate candidate : input) {
            boolean signsAnother = false;
            for (X509Certificate child : input) {
                if (candidate == child || !candidate.getSubjectX500Principal()
                        .equals(child.getIssuerX500Principal())) {
                    continue;
                }
                try {
                    child.verify(candidate.getPublicKey());
                    signsAnother = true;
                    break;
                } catch (Exception ignored) {
                }
            }
            if (!signsAnother) {
                if (leaf != null) return input;
                leaf = candidate;
            }
        }
        if (leaf == null) return input;

        List<X509Certificate> ordered = new ArrayList<>(input.size());
        List<X509Certificate> remaining = new ArrayList<>(input);
        X509Certificate current = leaf;
        while (current != null) {
            ordered.add(current);
            remaining.remove(current);
            X509Certificate issuer = null;
            for (X509Certificate candidate : remaining) {
                if (!current.getIssuerX500Principal().equals(
                        candidate.getSubjectX500Principal())) continue;
                try {
                    current.verify(candidate.getPublicKey());
                    if (issuer != null) return input;
                    issuer = candidate;
                } catch (Exception ignored) {
                }
            }
            current = issuer;
        }
        return remaining.isEmpty() ? ordered : input;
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
            try (java.io.InputStream input = connection.getInputStream()) {
                return new String(input.readAllBytes(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static boolean matchesPublicKey(X509Certificate root, List<X509Certificate> anchors) {
        try {
            byte[] key = MessageDigest.getInstance("SHA-256")
                    .digest(root.getPublicKey().getEncoded());
            for (X509Certificate anchor : anchors) {
                byte[] anchorKey = MessageDigest.getInstance("SHA-256")
                        .digest(anchor.getPublicKey().getEncoded());
                if (MessageDigest.isEqual(key, anchorKey)) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static String sanitize(String xml) {
        String value = xml.trim();
        while (value.startsWith("\uFEFF") || value.startsWith("\u200B")
                || value.startsWith("\u200C") || value.startsWith("\u200D")) {
            value = value.substring(1).trim();
        }
        return value.replaceAll("<!--.*?-->", "").trim();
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
