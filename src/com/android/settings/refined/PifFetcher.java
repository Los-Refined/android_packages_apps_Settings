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

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Downloads current Pixel beta OTA metadata and turns it into a PIF config. */
final class PifFetcher {
    private static final String GOOGLE_URL = "https://developer.android.com";
    private static final Pattern VERSION_PATTERN = Pattern.compile(
            "(?:https://developer\\.android\\.com)?/about/versions/(\\d+)");
    private static final Pattern OTA_PATTERN = Pattern.compile(
            "href=\"(https://dl\\.google\\.com/[^\"]*ota/([^/\"]+_beta)[^\"]*?)\"");
    private static final Pattern FINGERPRINT_PATTERN = Pattern.compile(
            "(?m)post-build=([^\\r\\n]+)");
    private static final Pattern PATCH_PATTERN = Pattern.compile(
            "(?m)security-patch-level=([^\\r\\n]+)");
    private static final Map<String, String> DEVICE_MODELS = createDeviceModels();

    private PifFetcher() {}

    static final class Device {
        final String product;
        final String codename;
        final String model;
        final String otaUrl;

        Device(String product, String codename, String model, String otaUrl) {
            this.product = product;
            this.codename = codename;
            this.model = model;
            this.otaUrl = otaUrl;
        }

        @Override
        public String toString() {
            return model + " (" + codename + ")";
        }
    }

    static List<Device> fetchDevices() throws IOException {
        String versionsHtml = readText(new URL(GOOGLE_URL + "/about/versions"), 0);
        Set<Integer> known = new HashSet<>();
        Matcher versions = VERSION_PATTERN.matcher(versionsHtml);
        while (versions.find()) {
            try {
                known.add(Integer.parseInt(versions.group(1)));
            } catch (NumberFormatException ignored) {
            }
        }
        if (known.isEmpty()) return Collections.emptyList();

        List<Integer> candidates = new ArrayList<>(known);
        Collections.sort(candidates, Collections.reverseOrder());
        candidates.add(0, candidates.get(0) + 1);
        for (int version : candidates) {
            try {
                String html = readText(new URL(GOOGLE_URL + "/about/versions/"
                        + version + "/download-ota"), 0);
                Matcher ota = OTA_PATTERN.matcher(html);
                List<Device> devices = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                while (ota.find()) {
                    String url = ota.group(1);
                    String product = ota.group(2);
                    String codename = product.substring(0, product.length() - "_beta".length());
                    if (!seen.add(codename)) continue;
                    devices.add(new Device(product, codename,
                            DEVICE_MODELS.getOrDefault(codename, codename), url));
                }
                if (!devices.isEmpty()) return devices;
            } catch (IOException ignored) {
                // Try the next release page. Google sometimes publishes an empty page first.
            }
        }
        return Collections.emptyList();
    }

    static JSONObject buildConfig(Device device) throws IOException, JSONException {
        String metadata = readText(new URL(device.otaUrl), 4096);
        String fingerprint = findRequired(FINGERPRINT_PATTERN, metadata, "fingerprint");
        String securityPatch = findRequired(PATCH_PATTERN, metadata, "security patch");
        String[] parts = fingerprint.split("/", -1);
        String release = parts.length > 2 && parts[2].contains(":")
                ? parts[2].substring(parts[2].indexOf(':') + 1) : "";
        String buildId = parts.length > 3 ? parts[3] : "";

        JSONObject config = new JSONObject();
        config.put("TYPE", "user");
        config.put("TAGS", "release-keys");
        config.put("ID", buildId);
        config.put("BRAND", "google");
        config.put("DEVICE", device.codename);
        config.put("FINGERPRINT", fingerprint);
        config.put("MANUFACTURER", "Google");
        config.put("MODEL", device.model);
        config.put("PRODUCT", device.product);
        config.put("RELEASE", release);
        config.put("SECURITY_PATCH", securityPatch);
        config.put("DEVICE_INITIAL_SDK_INT", initialSdkIntFor(device.codename));
        return config;
    }

    private static String findRequired(Pattern pattern, String content, String label)
            throws IOException {
        Matcher matcher = pattern.matcher(content);
        if (!matcher.find() || matcher.group(1).trim().isEmpty()) {
            throw new IOException("Could not extract " + label);
        }
        return matcher.group(1).trim();
    }

    private static String readText(URL url, int maxBytes) throws IOException {
        URLConnection connection = url.openConnection();
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(15_000);
        try (InputStream input = connection.getInputStream()) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int total = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (maxBytes > 0 && total + count > maxBytes) {
                    count = maxBytes - total;
                }
                if (count > 0) {
                    output.write(buffer, 0, count);
                    total += count;
                }
                if (maxBytes > 0 && total >= maxBytes) break;
            }
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static String initialSdkIntFor(String device) {
        switch (device) {
            case "oriole": case "raven": return "31";
            case "bluejay": return "32";
            case "panther": case "cheetah": case "lynx": case "felix":
            case "tangorpro": return "33";
            case "shiba": case "husky": case "akita": case "tokay":
            case "caiman": case "komodo": case "comet": return "34";
            case "tegu": return "35";
            case "frankel": case "blazer": case "mustang": case "rango":
            case "stallion": return "36";
            case "cubs": case "grizzly": case "kodiak": case "yogi":
            case "formosan": return "37";
            default: return "32";
        }
    }

    private static Map<String, String> createDeviceModels() {
        Map<String, String> models = new HashMap<>();
        models.put("oriole", "Pixel 6");
        models.put("raven", "Pixel 6 Pro");
        models.put("bluejay", "Pixel 6a");
        models.put("panther", "Pixel 7");
        models.put("cheetah", "Pixel 7 Pro");
        models.put("lynx", "Pixel 7a");
        models.put("shiba", "Pixel 8");
        models.put("tangorpro", "Pixel Tablet");
        models.put("felix", "Pixel Fold");
        models.put("husky", "Pixel 8 Pro");
        models.put("akita", "Pixel 8a");
        models.put("tokay", "Pixel 9");
        models.put("caiman", "Pixel 9 Pro");
        models.put("komodo", "Pixel 9 Pro XL");
        models.put("comet", "Pixel 9 Pro Fold");
        models.put("tegu", "Pixel 9a");
        models.put("frankel", "Pixel 10");
        models.put("blazer", "Pixel 10 Pro");
        models.put("mustang", "Pixel 10 Pro XL");
        models.put("rango", "Pixel 10 Pro Fold");
        models.put("stallion", "Pixel 10a");
        models.put("cubs", "Pixel 11");
        models.put("grizzly", "Pixel 11 Pro");
        models.put("kodiak", "Pixel 11 Pro XL");
        models.put("yogi", "Pixel 11 Pro Fold");
        models.put("formosan", "Pixel 11a");
        return Collections.unmodifiableMap(models);
    }
}
