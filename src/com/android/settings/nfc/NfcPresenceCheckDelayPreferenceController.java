/*
 * Copyright (C) 2026 The Android Open Source Project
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

package com.android.settings.nfc;

import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

import androidx.preference.ListPreference;
import androidx.preference.Preference;

import com.android.settings.R;
import com.android.settings.core.BasePreferenceController;
import com.android.settings.core.PreferenceControllerMixin;

public class NfcPresenceCheckDelayPreferenceController extends BasePreferenceController
        implements PreferenceControllerMixin, Preference.OnPreferenceChangeListener {

    private static final String SETTING_KEY = "nfc_presence_check_delay_ms";
    private static final int DEFAULT_DELAY = 1000;

    public NfcPresenceCheckDelayPreferenceController(Context context, String preferenceKey) {
        super(context, preferenceKey);
    }

    @Override
    public int getAvailabilityStatus() {
        return mContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_NFC_ANY)
                ? AVAILABLE : UNSUPPORTED_ON_DEVICE;
    }

    @Override
    public void updateState(Preference preference) {
        final ListPreference listPreference = (ListPreference) preference;
        int delay = Settings.Global.getInt(
                mContext.getContentResolver(), SETTING_KEY, DEFAULT_DELAY);
        if (listPreference.findIndexOfValue(String.valueOf(delay)) < 0) {
            delay = DEFAULT_DELAY;
        }
        listPreference.setValue(String.valueOf(delay));
        listPreference.setSummary(mContext.getString(
                R.string.nfc_presence_check_delay_summary, delay));
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        final int delay;
        try {
            delay = Integer.parseInt((String) newValue);
        } catch (NumberFormatException e) {
            return false;
        }

        if (delay < 125 || delay > 5000) {
            return false;
        }

        Settings.Global.putInt(mContext.getContentResolver(), SETTING_KEY, delay);
        ((ListPreference) preference).setSummary(
                mContext.getString(R.string.nfc_presence_check_delay_summary, delay));
        return true;
    }
}
