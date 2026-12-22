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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Downloads and locally validates a keybox without exposing its private material in logs. */
final class KeyboxFetcher {
    static final String DEFAULT_URL =
            "https://gitea.com/Evolution-X/keybox/raw/branch/main/keybox.xml";
    // Keep this aligned with KeyBoxManager's one-megabyte XML limit. PEM bundles are
    // additionally bounded by the framework extractor when that API is available.
    private static final int MAX_BYTES = 1024 * 1024;
    private static final int MAX_CAPTURE_BYTES = 1024 * 1024;
    private static final int MAX_REDIRECTS = 5;
    private static final byte[] XML_MARKER = ascii("<AndroidAttestation");
    private static final byte[] XML_END = ascii("</AndroidAttestation>");
    private static final byte[] COMMENT_OPEN = ascii("<!--");
    private static final byte[] COMMENT_CLOSE = ascii("-->");

    private KeyboxFetcher() {}

    static String fetch(String source) throws IOException {
        URL url = new URL(normalizeSource(source));
        for (int redirect = 0; ; redirect++) {
            validateHttpsUrl(url);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(15_000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/xml,text/plain;q=0.9,*/*;q=0.1");
            try {
                int response = connection.getResponseCode();
                if (response >= 300 && response < 400) {
                    if (redirect >= MAX_REDIRECTS) {
                        throw new IOException("Too many keybox redirects");
                    }
                    String location = connection.getHeaderField("Location");
                    if (location == null || location.trim().isEmpty()) {
                        throw new IOException("Keybox redirect has no HTTPS location");
                    }
                    url = new URL(url, location.trim());
                    validateHttpsUrl(url);
                    continue;
                }
                if (response < 200 || response >= 300) {
                    throw new IOException("HTTP " + response);
                }
                String content = extractCapture(readText(connection.getInputStream())
                        .getBytes(StandardCharsets.UTF_8));
                String validation = KeyBoxManager.validate(content);
                if (validation != null) throw new IOException(validation);
                return content;
            } finally {
                connection.disconnect();
            }
        }
    }

    static String normalizeSource(String source) {
        if (source == null || source.trim().isEmpty()) return DEFAULT_URL;
        return source.trim();
    }

    static boolean isValidSource(String source) {
        if (source == null || source.trim().isEmpty()) return true;
        try {
            validateHttpsUrl(new URL(source.trim()));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String readText(InputStream input) throws IOException {
        try (InputStream stream = input) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int count;
            while ((count = stream.read(buffer)) != -1) {
                if (count > MAX_BYTES - total) {
                    throw new IOException("Keybox file is too large");
                }
                total += count;
                output.write(buffer, 0, count);
            }
            return decodeUtf8(output.toByteArray()).trim();
        }
    }

    static byte[] readCapture(InputStream input) throws IOException {
        try (InputStream stream = input) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int count;
            while ((count = stream.read(buffer)) != -1) {
                if (count > MAX_CAPTURE_BYTES - total) {
                    throw new IOException("Keybox capture is larger than 1 MiB");
                }
                total += count;
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    /**
     * Extracts an EvoX-style capture without making Settings compile-time dependent on the
     * newest hidden KeyBoxManager API. Older framework checkouts only expose validate(), while
     * newer ones also expose extract(); reflection keeps the Settings fork buildable during a
     * partial repo sync and still uses the framework parser when it is present.
     */
    static String extractCapture(byte[] capture) throws IOException {
        if (capture == null || capture.length == 0) {
            throw new IOException("Keybox capture is empty");
        }
        if (capture.length > MAX_CAPTURE_BYTES) {
            throw new IOException("Keybox capture is larger than 1 MiB");
        }

        // A complete XML document is safe to normalize locally and may be larger than the
        // framework extractor's PEM-capture limit. The framework remains the canonical parser
        // for the actual key material and for PEM/DER/PKCS#8 bundles.
        String xml = extractXml(capture);
        if (xml != null) return xml;

        try {
            Method extract = KeyBoxManager.class.getMethod("extract", byte[].class);
            Object result = extract.invoke(null, capture);
            if (result instanceof String && !((String) result).trim().isEmpty()) {
                return ((String) result).trim();
            }
        } catch (NoSuchMethodException ignored) {
            // Fall back to the XML path for an older framework checkout.
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            String message = cause == null ? null : cause.getMessage();
            throw new IOException(message == null || message.trim().isEmpty()
                    ? "Keybox extraction failed" : message, cause == null ? e : cause);
        } catch (IllegalAccessException e) {
            throw new IOException("Keybox extraction is unavailable", e);
        }

        throw new IOException("PEM/DER keybox import requires the framework keybox extractor");
    }

    private static void validateHttpsUrl(URL url) throws IOException {
        if (!"https".equalsIgnoreCase(url.getProtocol())
                || url.getHost() == null || url.getHost().isEmpty()) {
            throw new IOException("Keybox sources must use a valid HTTPS URL");
        }
        if (url.getUserInfo() != null || url.getRef() != null) {
            throw new IOException("Keybox source must not contain credentials or a fragment");
        }
    }

    private static String extractXml(byte[] capture) throws IOException {
        int start = findAttestationStart(capture, 0);
        if (start < 0) return null;
        int endTag = indexOf(capture, XML_END, start);
        if (endTag < 0) throw new IOException("Incomplete keybox XML");
        int end = endTag + XML_END.length;
        if (findAttestationStart(capture, end) >= 0) {
            throw new IOException("Expected one keybox XML document");
        }
        return decodeUtf8(capture, start, end);
    }

    private static String decodeUtf8(byte[] bytes) throws IOException {
        return decodeUtf8(bytes, 0, bytes.length);
    }

    private static String decodeUtf8(byte[] bytes, int start, int end) throws IOException {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            CharBuffer chars = decoder.decode(ByteBuffer.wrap(bytes, start, end - start));
            return chars.toString();
        } catch (CharacterCodingException e) {
            throw new IOException("Keybox XML is not valid UTF-8", e);
        }
    }

    private static int findAttestationStart(byte[] bytes, int from) {
        int offset = from;
        while (offset >= 0 && offset < bytes.length) {
            int next = indexOf(bytes, XML_MARKER, offset);
            if (next < 0) return -1;
            int comment = indexOf(bytes, COMMENT_OPEN, offset);
            if (comment >= 0 && comment < next) {
                int close = indexOf(bytes, COMMENT_CLOSE, comment + COMMENT_OPEN.length);
                if (close < 0) return -1;
                offset = close + COMMENT_CLOSE.length;
                continue;
            }
            int after = next + XML_MARKER.length;
            if (after < bytes.length) {
                byte mark = bytes[after];
                if (mark == '>' || mark == '/' || mark == ' ' || mark == '\t'
                        || mark == '\r' || mark == '\n') return next;
            }
            offset = next + 1;
        }
        return -1;
    }

    private static int indexOf(byte[] bytes, byte[] needle, int from) {
        int last = bytes.length - needle.length;
        for (int i = Math.max(0, from); i <= last; i++) {
            boolean match = true;
            for (int j = 0; j < needle.length; j++) {
                if (bytes[i + j] != needle[j]) {
                    match = false;
                    break;
                }
            }
            if (match) return i;
        }
        return -1;
    }

    private static byte[] ascii(String value) {
        return value.getBytes(StandardCharsets.US_ASCII);
    }
}
