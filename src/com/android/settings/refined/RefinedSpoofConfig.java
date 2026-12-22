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

import android.security.trickystore.TrickyStoreService;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Strict, framework-compatible validation for the user-editable spoofing payloads.
 *
 * Target, patch and Game Props shapes are adapted from Evolution X cnb's
 * TrickyStore/Play Integrity Settings flow; the storage/UI integration remains Los-Refined.
 */
final class RefinedSpoofConfig {
    private static final Pattern PACKAGE_NAME = Pattern.compile(
            "[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*");
    private static final Set<String> TARGET_MODES = Set.of(
            "AUTO", "LEAF_HACK", "GENERATE", "SKIP");
    private static final Set<String> PATCH_KEYS = Set.of("system", "vendor", "boot", "all");

    private RefinedSpoofConfig() {}

    static String normalizeTargets(String raw) throws Exception {
        String value = raw == null ? "" : raw.replaceFirst("^\\uFEFF", "").trim();
        if (value.isEmpty()) return "";

        if (value.startsWith("[")) {
            JSONArray targets = new JSONArray(value);
            for (int i = 0; i < targets.length(); i++) {
                JSONObject target = targets.optJSONObject(i);
                if (target == null) throw new IllegalArgumentException("Target is not an object");
                String packageName = target.optString("package", "").trim();
                if (!isPackageName(packageName)) {
                    throw new IllegalArgumentException("Invalid target package");
                }
                String mode = target.optString("mode", "AUTO").trim().toUpperCase(Locale.ROOT);
                if (!TARGET_MODES.contains(mode)) {
                    throw new IllegalArgumentException("Invalid target mode");
                }
            }
            return targets.toString(2);
        }

        for (String line : value.split("\\r?\\n")) {
            String target = line.trim();
            if (target.isEmpty() || target.startsWith("#")) continue;
            char suffix = target.charAt(target.length() - 1);
            if (suffix == '!' || suffix == '?' || suffix == '-') {
                target = target.substring(0, target.length() - 1).trim();
            }
            if (!isPackageName(target)) throw new IllegalArgumentException("Invalid target package");
        }
        return value;
    }

    static String normalizePatch(String raw) throws Exception {
        String value = raw == null ? "" : raw.replaceFirst("^\\uFEFF", "").trim();
        if (value.isEmpty()) return "";

        if (value.startsWith("{")) {
            JSONObject config = new JSONObject(value);
            Iterator<String> names = config.keys();
            while (names.hasNext()) {
                String name = names.next();
                if ("packages".equals(name)) {
                    validatePatchPackages(config.optJSONObject(name));
                } else if (PATCH_KEYS.contains(name)) {
                    validatePatchValue(config.opt(name));
                } else {
                    throw new IllegalArgumentException("Unknown patch key");
                }
            }
            return config.toString(2);
        }

        if (!value.contains("\n") && !value.contains("\r")
                && !value.contains("=") && TrickyStoreService.isValidPatchValue(value)) {
            return value;
        }

        for (String line : value.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                String packageName = trimmed.substring(1, trimmed.length() - 1).trim();
                if (!isPackageName(packageName)) {
                    throw new IllegalArgumentException("Invalid patch package");
                }
                continue;
            }
            int separator = trimmed.indexOf('=');
            if (separator <= 0) throw new IllegalArgumentException("Invalid patch entry");
            String key = trimmed.substring(0, separator).trim().toLowerCase(Locale.ROOT);
            if (!PATCH_KEYS.contains(key)) throw new IllegalArgumentException("Unknown patch key");
            validatePatchValue(trimmed.substring(separator + 1).trim());
        }
        return value;
    }

    static String normalizeGameProps(String raw) throws Exception {
        String value = raw == null ? "" : raw.replaceFirst("^\\uFEFF", "").trim();
        if (value.isEmpty()) return "";
        JSONObject config = new JSONObject(value);
        JSONObject games = config.optJSONObject("games");
        if (games == null) throw new IllegalArgumentException("Game Props has no games object");

        Iterator<String> packages = games.keys();
        while (packages.hasNext()) {
            String packageName = packages.next();
            if (!isPackageName(packageName)) {
                throw new IllegalArgumentException("Invalid game package");
            }
            JSONObject properties = games.optJSONObject(packageName);
            if (properties == null) throw new IllegalArgumentException("Invalid game properties");
            Iterator<String> propertyNames = properties.keys();
            while (propertyNames.hasNext()) {
                Object property = properties.opt(propertyNames.next());
                if (property == null || property == JSONObject.NULL
                        || property instanceof JSONObject || property instanceof JSONArray) {
                    throw new IllegalArgumentException("Game properties must be scalar");
                }
            }
        }
        return config.toString(2);
    }

    static String normalizeTensorTargets(String raw) throws Exception {
        String value = raw == null ? "" : raw.replaceFirst("^\\uFEFF", "").trim();
        if (value.isEmpty()) return "";

        java.util.ArrayList<String> targets = new java.util.ArrayList<>();
        for (String token : value.split("[,\\r\\n]+")) {
            String packageName = token.trim();
            if (packageName.isEmpty()) continue;
            if (!isPackageName(packageName)) {
                throw new IllegalArgumentException("Invalid Tensor target package");
            }
            if (!targets.contains(packageName)) targets.add(packageName);
        }
        return String.join(",", targets);
    }

    private static void validatePatchPackages(JSONObject packages) throws Exception {
        if (packages == null) throw new IllegalArgumentException("Invalid patch packages");
        Iterator<String> names = packages.keys();
        while (names.hasNext()) {
            String packageName = names.next();
            if (!isPackageName(packageName)) throw new IllegalArgumentException("Invalid patch package");
            JSONObject values = packages.optJSONObject(packageName);
            if (values == null) throw new IllegalArgumentException("Invalid patch package values");
            Iterator<String> fields = values.keys();
            while (fields.hasNext()) {
                String key = fields.next();
                if (!PATCH_KEYS.contains(key)) throw new IllegalArgumentException("Unknown patch key");
                validatePatchValue(values.opt(key));
            }
        }
    }

    private static void validatePatchValue(Object value) {
        if (value == null || value == JSONObject.NULL
                || !TrickyStoreService.isValidPatchValue(String.valueOf(value))) {
            throw new IllegalArgumentException("Invalid patch value");
        }
    }

    private static boolean isPackageName(String value) {
        return value != null && PACKAGE_NAME.matcher(value).matches();
    }
}
