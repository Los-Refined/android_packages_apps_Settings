/*
 * Copyright (C) 2019 The Android Open Source Project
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

package com.android.settings.deviceinfo.firmwareversion;

import android.content.Context;
import android.text.TextUtils;
import android.util.Log;

import androidx.preference.Preference;

import com.android.settings.core.BasePreferenceController;
import com.android.settingslib.DeviceInfoUtils;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

// LINT.IfChange
public class KernelVersionPreferenceController extends BasePreferenceController {

    private static final String TAG = "KernelVersionPrefCtrl";
    private static final String FILENAME_PROC_VERSION = "/proc/version";

    private boolean mFullKernelVersion = false;

    public KernelVersionPreferenceController(Context context, String preferenceKey) {
        super(context, preferenceKey);
    }

    @Override
    public int getAvailabilityStatus() {
        return AVAILABLE;
    }

    @Override
    public CharSequence getSummary() {
        return DeviceInfoUtils.getFormattedKernelVersion(mContext);
    }

    @Override
    public boolean handlePreferenceTreeClick(Preference preference) {
        if (!TextUtils.equals(preference.getKey(), getPreferenceKey())) {
            return false;
        }
        mFullKernelVersion = !mFullKernelVersion;
        preference.setSummary(
                mFullKernelVersion
                        ? getFullKernelVersion()
                        : DeviceInfoUtils.getFormattedKernelVersion(mContext));
        return true;
    }

    private CharSequence getFullKernelVersion() {
        try (BufferedReader reader = new BufferedReader(new FileReader(FILENAME_PROC_VERSION), 256)) {
            String line = reader.readLine();
            return !TextUtils.isEmpty(line)
                    ? line
                    : DeviceInfoUtils.getFormattedKernelVersion(mContext);
        } catch (IOException e) {
            Log.e(TAG, "IO Exception when getting kernel version for Device Info screen", e);
            return DeviceInfoUtils.getFormattedKernelVersion(mContext);
        }
    }
}
// LINT.ThenChange(KernelVersionPreference.kt)
