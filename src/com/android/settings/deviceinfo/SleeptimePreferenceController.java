/*
 * Copyright (C) 2021-2023 crDroid Android Project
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

package com.android.settings.deviceinfo;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.format.DateUtils;

import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;

import com.android.settings.core.PreferenceControllerMixin;
import com.android.settingslib.core.AbstractPreferenceController;
import com.android.settingslib.core.lifecycle.Lifecycle;
import com.android.settingslib.core.lifecycle.LifecycleObserver;
import com.android.settingslib.core.lifecycle.events.OnStart;
import com.android.settingslib.core.lifecycle.events.OnStop;

import java.util.Locale;

/** Displays total deep sleep duration and percentage since boot. */
public class SleeptimePreferenceController extends AbstractPreferenceController
        implements PreferenceControllerMixin, LifecycleObserver, OnStart, OnStop {

    private static final String KEY_SLEEP_TIME = "sleep_time";
    private static final long REFRESH_INTERVAL_MS = 1000L;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mTickRunnable = new Runnable() {
        @Override
        public void run() {
            updateSleepTime();
            mHandler.postDelayed(this, REFRESH_INTERVAL_MS);
        }
    };

    private Preference mPreference;

    public SleeptimePreferenceController(Context context, Lifecycle lifecycle) {
        super(context);
        if (lifecycle != null) {
            lifecycle.addObserver(this);
        }
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public String getPreferenceKey() {
        return KEY_SLEEP_TIME;
    }

    @Override
    public void displayPreference(PreferenceScreen screen) {
        super.displayPreference(screen);
        mPreference = screen.findPreference(KEY_SLEEP_TIME);
        updateSleepTime();
    }

    @Override
    public void onStart() {
        mHandler.removeCallbacks(mTickRunnable);
        mHandler.post(mTickRunnable);
    }

    @Override
    public void onStop() {
        mHandler.removeCallbacks(mTickRunnable);
    }

    private void updateSleepTime() {
        if (mPreference == null) return;
        long elapsedMs = SystemClock.elapsedRealtime();
        long deepSleepMs = Math.max(0L, elapsedMs - SystemClock.uptimeMillis());
        int percentage = elapsedMs > 0L
                ? Math.round((deepSleepMs * 100f) / elapsedMs)
                : 0;
        String formatted = DateUtils.formatElapsedTime(deepSleepMs / 1000L);
        mPreference.setSummary(String.format(Locale.US, "%s (%d%%)", formatted, percentage));
    }
}
