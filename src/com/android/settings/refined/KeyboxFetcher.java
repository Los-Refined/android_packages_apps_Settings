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
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Downloads and locally validates a keybox without exposing its private material in logs. */
final class KeyboxFetcher {
    static final String DEFAULT_URL =
            "https://gitea.com/Evolution-X/keybox/raw/branch/main/keybox.xml";
    private static final int MAX_BYTES = 512 * 1024;

    private KeyboxFetcher() {}

    static String fetch(String source) throws IOException {
        String resolved = normalizeSource(source);
        URL url = new URL(resolved);
        if (!"https".equalsIgnoreCase(url.getProtocol())) {
            throw new IOException("Keybox sources must use HTTPS");
        }

        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(true);
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(15_000);
        connection.setRequestProperty("Accept", "application/xml,text/plain;q=0.9,*/*;q=0.1");
        try {
            int response = connection.getResponseCode();
            if (response < 200 || response >= 300) {
                throw new IOException("HTTP " + response);
            }
            if (!"https".equalsIgnoreCase(connection.getURL().getProtocol())) {
                throw new IOException("Keybox source redirected to a non-HTTPS URL");
            }
            String content = readText(connection.getInputStream());
            if (content.startsWith("\uFEFF")) content = content.substring(1).trim();
            if (!content.startsWith("<")) {
                throw new IOException("The downloaded file is not XML");
            }
            String validation = KeyBoxManager.validate(content);
            if (validation != null) throw new IOException(validation);
            return content;
        } finally {
            connection.disconnect();
        }
    }

    static String normalizeSource(String source) {
        if (source == null || source.trim().isEmpty()) return DEFAULT_URL;
        return source.trim();
    }

    static boolean isValidSource(String source) {
        if (source == null || source.trim().isEmpty()) return true;
        try {
            return "https".equalsIgnoreCase(new URL(source.trim()).getProtocol());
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
                total += count;
                if (total > MAX_BYTES) throw new IOException("Keybox file is too large");
                output.write(buffer, 0, count);
            }
            return output.toString(StandardCharsets.UTF_8.name()).trim();
        }
    }
}
