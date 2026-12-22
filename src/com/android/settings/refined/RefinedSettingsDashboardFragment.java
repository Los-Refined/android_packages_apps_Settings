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

import android.app.settings.SettingsEnums;
import android.content.ContentResolver;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.security.trickystore.KeyBoxManager;
import android.security.trickystore.TrickyStoreService;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.android.settings.R;
import com.android.settings.core.SubSettingLauncher;
import com.android.settings.dashboard.DashboardFragment;
import com.android.settings.search.BaseSearchIndexProvider;
import com.android.settingslib.development.DevelopmentSettingsEnabler;
import com.android.settingslib.search.SearchIndexable;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Dashboard for Refined ROM settings. */
@SearchIndexable
public class RefinedSettingsDashboardFragment extends DashboardFragment {
    private static final int MAX_PIF_IMPORT_BYTES = 64 * 1024;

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
    // Stable EvoX-compatible setting names. The current Refined framework keeps the existing
    // Binder API; these switches are persisted here until their consumers are integrated.
    private static final String PIF_ENABLED = "spoof_pif_enabled";
    private static final String TRICKY_ENABLED = "spoof_trickystore_enabled";
    private static final String TRICKY_AUTO_TARGET = "spoof_trickystore_auto_target";
    private static final String TRICKY_KEYBOX_ALERTS = "spoof_trickystore_keybox_alerts";
    private static final String TENSOR_SPOOF = Settings.Secure.PI_TENSOR_SPOOF;
    private static final String TENSOR_SPOOF_EXPIRES_AT =
            Settings.Secure.PI_TENSOR_SPOOF_EXPIRES_AT;
    private static final String TENSOR_TARGETS = Settings.Secure.PI_TENSOR_TARGETS;
    private static final String TRICKY_LAST_STATUS = "spoof_trickystore_last_revocation_status";
    private static final String TRICKY_LAST_REASON = "spoof_trickystore_last_revocation_reason";
    private static final String TRICKY_LAST_CHECKED = "spoof_trickystore_last_revocation_check";
    private static final String TRICKY_LAST_HASH = "spoof_trickystore_last_revocation_hash";
    private static final long REVOCATION_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L;
    private static final String DEVELOPMENT_ENABLED =
            Settings.Global.DEVELOPMENT_SETTINGS_ENABLED;
    private static final String ADB_ENABLED = Settings.Global.ADB_ENABLED;
    private static final String ADB_WIFI_ENABLED = Settings.Global.ADB_WIFI_ENABLED;

    private ActivityResultLauncher<String> mPifImportLauncher;
    private ActivityResultLauncher<String[]> mKeyboxImportLauncher;
    private Runnable mUiRefreshCallback;
    private volatile boolean mKeyboxCheckInProgress;
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final ContentObserver mSettingsObserver = new ContentObserver(
            new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange, Uri uri) {
            if (isAdded()) refreshPreferences();
        }
    };
    private boolean mSettingsObserverRegistered;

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
                new ActivityResultContracts.OpenDocument(), this::importKeybox);
    }

    @Override
    public void onResume() {
        super.onResume();
        registerSettingsObserver();
        refreshPreferences();
        checkKeyboxIfStale();
    }

    @Override
    public void onViewCreated(View view, android.os.Bundle savedInstanceState) {
        // DashboardFragment is a PreferenceFragmentCompat and needs its standard RecyclerView
        // to be initialized before the custom Compose surface is attached. Returning a bare
        // ComposeView from onCreateView skips that contract and crashes in bindPreferences().
        super.onViewCreated(view, savedInstanceState);

        final FrameLayout listContainer = view.findViewById(android.R.id.list_container);
        final RecyclerView preferenceList = getListView();
        if (preferenceList != null) {
            preferenceList.setVisibility(View.GONE);
        }
        final View refinedView = RefinedSettingsComposeKt.createRefinedSettingsView(
                requireContext(), this);
        listContainer.addView(refinedView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    @Override
    public void onPause() {
        unregisterSettingsObserver();
        super.onPause();
    }

    @Override
    public void onDestroy() {
        unregisterSettingsObserver();
        mUiRefreshCallback = null;
        mExecutor.shutdownNow();
        super.onDestroy();
    }

    private void registerSettingsObserver() {
        if (mSettingsObserverRegistered) return;
        final ContentResolver resolver = requireContext().getContentResolver();
        resolver.registerContentObserver(Settings.Global.getUriFor(DEVELOPMENT_ENABLED), false,
                mSettingsObserver);
        resolver.registerContentObserver(Settings.Global.getUriFor(ADB_ENABLED), false,
                mSettingsObserver);
        resolver.registerContentObserver(Settings.Global.getUriFor(ADB_WIFI_ENABLED), false,
                mSettingsObserver);
        resolver.registerContentObserver(Settings.System.getUriFor(PIF_ENABLED), false,
                mSettingsObserver);
        resolver.registerContentObserver(Settings.System.getUriFor(TRICKY_ENABLED), false,
                mSettingsObserver);
        resolver.registerContentObserver(Settings.System.getUriFor(TRICKY_AUTO_TARGET), false,
                mSettingsObserver);
        resolver.registerContentObserver(Settings.Secure.getUriFor(TENSOR_SPOOF), false,
                mSettingsObserver);
        resolver.registerContentObserver(Settings.Secure.getUriFor(TENSOR_SPOOF_EXPIRES_AT), false,
                mSettingsObserver);
        resolver.registerContentObserver(Settings.Secure.getUriFor(TENSOR_TARGETS), false,
                mSettingsObserver);
        resolver.registerContentObserver(Settings.Secure.getUriFor(TRICKY_KEYBOX_ALERTS), false,
                mSettingsObserver);
        mSettingsObserverRegistered = true;
    }

    private void unregisterSettingsObserver() {
        if (!mSettingsObserverRegistered) return;
        if (isAdded()) {
            requireContext().getContentResolver().unregisterContentObserver(mSettingsObserver);
        }
        mSettingsObserverRegistered = false;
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
        bindHiddenGlobalSwitch("refined_settings_hide_developer_options",
                DEVELOPMENT_ENABLED);
        bindHiddenGlobalSwitch("refined_settings_hide_adb", ADB_ENABLED, ADB_WIFI_ENABLED);

        findPreference("refined_settings_keybox_fetch").setOnPreferenceClickListener(p -> {
            fetchKeybox();
            return true;
        });
        findPreference("refined_settings_keybox_source").setOnPreferenceClickListener(p -> {
            showKeyboxSourceEditor(false);
            return true;
        });
        findPreference("refined_settings_keybox_import").setOnPreferenceClickListener(p -> {
            mKeyboxImportLauncher.launch(new String[] {"*/*"});
            return true;
        });
        findPreference("refined_settings_keybox_check").setOnPreferenceClickListener(p -> {
            checkKeybox();
            return true;
        });
        findPreference("refined_settings_keybox_delete").setOnPreferenceClickListener(p -> {
            putSecure(TRICKY_KEYBOX, "");
            clearKeyboxCheckState();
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
            if (!putSecure(settingKey, Boolean.TRUE.equals(value) ? "1" : "0")) {
                toast(R.string.refined_settings_import_error);
                return false;
            }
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
            boolean structurallyValid = isStructurallyValidKeybox(xml);
            KeyboxInspector.Summary summary = structurallyValid
                    ? KeyboxInspector.describe(xml) : null;
            if (xml == null) {
                keybox.setSummary(raw.isEmpty() ? R.string.refined_settings_keybox_missing
                        : R.string.refined_settings_keybox_invalid);
            } else if (!structurallyValid) {
                keybox.setSummary(R.string.refined_settings_keybox_invalid);
            } else if (persistedKeyboxCheckSummary() != null) {
                keybox.setSummary(persistedKeyboxCheckSummary());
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
        final boolean developerOptionsEnabled = DevelopmentSettingsEnabler
                .isDevelopmentSettingsEnabled(requireContext());
        Preference developerOptions = findPreference("refined_settings_developer_options");
        if (developerOptions != null) {
            developerOptions.setVisible(developerOptionsEnabled);
        }
        SwitchPreferenceCompat hideDeveloperOptions = findPreference(
                "refined_settings_hide_developer_options");
        if (hideDeveloperOptions != null) {
            hideDeveloperOptions.setChecked(!developerOptionsEnabled);
        }
        refreshHiddenGlobalSwitch("refined_settings_hide_adb", ADB_ENABLED, ADB_WIFI_ENABLED);
        Preference hideAdb = findPreference("refined_settings_hide_adb");
        if (hideAdb != null) {
            hideAdb.setEnabled(developerOptionsEnabled);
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
        notifyUiChanged();
    }

    private static boolean isStructurallyValidKeybox(String xml) {
        if (xml == null) return false;
        try {
            return KeyBoxManager.validate(xml) == null;
        } catch (Exception e) {
            return false;
        }
    }

    /** Callback used by the Compose surface to re-read secure settings after an async action. */
    public void setUiRefreshCallback(Runnable callback) {
        mUiRefreshCallback = callback;
        if (callback != null && isAdded()) callback.run();
    }

    public void clearUiRefreshCallback(Runnable callback) {
        if (mUiRefreshCallback == callback) mUiRefreshCallback = null;
    }

    private void notifyUiChanged() {
        if (mUiRefreshCallback != null && isAdded()) mUiRefreshCallback.run();
    }

    public String getStringForUi(int resId) {
        return getString(resId);
    }

    public boolean hasPifConfigForUi() {
        return !secureValue(PIF_CONFIG).isEmpty();
    }

    public String getPifConfigSummaryForUi() {
        String raw = secureValue(PIF_CONFIG);
        return raw.isEmpty() ? getString(R.string.refined_settings_no_config)
                : getString(R.string.refined_settings_config_loaded, pifFingerprint(raw));
    }

    public boolean isPifEnabledForUi() {
        return readSystemBoolean(PIF_ENABLED, true);
    }

    public void setPifEnabledForUi(boolean enabled) {
        if (!putSystem(PIF_ENABLED, enabled ? 1 : 0)) {
            toast(R.string.refined_settings_import_error);
            return;
        }
        refreshPreferences();
    }

    public boolean getPifFlagForUi(String key, boolean defaultValue) {
        return readPifFlag(key, defaultValue);
    }

    public boolean getSecureFlagForUi(String key, boolean defaultValue) {
        return readBoolean(key, defaultValue);
    }

    public boolean hasKeyboxForUi() {
        return isStructurallyValidKeybox(KeyboxInspector.decode(secureValue(TRICKY_KEYBOX)));
    }

    public boolean isTrickyStoreEnabledForUi() {
        return readSystemBoolean(TRICKY_ENABLED, true);
    }

    public void setTrickyStoreEnabledForUi(boolean enabled) {
        if (!putSystem(TRICKY_ENABLED, enabled ? 1 : 0)) {
            toast(R.string.refined_settings_import_error);
            return;
        }
        refreshPreferences();
    }

    public boolean isAutoTargetEnabledForUi() {
        return readSystemBoolean(TRICKY_AUTO_TARGET, false);
    }

    public void setAutoTargetEnabledForUi(boolean enabled) {
        if (!putSystem(TRICKY_AUTO_TARGET, enabled ? 1 : 0)) {
            toast(R.string.refined_settings_import_error);
            return;
        }
        refreshPreferences();
    }

    public boolean isTensorSpoofEnabledForUi() {
        return readBoolean(TENSOR_SPOOF, false);
    }

    public void setTensorSpoofEnabledForUi(boolean enabled) {
        if (!putSecure(TENSOR_SPOOF, enabled ? "1" : "0")) {
            toast(R.string.refined_settings_import_error);
            return;
        }
        if (!enabled) putSecure(TENSOR_SPOOF_EXPIRES_AT, "0");
        refreshPreferences();
    }

    public String getTensorTargetsSummaryForUi() {
        String raw = secureValue(TENSOR_TARGETS);
        if (raw.isEmpty()) return getString(R.string.refined_settings_tensor_targets_none);
        int count = 0;
        for (String target : raw.split(",")) {
            if (!target.trim().isEmpty()) count++;
        }
        return getString(R.string.refined_settings_tensor_targets_count, count);
    }

    public boolean isTensorTimedForUi() {
        long expiresAt = Settings.Secure.getLong(requireContext().getContentResolver(),
                TENSOR_SPOOF_EXPIRES_AT, 0L);
        return expiresAt > System.currentTimeMillis();
    }

    public void setTensorTimedForUi(boolean enabled) {
        long expiresAt = enabled
                ? System.currentTimeMillis() + 60L * 60L * 1000L : 0L;
        if (!putSecure(TENSOR_SPOOF_EXPIRES_AT, Long.toString(expiresAt))) {
            toast(R.string.refined_settings_import_error);
            return;
        }
        refreshPreferences();
    }

    public void editTensorTargetsForUi() {
        showEditor(getString(R.string.refined_settings_tensor_targets_title),
                secureValue(TENSOR_TARGETS), TENSOR_TARGETS);
    }

    public boolean areKeyboxAlertsEnabledForUi() {
        return readBoolean(TRICKY_KEYBOX_ALERTS, true);
    }

    public void setKeyboxAlertsEnabledForUi(boolean enabled) {
        if (!putSecure(TRICKY_KEYBOX_ALERTS, enabled ? "1" : "0")) {
            toast(R.string.refined_settings_import_error);
            return;
        }
        refreshPreferences();
    }

    public boolean isKeyboxCheckInProgressForUi() {
        return mKeyboxCheckInProgress;
    }

    public boolean isKeyboxFetchAllowedForUi() {
        String status = normalizeRevocationStatus(secureValue(TRICKY_LAST_STATUS));
        if (!"VALID".equals(status)) return true;
        String xml = KeyboxInspector.decode(secureValue(TRICKY_KEYBOX));
        return xml == null || !KeyboxInspector.hashOf(xml).equals(secureValue(TRICKY_LAST_HASH));
    }

    public String getKeyboxRevocationStatusForUi() {
        String status = normalizeRevocationStatus(secureValue(TRICKY_LAST_STATUS));
        String xml = KeyboxInspector.decode(secureValue(TRICKY_KEYBOX));
        if (xml == null || !KeyboxInspector.hashOf(xml).equals(secureValue(TRICKY_LAST_HASH))) {
            status = "";
        }
        if (status.isEmpty()) {
            return hasKeyboxForUi() ? getString(R.string.refined_settings_keybox_not_checked)
                    : getString(R.string.refined_settings_keybox_missing);
        }
        String reason = secureValue(TRICKY_LAST_REASON);
        String summary = getString(R.string.refined_settings_keybox_check_result,
                status, reason.isEmpty() ? getString(R.string.refined_settings_saved) : reason);
        long checkedAt = Settings.Secure.getLong(requireContext().getContentResolver(),
                TRICKY_LAST_CHECKED, 0L);
        if (checkedAt > 0L) {
            summary += "\n" + android.text.format.DateFormat.format(
                    "yyyy-MM-dd HH:mm", checkedAt);
        }
        return summary;
    }

    public String getKeyboxRevocationChipForUi() {
        String status = normalizeRevocationStatus(secureValue(TRICKY_LAST_STATUS));
        String xml = KeyboxInspector.decode(secureValue(TRICKY_KEYBOX));
        if (xml == null || !KeyboxInspector.hashOf(xml).equals(secureValue(TRICKY_LAST_HASH))) {
            status = "";
        }
        return status.isEmpty() ? getString(R.string.refined_settings_keybox_unchecked) : status;
    }

    public String getKeyboxStatusForUi() {
        String raw = secureValue(TRICKY_KEYBOX);
        String xml = KeyboxInspector.decode(raw);
        if (xml == null) {
            return raw.isEmpty() ? getString(R.string.refined_settings_keybox_missing)
                    : getString(R.string.refined_settings_keybox_invalid);
        }
        if (!isStructurallyValidKeybox(xml)) {
            return getString(R.string.refined_settings_keybox_invalid);
        }
        String persisted = persistedKeyboxCheckSummary();
        if (persisted != null) return persisted;
        KeyboxInspector.Summary summary = KeyboxInspector.describe(xml);
        if (summary == null) {
            return getString(R.string.refined_settings_keybox_loaded,
                    xml.getBytes(StandardCharsets.UTF_8).length);
        }
        return getString(R.string.refined_settings_keybox_loaded_details,
                xml.getBytes(StandardCharsets.UTF_8).length, summary.keyCount,
                summary.certificateCount, summary.algorithms);
    }

    public String getKeyboxSourceForUi() {
        return KeyboxFetcher.normalizeSource(secureValue(TRICKY_KEYBOX_SOURCE));
    }

    public boolean isDeveloperOptionsEnabledForUi() {
        return DevelopmentSettingsEnabler.isDevelopmentSettingsEnabled(requireContext());
    }

    public boolean isAdbHiddenForUi() {
        return areGlobalSettingsHidden(ADB_ENABLED, ADB_WIFI_ENABLED);
    }

    public void startPifImportForUi() {
        mPifImportLauncher.launch("text/*");
    }

    public void fetchPifForUi() {
        fetchPif();
    }

    public void setPifFlagForUi(String key, boolean value) {
        if (!writePifFlag(key, value)) {
            toast(R.string.refined_settings_no_config);
            return;
        }
        refreshPreferences();
    }

    public void setSecureFlagForUi(String key, boolean value) {
        if (!putSecure(key, value ? "1" : "0")) {
            toast(R.string.refined_settings_import_error);
            return;
        }
        refreshPreferences();
    }

    public void deletePifForUi() {
        if (!putSecure(PIF_CONFIG, "")) {
            toast(R.string.refined_settings_import_error);
            return;
        }
        refreshPreferences();
        toast(R.string.refined_settings_removed);
    }

    public void resetPifFlagsForUi() {
        if (!hasPifConfigForUi()) {
            toast(R.string.refined_settings_no_config);
            return;
        }
        // Keep the selected profile and restore the same defaults used by the framework.
        writePifFlag("spoofBuild", true);
        writePifFlag("spoofProps", true);
        writePifFlag("spoofProvider", false);
        writePifFlag("spoofSignature", false);
        writePifFlag("spoofVendingBuild", true);
        writePifFlag("spoofVendingSdk", false);
        writePifFlag("DEBUG", false);
        refreshPreferences();
        toast(R.string.refined_settings_saved);
    }

    public void showPifConfigEditorForUi() {
        showEditor(getString(R.string.refined_settings_pif_config_title),
                secureValue(PIF_CONFIG), PIF_CONFIG);
    }

    public void startKeyboxImportForUi() {
        mKeyboxImportLauncher.launch(new String[] {"*/*"});
    }

    public void fetchKeyboxForUi() {
        fetchKeybox();
    }

    public void checkKeyboxForUi() {
        checkKeybox();
    }

    public void deleteKeyboxForUi() {
        if (!putSecure(TRICKY_KEYBOX, "")) {
            toast(R.string.refined_settings_import_error);
            return;
        }
        clearKeyboxCheckState();
        refreshPreferences();
        toast(R.string.refined_settings_removed);
    }

    public void showKeyboxSourceEditorForUi() {
        showKeyboxSourceEditor(false);
    }

    public void editSecureValueForUi(String title, String key) {
        showEditor(title, secureValue(key), key);
    }

    public void showResetConfirmationForUi() {
        showResetConfirmation();
    }

    public void setDeveloperOptionsHiddenForUi(boolean hidden) {
        DevelopmentSettingsEnabler.setDevelopmentSettingsEnabled(requireContext(), !hidden);
        if (hidden) {
            putGlobal(ADB_ENABLED, 0);
            putGlobal(ADB_WIFI_ENABLED, 0);
        }
        refreshPreferences();
    }

    public void setAdbHiddenForUi(boolean hidden) {
        if (!hidden && !isDeveloperOptionsEnabledForUi()) return;
        putGlobal(ADB_ENABLED, hidden ? 0 : 1);
        putGlobal(ADB_WIFI_ENABLED, hidden ? 0 : 1);
        refreshPreferences();
    }

    public void openDeveloperOptionsForUi() {
        new SubSettingLauncher(requireContext())
                .setDestination(com.android.settings.development
                        .DevelopmentSettingsDashboardFragment.class.getName())
                .setSourceMetricsCategory(getMetricsCategory())
                .launch();
    }

    private void refreshSwitch(String key, String settingKey, boolean defaultValue) {
        SwitchPreferenceCompat preference = findPreference(key);
        if (preference == null) return;
        boolean value = settingKey.startsWith("spoof") && !PIF_PHOTOS.equals(settingKey)
                && !PIF_NETFLIX.equals(settingKey) && !PIF_SNAPCHAT.equals(settingKey)
                ? readPifFlag(settingKey, defaultValue) : readBoolean(settingKey, defaultValue);
        preference.setChecked(value);
    }

    private void bindHiddenGlobalSwitch(String key, String... settingKeys) {
        SwitchPreferenceCompat preference = findPreference(key);
        if (preference == null) return;
        final boolean isDeveloperOptionsSwitch = DEVELOPMENT_ENABLED.equals(settingKeys[0]);
        preference.setPersistent(false);
        preference.setChecked(isDeveloperOptionsSwitch
                ? !DevelopmentSettingsEnabler.isDevelopmentSettingsEnabled(requireContext())
                : areGlobalSettingsHidden(settingKeys));
        preference.setOnPreferenceChangeListener((p, value) -> {
            final boolean hidden = Boolean.TRUE.equals(value);
            if (!isDeveloperOptionsSwitch && !hidden
                    && !DevelopmentSettingsEnabler.isDevelopmentSettingsEnabled(
                            requireContext())) {
                return false;
            }
            if (isDeveloperOptionsSwitch) {
                DevelopmentSettingsEnabler.setDevelopmentSettingsEnabled(
                        requireContext(), !hidden);
            } else {
                for (String settingKey : settingKeys) {
                    putGlobal(settingKey, hidden ? 0 : 1);
                }
            }
            // Android disables ADB when Developer options is disabled. Keep the same invariant
            // here so a hidden development menu never leaves an active debugging transport.
            if (isDeveloperOptionsSwitch && hidden) {
                putGlobal(ADB_ENABLED, 0);
                putGlobal(ADB_WIFI_ENABLED, 0);
            }
            refreshPreferences();
            return true;
        });
    }

    private void refreshHiddenGlobalSwitch(String key, String... settingKeys) {
        SwitchPreferenceCompat preference = findPreference(key);
        if (preference != null) preference.setChecked(areGlobalSettingsHidden(settingKeys));
    }

    private boolean areGlobalSettingsHidden(String... settingKeys) {
        for (String settingKey : settingKeys) {
            if (readGlobalBoolean(settingKey, false)) return false;
        }
        return true;
    }

    private boolean readGlobalBoolean(String key, boolean defaultValue) {
        return Settings.Global.getInt(requireContext().getContentResolver(), key,
                defaultValue ? 1 : 0) != 0;
    }

    private void putGlobal(String key, int value) {
        Settings.Global.putInt(requireContext().getContentResolver(), key, value);
    }

    private void importPif(Uri uri) {
        if (uri == null || !isAdded()) return;
        try {
            byte[] bytes;
            try (java.io.InputStream input = requireContext().getContentResolver()
                    .openInputStream(uri)) {
                if (input == null) throw new java.io.IOException("No input stream");
                bytes = readAllBytes(input, MAX_PIF_IMPORT_BYTES);
            }
            String content = PifFetcher.decodeUtf8(bytes).trim();
            JSONObject config = normalizePifPayload(content);
            config.put("manually_imported", true);
            if (!putSecure(PIF_CONFIG, config.toString(2))) {
                throw new java.io.IOException("Could not save PIF config");
            }
            updatePatchFromPif(config);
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
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.refined_settings_pif_fetch_title)
                .setItems(labels, (dialog, which) -> fetchPifConfig(devices.get(which)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void fetchPifConfig(PifFetcher.Device device) {
        toast(R.string.refined_settings_pif_fetching_config);
        mExecutor.execute(() -> {
            try {
                JSONObject config = PifFetcher.buildConfig(device);
                post(() -> {
                    if (!putSecure(PIF_CONFIG, config.toString())) {
                        toast(R.string.refined_settings_import_error);
                        return;
                    }
                    updatePatchFromPif(config);
                    refreshPreferences();
                    toast(R.string.refined_settings_pif_fetched);
                });
            } catch (Exception e) {
                postToast(R.string.refined_settings_pif_fetch_error);
            }
        });
    }

    private static byte[] readAllBytes(java.io.InputStream input, int maxBytes)
            throws java.io.IOException {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        int total = 0;
        while ((count = input.read(buffer)) != -1) {
            if (count > maxBytes - total) {
                throw new java.io.IOException("PIF config is too large");
            }
            output.write(buffer, 0, count);
            total += count;
        }
        return output.toByteArray();
    }

    private static JSONObject normalizePifPayload(String raw) throws Exception {
        if (raw == null || raw.trim().isEmpty()) {
            throw new java.io.IOException("PIF config is empty");
        }
        String content = raw.trim();
        JSONObject config;
        if (content.startsWith("{")) {
            config = new JSONObject(content);
        } else {
            config = new JSONObject();
            for (String line : content.split("\\r?\\n")) {
                String value = line.trim();
                if (value.isEmpty() || value.startsWith("#") || value.startsWith("//")) {
                    continue;
                }
                int separator = value.indexOf('=');
                if (separator <= 0) continue;
                String key = value.substring(0, separator).trim();
                String item = value.substring(separator + 1).trim();
                if (!key.isEmpty()) config.put(key, item);
            }
        }
        String fingerprint = config.optString("FINGERPRINT", "").trim();
        if (fingerprint.isEmpty() || !PifFetcher.isValidFingerprint(fingerprint)) {
            throw new java.io.IOException("PIF config has no valid FINGERPRINT");
        }
        config.put("FINGERPRINT", fingerprint);
        return config;
    }

    private void fetchKeybox() {
        if (!isKeyboxFetchAllowedForUi()) {
            toast(R.string.refined_settings_keybox_fetch_blocked);
            return;
        }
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
                    if (!putSecure(TRICKY_KEYBOX, Base64.encodeToString(
                            content.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP))) {
                        toast(R.string.refined_settings_import_error);
                        return;
                    }
                    persistKeyboxCheckState(report);
                    refreshPreferences();
                    toast(isOnlineTrusted(report) ? R.string.refined_settings_keybox_fetched
                            : R.string.refined_settings_saved);
                });
            } catch (Exception e) {
                post(() -> showKeyboxRejected(e.getMessage(), true));
            }
        });
    }

    private void importKeybox(Uri uri) {
        if (uri == null || !isAdded()) return;
        final android.content.Context context = requireContext().getApplicationContext();
        toast(R.string.refined_settings_keybox_checking);
        mExecutor.execute(() -> {
            try (java.io.InputStream input = context.getContentResolver().openInputStream(uri)) {
                if (input == null) throw new java.io.IOException("No input stream");
                String content = KeyboxFetcher.extractCapture(KeyboxFetcher.readCapture(input));
                String validation = KeyBoxManager.validate(content);
                if (validation != null) {
                    post(() -> showKeyboxRejected(validation, false));
                    return;
                }
                KeyboxInspector.Report report = KeyboxInspector.inspect(content);
                if (isKeyboxRejected(report)) {
                    post(() -> showKeyboxRejected(report.reason, false));
                    return;
                }
                post(() -> {
                    if (!putSecure(TRICKY_KEYBOX, Base64.encodeToString(
                            content.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP))) {
                        toast(R.string.refined_settings_import_error);
                        return;
                    }
                    persistKeyboxCheckState(report);
                    refreshPreferences();
                    toast(R.string.refined_settings_saved);
                });
            } catch (Exception e) {
                post(() -> showKeyboxRejected(e.getMessage(), false));
            }
        });
    }

    private static boolean isKeyboxRejected(KeyboxInspector.Report report) {
        // KeyBoxManager.validate() and the inspector must both accept the material before this
        // method is reached. Online trust is a separate state: UNVERIFIED and UNTRUSTED_ROOT
        // are never called VALID, but they do not discard a structurally valid user keybox.
        return report.status == KeyboxInspector.Status.CHAIN_INVALID
                || report.status == KeyboxInspector.Status.REVOKED
                || report.status == KeyboxInspector.Status.SUSPENDED
                || report.status == KeyboxInspector.Status.EXPIRED;
    }

    private static boolean isOnlineTrusted(KeyboxInspector.Report report) {
        return report.status == KeyboxInspector.Status.VALID
                || report.status == KeyboxInspector.Status.EXPIRING_SOON;
    }

    private void showKeyboxSourceEditor(boolean fetchAfterSave) {
        EditText input = new EditText(requireContext());
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint(R.string.refined_settings_keybox_source_hint);
        input.setText(secureValue(TRICKY_KEYBOX_SOURCE));
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.refined_settings_keybox_source_title)
                .setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.refined_settings_save, (dialog, which) -> {
                    String source = input.getText().toString().trim();
                    if (!KeyboxFetcher.isValidSource(source)) {
                        toast(R.string.refined_settings_keybox_source_invalid);
                        return;
                    }
                    if (!putSecure(TRICKY_KEYBOX_SOURCE, source)) {
                        toast(R.string.refined_settings_import_error);
                        return;
                    }
                    refreshPreferences();
                    toast(R.string.refined_settings_saved);
                    if (fetchAfterSave) fetchKeybox();
                })
                .show();
    }

    private void showKeyboxRejected(String reason, boolean allowSourceEditor) {
        String detail = reason == null || reason.trim().isEmpty()
                ? getString(R.string.refined_settings_keybox_invalid) : reason.trim();
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.refined_settings_keybox_fetch_invalid_title)
                .setMessage(getString(R.string.refined_settings_keybox_fetch_invalid_message,
                        detail))
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.refined_settings_keybox_import_another,
                        (dialog, which) -> mKeyboxImportLauncher.launch(new String[] {"*/*"}));
        if (allowSourceEditor) {
            builder.setPositiveButton(R.string.refined_settings_keybox_use_source,
                    (dialog, which) -> showKeyboxSourceEditor(true));
        }
        builder.show();
    }

    private void checkKeybox() {
        String raw = secureValue(TRICKY_KEYBOX);
        String xml = KeyboxInspector.decode(raw);
        if (xml == null) {
            toast(raw.isEmpty() ? R.string.refined_settings_keybox_missing
                    : R.string.refined_settings_keybox_invalid);
            return;
        }
        if (!isStructurallyValidKeybox(xml)) {
            toast(R.string.refined_settings_keybox_invalid);
            return;
        }
        toast(R.string.refined_settings_keybox_checking);
        startKeyboxCheck(xml, true);
    }

    private void checkKeyboxIfStale() {
        if (mKeyboxCheckInProgress) return;
        String xml = KeyboxInspector.decode(secureValue(TRICKY_KEYBOX));
        if (xml == null || !isStructurallyValidKeybox(xml)) return;
        long checkedAt = Settings.Secure.getLong(requireContext().getContentResolver(),
                TRICKY_LAST_CHECKED, 0L);
        String currentHash = KeyboxInspector.hashOf(xml);
        boolean changed = !currentHash.equals(secureValue(TRICKY_LAST_HASH));
        if (!changed && checkedAt > 0L && System.currentTimeMillis() - checkedAt
                < REVOCATION_CHECK_INTERVAL_MS) return;
        startKeyboxCheck(xml, false);
    }

    private void startKeyboxCheck(String xml, boolean userInitiated) {
        if (mKeyboxCheckInProgress) return;
        mKeyboxCheckInProgress = true;
        mExecutor.execute(() -> {
            KeyboxInspector.Report report;
            try {
                report = KeyboxInspector.inspect(xml);
            } catch (Exception e) {
                report = new KeyboxInspector.Report(KeyboxInspector.Status.UNVERIFIED,
                        e.getMessage());
            }
            mKeyboxCheckInProgress = false;
            final KeyboxInspector.Report result = report;
            post(() -> {
                persistKeyboxCheckState(result);
                refreshPreferences();
                if (userInitiated) {
                    toast(R.string.refined_settings_keybox_checked);
                }
                if (areKeyboxAlertsEnabledForUi()
                        && (result.status == KeyboxInspector.Status.REVOKED
                        || result.status == KeyboxInspector.Status.SUSPENDED
                        || result.status == KeyboxInspector.Status.EXPIRED)) {
                    toast(R.string.refined_settings_keybox_alert,
                            result.status.name());
                }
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
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(title)
                .setView(input)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.refined_settings_save, (dialog, which) -> {
                    String value = input.getText().toString().trim();
                    JSONObject normalizedPif = null;
                    if (PIF_CONFIG.equals(secureKey)) {
                        try {
                            normalizedPif = normalizePifPayload(value);
                            value = normalizedPif.toString(2);
                        } catch (Exception e) {
                            toast(R.string.refined_settings_import_error);
                            return;
                        }
                    } else if (TRICKY_TARGETS.equals(secureKey)) {
                        try {
                            value = RefinedSpoofConfig.normalizeTargets(value);
                        } catch (Exception e) {
                            toast(R.string.refined_settings_target_invalid);
                            return;
                        }
                    } else if (TRICKY_PATCH.equals(secureKey)) {
                        try {
                            value = RefinedSpoofConfig.normalizePatch(value);
                        } catch (Exception e) {
                            toast(R.string.refined_settings_patch_invalid);
                            return;
                        }
                    } else if (GAME_PROPS.equals(secureKey)) {
                        try {
                            value = RefinedSpoofConfig.normalizeGameProps(value);
                        } catch (Exception e) {
                            toast(R.string.refined_settings_game_props_invalid);
                            return;
                        }
                    } else if (TENSOR_TARGETS.equals(secureKey)) {
                        try {
                            value = RefinedSpoofConfig.normalizeTensorTargets(value);
                        } catch (Exception e) {
                            toast(R.string.refined_settings_tensor_target_invalid);
                            return;
                        }
                    }
                    if (!putSecure(secureKey, value)) {
                        toast(R.string.refined_settings_import_error);
                        return;
                    }
                    if (normalizedPif != null) updatePatchFromPif(normalizedPif);
                    refreshPreferences();
                    toast(R.string.refined_settings_saved);
                })
                .show();
    }

    private void showResetConfirmation() {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.refined_settings_reset_confirm_title)
                .setMessage(R.string.refined_settings_reset_confirm_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    boolean success = true;
                    success &= putSecure(PIF_CONFIG, "");
                    success &= putSecure(GAME_PROPS, "");
                    success &= putSecure(TRICKY_TARGETS, TrickyStoreService.DEFAULT_TARGET_LIST);
                    success &= putSecure(TRICKY_PATCH, "");
                    if (!success) {
                        toast(R.string.refined_settings_import_error);
                        return;
                    }
                    clearKeyboxCheckState();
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
                return putSecure(PIF_CONFIG, config.toString());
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
            return putSecure(PIF_CONFIG, updated.toString());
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

    private boolean readSystemBoolean(String key, boolean defaultValue) {
        return Settings.System.getInt(requireContext().getContentResolver(), key,
                defaultValue ? 1 : 0) != 0;
    }

    private boolean putSystem(String key, int value) {
        return Settings.System.putInt(requireContext().getContentResolver(), key, value);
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

    private String persistedKeyboxCheckSummary() {
        String status = normalizeRevocationStatus(secureValue(TRICKY_LAST_STATUS));
        if (status.isEmpty()) return null;
        String xml = KeyboxInspector.decode(secureValue(TRICKY_KEYBOX));
        if (xml == null || !KeyboxInspector.hashOf(xml).equals(secureValue(TRICKY_LAST_HASH))) {
            return null;
        }
        String reason = secureValue(TRICKY_LAST_REASON);
        return getString(R.string.refined_settings_keybox_check_result, status,
                reason.isEmpty() ? getString(R.string.refined_settings_saved) : reason);
    }

    private static String normalizeRevocationStatus(String status) {
        // The framework follows EvoX's listener contract (OK), while the local
        // inspector uses the user-facing VALID label.
        return "OK".equals(status) ? "VALID" : status;
    }

    private void persistKeyboxCheckState(KeyboxInspector.Report report) {
        if (report == null) return;
        putSecure(TRICKY_LAST_STATUS, report.status.name());
        putSecure(TRICKY_LAST_REASON, report.reason);
        String xml = KeyboxInspector.decode(secureValue(TRICKY_KEYBOX));
        putSecure(TRICKY_LAST_HASH, xml == null ? "" : KeyboxInspector.hashOf(xml));
        Settings.Secure.putLong(requireContext().getContentResolver(), TRICKY_LAST_CHECKED,
                System.currentTimeMillis());
    }

    private void clearKeyboxCheckState() {
        putSecure(TRICKY_LAST_STATUS, "");
        putSecure(TRICKY_LAST_REASON, "");
        putSecure(TRICKY_LAST_HASH, "");
        Settings.Secure.putLong(requireContext().getContentResolver(), TRICKY_LAST_CHECKED, 0L);
    }

    private void updatePatchFromPif(JSONObject config) {
        if (!secureValue(TRICKY_PATCH).isEmpty()) return;
        String patch = config.optString("SECURITY_PATCH", "").trim();
        if (!patch.isEmpty() && TrickyStoreService.isValidPatchValue(patch)) {
            putSecure(TRICKY_PATCH, patch);
        }
    }

    private boolean putSecure(String key, String value) {
        return Settings.Secure.putString(requireContext().getContentResolver(), key, value);
    }

    private void toast(int message) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
    }

    private void toast(int message, Object... args) {
        Toast.makeText(requireContext(), getString(message, args), Toast.LENGTH_SHORT).show();
    }
}
