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

import android.app.AlertDialog;
import android.app.settings.SettingsEnums;
import android.net.Uri;
import android.provider.Settings;
import android.security.trickystore.KeyBoxManager;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settings.R;
import com.android.settings.dashboard.DashboardFragment;
import com.android.settings.search.BaseSearchIndexProvider;
import com.android.settingslib.search.SearchIndexable;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Dashboard for Refined ROM settings. */
@SearchIndexable
public class RefinedSettingsDashboardFragment extends DashboardFragment {

    private static final String TAG = "RefinedSettingsDashboard";

    private static final String PIF_CONFIG = "spoof_pif_config";
    private static final String PIF_PHOTOS = "spoof_pif_photos";
    private static final String PIF_NETFLIX = "spoof_pif_netflix";
    private static final String PIF_SNAPCHAT = "spoof_pif_snapchat";
    private static final String GAME_PROPS = "spoof_gameprops_config";
    private static final String TRICKY_TARGETS = "spoof_trickystore_target";
    private static final String TRICKY_KEYBOX = "spoof_trickystore_keybox";
    private static final String TRICKY_KEYBOX_SOURCE =
            Settings.Secure.SPOOF_TRICKYSTORE_KEYBOX_SOURCE;
    private static final String TRICKY_PATCH = "spoof_trickystore_patch";

    private ActivityResultLauncher<String> mPifImportLauncher;
    private ActivityResultLauncher<String> mKeyboxImportLauncher;
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();

    public static final BaseSearchIndexProvider SEARCH_INDEX_DATA_PROVIDER =
            new BaseSearchIndexProvider(R.xml.refined_settings_dashboard);

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.SETTINGS_SYSTEM_CATEGORY;
    }

    @Override
    protected String getLogTag() {
        return TAG;
    }

    @Override
    protected int getPreferenceScreenResId() {
        return R.xml.refined_settings_dashboard;
    }

    @Override
    public void onCreate(android.os.Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mPifImportLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(), this::importPif);
        mKeyboxImportLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(), this::importKeybox);
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshPreferences();
    }

    @Override
    public void onDestroy() {
        mExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onCreatePreferences(android.os.Bundle savedInstanceState, String rootKey) {
        super.onCreatePreferences(savedInstanceState, rootKey);
        configurePreferenceActions();
    }

    private void configurePreferenceActions() {
        findPreference("refined_settings_pif_config").setOnPreferenceClickListener(p -> {
            showEditor(getString(R.string.refined_settings_pif_config_title),
                    secureValue(PIF_CONFIG), PIF_CONFIG);
            return true;
        });
        findPreference("refined_settings_pif_import").setOnPreferenceClickListener(p -> {
            mPifImportLauncher.launch("text/*");
            return true;
        });
        findPreference("refined_settings_pif_fetch").setOnPreferenceClickListener(p -> {
            fetchPif();
            return true;
        });

        bindPifFlag("refined_settings_pif_build", "spoofBuild", true);
        bindPifFlag("refined_settings_pif_props", "spoofProps", true);
        bindPifFlag("refined_settings_pif_provider", "spoofProvider", false);
        bindPifFlag("refined_settings_pif_signature", "spoofSignature", false);
        bindPifFlag("refined_settings_pif_vending_build", "spoofVendingBuild", true);
        bindPifFlag("refined_settings_pif_vending_sdk", "spoofVendingSdk", false);
        bindSecureSwitch("refined_settings_pif_photos", PIF_PHOTOS, true);
        bindSecureSwitch("refined_settings_pif_netflix", PIF_NETFLIX, false);
        bindSecureSwitch("refined_settings_pif_snapchat", PIF_SNAPCHAT, false);

        findPreference("refined_settings_keybox_fetch").setOnPreferenceClickListener(p -> {
            fetchKeybox();
            return true;
        });
        findPreference("refined_settings_keybox_source").setOnPreferenceClickListener(p -> {
            showKeyboxSourceEditor(false);
            return true;
        });
        findPreference("refined_settings_keybox_import").setOnPreferenceClickListener(p -> {
            mKeyboxImportLauncher.launch("text/*");
            return true;
        });
        findPreference("refined_settings_keybox_check").setOnPreferenceClickListener(p -> {
            checkKeybox();
            return true;
        });
        findPreference("refined_settings_keybox_delete").setOnPreferenceClickListener(p -> {
            putSecure(TRICKY_KEYBOX, "");
            refreshPreferences();
            toast(R.string.refined_settings_removed);
            return true;
        });
        findPreference("refined_settings_trickystore_targets").setOnPreferenceClickListener(p -> {
            showEditor(getString(R.string.refined_settings_trickystore_targets_title),
                    secureValue(TRICKY_TARGETS), TRICKY_TARGETS);
            return true;
        });
        findPreference("refined_settings_trickystore_patch").setOnPreferenceClickListener(p -> {
            showEditor(getString(R.string.refined_settings_trickystore_patch_title),
                    secureValue(TRICKY_PATCH), TRICKY_PATCH);
            return true;
        });
        findPreference("refined_settings_game_props").setOnPreferenceClickListener(p -> {
            showEditor(getString(R.string.refined_settings_game_props_title),
                    secureValue(GAME_PROPS), GAME_PROPS);
            return true;
        });
        findPreference("refined_settings_reset").setOnPreferenceClickListener(p -> {
            showResetConfirmation();
            return true;
        });
    }

    private void bindPifFlag(String key, String jsonKey, boolean defaultValue) {
        SwitchPreferenceCompat preference = findPreference(key);
        preference.setPersistent(false);
        preference.setChecked(readPifFlag(jsonKey, defaultValue));
        preference.setOnPreferenceChangeListener((p, value) -> {
            if (!writePifFlag(jsonKey, (Boolean) value)) {
                toast(R.string.refined_settings_no_config);
                return false;
            }
            return true;
        });
    }

    private void bindSecureSwitch(String key, String settingKey, boolean defaultValue) {
        SwitchPreferenceCompat preference = findPreference(key);
        preference.setPersistent(false);
        preference.setChecked(readBoolean(settingKey, defaultValue));
        preference.setOnPreferenceChangeListener((p, value) -> {
            putSecure(settingKey, Boolean.TRUE.equals(value) ? "1" : "0");
            return true;
        });
    }

    private void refreshPreferences() {
        Preference config = findPreference("refined_settings_pif_config");
        if (config != null) {
            String raw = secureValue(PIF_CONFIG);
            if (raw.isEmpty()) {
                config.setSummary(R.string.refined_settings_no_config);
            } else {
                config.setSummary(getString(R.string.refined_settings_config_loaded,
                        pifFingerprint(raw)));
            }
        }
        Preference keybox = findPreference("refined_settings_keybox_status");
        if (keybox != null) {
            String raw = secureValue(TRICKY_KEYBOX);
            String xml = KeyboxInspector.decode(raw);
            KeyboxInspector.Summary summary = xml == null ? null
                    : KeyboxInspector.describe(xml);
            if (xml == null) {
                keybox.setSummary(raw.isEmpty() ? R.string.refined_settings_keybox_missing
                        : R.string.refined_settings_keybox_invalid);
            } else if (summary == null) {
                keybox.setSummary(getString(R.string.refined_settings_keybox_loaded,
                        xml.getBytes(StandardCharsets.UTF_8).length));
            } else {
                keybox.setSummary(getString(R.string.refined_settings_keybox_loaded_details,
                        xml.getBytes(StandardCharsets.UTF_8).length, summary.keyCount,
                        summary.certificateCount, summary.algorithms));
            }
        }
        Preference source = findPreference("refined_settings_keybox_source");
        if (source != null) {
            String configured = secureValue(TRICKY_KEYBOX_SOURCE);
            source.setSummary(configured.isEmpty()
                    ? getString(R.string.refined_settings_keybox_source_summary,
                            KeyboxFetcher.DEFAULT_URL) : configured);
        }
        Preference targets = findPreference("refined_settings_trickystore_targets");
        if (targets != null) {
            String value = secureValue(TRICKY_TARGETS);
            if (value.isEmpty()) {
                targets.setSummary(R.string.refined_settings_trickystore_targets_summary);
            } else {
                targets.setSummary(value);
            }
        }
        refreshSwitch("refined_settings_pif_build", "spoofBuild", true);
        refreshSwitch("refined_settings_pif_props", "spoofProps", true);
        refreshSwitch("refined_settings_pif_provider", "spoofProvider", false);
        refreshSwitch("refined_settings_pif_signature", "spoofSignature", false);
        refreshSwitch("refined_settings_pif_vending_build", "spoofVendingBuild", true);
        refreshSwitch("refined_settings_pif_vending_sdk", "spoofVendingSdk", false);
        refreshSwitch("refined_settings_pif_photos", PIF_PHOTOS, true);
        refreshSwitch("refined_settings_pif_netflix", PIF_NETFLIX, false);
        refreshSwitch("refined_settings_pif_snapchat", PIF_SNAPCHAT, false);
    }

    private void refreshSwitch(String key, String settingKey, boolean defaultValue) {
        SwitchPreferenceCompat preference = findPreference(key);
        if (preference == null) return;
        boolean value = settingKey.startsWith("spoof") && !PIF_PHOTOS.equals(settingKey)
                && !PIF_NETFLIX.equals(settingKey) && !PIF_SNAPCHAT.equals(settingKey)
                ? readPifFlag(settingKey, defaultValue) : readBoolean(settingKey, defaultValue);
        preference.setChecked(value);
    }

    private void importPif(Uri uri) {
        if (uri == null || !isAdded()) return;
        try {
            byte[] bytes;
            try (java.io.InputStream input = requireContext().getContentResolver()
                    .openInputStream(uri)) {
                if (input == null) throw new java.io.IOException("No input stream");
                bytes = readAllBytes(input);
            }
            String content = new String(bytes, StandardCharsets.UTF_8);
            if (content.trim().isEmpty()) {
                toast(R.string.refined_settings_import_error);
                return;
            }
            if (content.trim().startsWith("{")) new JSONObject(content);
            putSecure(PIF_CONFIG, content.trim());
            refreshPreferences();
            toast(R.string.refined_settings_saved);
        } catch (Exception e) {
            toast(R.string.refined_settings_import_error);
        }
    }

    private void fetchPif() {
        toast(R.string.refined_settings_pif_fetching);
        mExecutor.execute(() -> {
            try {
                List<PifFetcher.Device> devices = PifFetcher.fetchDevices();
                if (devices.isEmpty()) {
                    postToast(R.string.refined_settings_pif_fetch_error);
                    return;
                }
                post(() -> showPifDevices(devices));
            } catch (Exception e) {
                postToast(R.string.refined_settings_pif_fetch_error);
            }
        });
    }

    private void showPifDevices(List<PifFetcher.Device> devices) {
        if (!isAdded()) return;
        String[] labels = new String[devices.size()];
        for (int i = 0; i < devices.size(); i++) labels[i] = devices.get(i).toString();
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.refined_settings_pif_fetch_title)
                .setItems(labels, (dialog, which) -> fetchPifConfig(devices.get(which)))
                .setNegativeButton(R.string.no, null)
                .show();
    }

    private void fetchPifConfig(PifFetcher.Device device) {
        toast(R.string.refined_settings_pif_fetching_config);
        mExecutor.execute(() -> {
            try {
                JSONObject config = PifFetcher.buildConfig(device);
                post(() -> {
                    putSecure(PIF_CONFIG, config.toString());
                    refreshPreferences();
                    toast(R.string.refined_settings_pif_fetched);
                });
            } catch (Exception e) {
                postToast(R.string.refined_settings_pif_fetch_error);
            }
        });
    }

    private static byte[] readAllBytes(java.io.InputStream input) throws java.io.IOException {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private void fetchKeybox() {
        String source = KeyboxFetcher.normalizeSource(secureValue(TRICKY_KEYBOX_SOURCE));
        toast(R.string.refined_settings_keybox_fetching);
        mExecutor.execute(() -> {
            try {
                String content = KeyboxFetcher.fetch(source);
                KeyboxInspector.Report report = KeyboxInspector.inspect(content);
                if (isKeyboxRejected(report)) {
                    throw new java.io.IOException(report.reason);
                }
                post(() -> {
                    putSecure(TRICKY_KEYBOX, Base64.encodeToString(
                            content.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
                    refreshPreferences();
                    toast(R.string.refined_settings_keybox_fetched);
                });
            } catch (Exception e) {
                post(() -> showKeyboxRejected(e.getMessage()));
            }
        });
    }

    private void importKeybox(Uri uri) {
        if (uri == null || !isAdded()) return;
        try {
            byte[] bytes;
            try (java.io.InputStream input = requireContext().getContentResolver()
                    .openInputStream(uri)) {
                if (input == null) throw new java.io.IOException("No input stream");
                bytes = readAllBytes(input);
            }
            String content = new String(bytes, StandardCharsets.UTF_8).trim();
            String validation = null;
            if (!content.contains("<Key") || !content.contains("PrivateKey")
                    || !content.contains("Certificate")) {
                validation = "Missing keybox key or certificate data";
            } else {
                validation = KeyBoxManager.validate(content);
            }
            if (validation != null) {
                showKeyboxRejected(validation);
                return;
            }
            mExecutor.execute(() -> {
                KeyboxInspector.Report report = KeyboxInspector.inspect(content);
                if (isKeyboxRejected(report)) {
                    post(() -> showKeyboxRejected(report.reason));
                    return;
                }
                post(() -> {
                    putSecure(TRICKY_KEYBOX, Base64.encodeToString(
                            content.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
                    refreshPreferences();
                    toast(R.string.refined_settings_saved);
                });
            });
        } catch (Exception e) {
            showKeyboxRejected(e.getMessage());
        }
    }

    private static boolean isKeyboxRejected(KeyboxInspector.Report report) {
        return report.status == KeyboxInspector.Status.CHAIN_INVALID
                || report.status == KeyboxInspector.Status.REVOKED
                || report.status == KeyboxInspector.Status.SUSPENDED
                || report.status == KeyboxInspector.Status.EXPIRED
                || report.status == KeyboxInspector.Status.UNTRUSTED_ROOT;
    }

    private void showKeyboxSourceEditor(boolean fetchAfterSave) {
        EditText input = new EditText(requireContext());
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint(R.string.refined_settings_keybox_source_hint);
        input.setText(secureValue(TRICKY_KEYBOX_SOURCE));
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.refined_settings_keybox_source_title)
                .setView(input)
                .setNegativeButton(R.string.no, null)
                .setPositiveButton(R.string.refined_settings_save, (dialog, which) -> {
                    String source = input.getText().toString().trim();
                    if (!KeyboxFetcher.isValidSource(source)) {
                        toast(R.string.refined_settings_keybox_source_invalid);
                        return;
                    }
                    putSecure(TRICKY_KEYBOX_SOURCE, source);
                    refreshPreferences();
                    toast(R.string.refined_settings_saved);
                    if (fetchAfterSave) fetchKeybox();
                })
                .show();
    }

    private void showKeyboxRejected(String reason) {
        String detail = reason == null || reason.trim().isEmpty()
                ? getString(R.string.refined_settings_keybox_invalid) : reason.trim();
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.refined_settings_keybox_fetch_invalid_title)
                .setMessage(getString(R.string.refined_settings_keybox_fetch_invalid_message,
                        detail))
                .setNegativeButton(R.string.no, null)
                .setNeutralButton(R.string.refined_settings_keybox_import_another,
                        (dialog, which) -> mKeyboxImportLauncher.launch("text/*"))
                .setPositiveButton(R.string.refined_settings_keybox_use_source,
                        (dialog, which) -> showKeyboxSourceEditor(true))
                .show();
    }

    private void checkKeybox() {
        String xml = KeyboxInspector.decode(secureValue(TRICKY_KEYBOX));
        if (xml == null) {
            toast(R.string.refined_settings_keybox_missing);
            return;
        }
        toast(R.string.refined_settings_keybox_checking);
        mExecutor.execute(() -> {
            KeyboxInspector.Report report = KeyboxInspector.inspect(xml);
            post(() -> {
                Preference status = findPreference("refined_settings_keybox_status");
                if (status != null) {
                    status.setSummary(getString(R.string.refined_settings_keybox_check_result,
                            report.status.name(), report.reason));
                }
                toast(R.string.refined_settings_keybox_checked);
            });
        });
    }

    private void post(Runnable action) {
        if (!isAdded()) return;
        requireActivity().runOnUiThread(() -> {
            if (isAdded()) action.run();
        });
    }

    private void postToast(int message) {
        post(() -> toast(message));
    }

    private void showEditor(String title, String initial, String secureKey) {
        EditText input = new EditText(requireContext());
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(8);
        input.setHint(R.string.refined_settings_editor_hint);
        input.setText(initial);
        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setView(input)
                .setNegativeButton(R.string.no, null)
                .setPositiveButton(R.string.refined_settings_save, (dialog, which) -> {
                    String value = input.getText().toString().trim();
                    if (PIF_CONFIG.equals(secureKey) && value.startsWith("{")) {
                        try {
                            new JSONObject(value);
                        } catch (Exception e) {
                            toast(R.string.refined_settings_import_error);
                            return;
                        }
                    }
                    putSecure(secureKey, value);
                    refreshPreferences();
                    toast(R.string.refined_settings_saved);
                })
                .show();
    }

    private void showResetConfirmation() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.refined_settings_reset_confirm_title)
                .setMessage(R.string.refined_settings_reset_confirm_message)
                .setNegativeButton(R.string.no, null)
                .setPositiveButton(R.string.refined_settings_save, (dialog, which) -> {
                    putSecure(PIF_CONFIG, "");
                    putSecure(PIF_PHOTOS, "");
                    putSecure(PIF_NETFLIX, "");
                    putSecure(PIF_SNAPCHAT, "");
                    putSecure(GAME_PROPS, "");
                    putSecure(TRICKY_TARGETS, "");
                    putSecure(TRICKY_KEYBOX, "");
                    putSecure(TRICKY_KEYBOX_SOURCE, "");
                    putSecure(TRICKY_PATCH, "");
                    refreshPreferences();
                    toast(R.string.refined_settings_removed);
                })
                .show();
    }

    private boolean writePifFlag(String key, boolean value) {
        String raw = secureValue(PIF_CONFIG);
        if (raw.isEmpty()) return false;
        try {
            if (raw.trim().startsWith("{")) {
                JSONObject config = new JSONObject(raw);
                config.put(key, value);
                putSecure(PIF_CONFIG, config.toString());
                return true;
            }
            String[] lines = raw.split("\\n", -1);
            StringBuilder updated = new StringBuilder(raw.length() + key.length() + 8);
            boolean replaced = false;
            for (String line : lines) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                    int separator = trimmed.indexOf('=');
                    if (separator > 0 && key.equals(trimmed.substring(0, separator).trim())) {
                        line = key + "=" + value;
                        replaced = true;
                    }
                }
                if (updated.length() > 0) updated.append('\n');
                updated.append(line);
            }
            if (!replaced) {
                if (updated.length() > 0) updated.append('\n');
                updated.append(key).append('=').append(value);
            }
            putSecure(PIF_CONFIG, updated.toString());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean readPifFlag(String key, boolean defaultValue) {
        String raw = secureValue(PIF_CONFIG);
        if (raw.isEmpty()) return defaultValue;
        if (!raw.trim().startsWith("{")) {
            for (String line : raw.split("\\n")) {
                String trimmed = line.trim();
                int separator = trimmed.indexOf('=');
                if (separator > 0 && key.equals(trimmed.substring(0, separator).trim())) {
                    String value = trimmed.substring(separator + 1).trim();
                    return "1".equals(value) || "true".equalsIgnoreCase(value);
                }
            }
            return defaultValue;
        }
        try {
            Object value = new JSONObject(raw).opt(key);
            if (value instanceof Boolean) return (Boolean) value;
            if (value != null) return "1".equals(value.toString())
                    || "true".equalsIgnoreCase(value.toString());
        } catch (Exception ignored) {
        }
        return defaultValue;
    }

    private boolean readBoolean(String key, boolean defaultValue) {
        String value = secureValue(key);
        return value.isEmpty() ? defaultValue : "1".equals(value)
                || "true".equalsIgnoreCase(value);
    }

    private String pifFingerprint(String raw) {
        try {
            String fingerprint = new JSONObject(raw).optString("FINGERPRINT", "");
            if (!fingerprint.isEmpty()) return fingerprint;
        } catch (Exception ignored) {
        }
        for (String line : raw.split("\\n")) {
            if (line.startsWith("FINGERPRINT=")) return line.substring("FINGERPRINT=".length());
        }
        return "custom";
    }

    private String secureValue(String key) {
        String value = Settings.Secure.getString(requireContext().getContentResolver(), key);
        return value == null ? "" : value;
    }

    private void putSecure(String key, String value) {
        Settings.Secure.putString(requireContext().getContentResolver(), key, value);
    }

    private void toast(int message) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
    }
}
