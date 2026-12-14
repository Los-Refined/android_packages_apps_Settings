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

package com.android.settings.nfc

import android.Manifest.permission.WRITE_SECURE_SETTINGS
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.provider.Settings
import com.android.settings.R
import com.android.settings.connecteddevice.NfcAndPaymentFragment
import com.android.settings.flags.Flags
import com.android.settingslib.metadata.ProvidePreferenceScreen
import com.android.settingslib.metadata.SensitivityLevel
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.category.Category
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.HardwareUnsupported
import com.android.settingslib.metadata.preferencesapi.types.AnyBoolean
import com.android.settingslib.metadata.preferencesapi.types.CustomEnum
import com.android.settingslib.metadata.preferencesapi.types.EnumApiWithRes

enum class NfcPresenceCheckDelay(
    override val asApiValue: Int,
    override val purpose: Int,
) : EnumApiWithRes<Int> {
    MS_125(125, R.string.nfc_presence_check_delay_125),
    MS_250(250, R.string.nfc_presence_check_delay_250),
    MS_500(500, R.string.nfc_presence_check_delay_500),
    MS_1000(1000, R.string.nfc_presence_check_delay_1000),
    MS_2000(2000, R.string.nfc_presence_check_delay_2000),
    MS_5000(5000, R.string.nfc_presence_check_delay_5000),
}

@ProvidePreferenceScreen(NfcAndPaymentApiScreen.KEY) // Matches the existing screen key
class NfcAndPaymentApiScreen :
    PreferencesApiScreen(
        key = KEY,
        topLevelSettingsCategory = Category.CONNECTED_DEVICES,
        fragment = NfcAndPaymentFragment::class,
        purpose = R.string.nfc_and_payment_screen_purpose,
    ) {
    init {
        flag { Flags.catalystMigration26q2() }
        preference(
            key = PREFERENCE_KEY_USE_NFC,
            type = AnyBoolean,
            purpose = R.string.use_nfc_purpose,
        ) {
            sensitivityLevel(SensitivityLevel.REQUIRES_CONFIRMATION)
            preconditions(R.string.use_nfc_preconditions) {
                if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_ANY)) {
                    Allowed
                } else {
                    HardwareUnsupported(R.string.use_nfc_unavailable)
                }
            }
            get {
                execute {
                    val adapter = NfcAdapter.getDefaultAdapter(context)
                    adapter?.isEnabled ?: false
                }
            }
            set {
                permissions(WRITE_SECURE_SETTINGS)
                execute { value ->
                    val adapter = NfcAdapter.getDefaultAdapter(context)
                    adapter?.let {
                        if (value) {
                            it.enable()
                        } else {
                            it.disable()
                        }
                    }
                }
            }
        }

        preference(
            key = PREFERENCE_KEY_SECURE_NFC,
            type = AnyBoolean,
            purpose = R.string.require_device_unlock_for_nfc_purpose,
        ) {
            sensitivityLevel(SensitivityLevel.REQUIRES_CONFIRMATION)
            preconditions(R.string.require_device_unlock_for_nfc_preconditions) {
                if (
                    !context.packageManager.hasSystemFeature(
                        PackageManager.FEATURE_NFC_HOST_CARD_EMULATION
                    )
                ) {
                    HardwareUnsupported(R.string.require_device_unlock_for_nfc_unavailable)
                } else {
                    val adapter = NfcAdapter.getDefaultAdapter(context)
                    if (adapter == null) {
                        HardwareUnsupported(R.string.use_nfc_unavailable)
                    } else if (!adapter.isSecureNfcSupported) {
                        HardwareUnsupported(R.string.require_device_unlock_for_nfc_unavailable)
                    } else {
                        Allowed
                    }
                }
            }
            get {
                execute {
                    val adapter = NfcAdapter.getDefaultAdapter(context)
                    adapter?.isSecureNfcEnabled ?: false
                }
            }
            set {
                permissions(WRITE_SECURE_SETTINGS)
                execute { value ->
                    val adapter = NfcAdapter.getDefaultAdapter(context)
                    adapter?.enableSecureNfc(value)
                }
            }
        }

        preference(
            key = PREFERENCE_KEY_PRESENCE_CHECK_DELAY,
            purpose = R.string.nfc_presence_check_delay_purpose,
            type = CustomEnum(
                NfcPresenceCheckDelay::class,
                R.string.nfc_presence_check_delay_purpose,
            ),
        ) {
            preconditions(R.string.nfc_presence_check_delay_preconditions) {
                if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_ANY)) {
                    Allowed
                } else {
                    HardwareUnsupported(R.string.use_nfc_unavailable)
                }
            }
            get {
                execute {
                    when (
                        Settings.Global.getInt(
                            context.contentResolver,
                            PRESENCE_CHECK_DELAY_SETTING,
                            DEFAULT_PRESENCE_CHECK_DELAY,
                        )
                    ) {
                        125 -> NfcPresenceCheckDelay.MS_125
                        250 -> NfcPresenceCheckDelay.MS_250
                        500 -> NfcPresenceCheckDelay.MS_500
                        2000 -> NfcPresenceCheckDelay.MS_2000
                        5000 -> NfcPresenceCheckDelay.MS_5000
                        else -> NfcPresenceCheckDelay.MS_1000
                    }
                }
            }
            set {
                permissions(WRITE_SECURE_SETTINGS)
                execute { value ->
                    Settings.Global.putInt(
                        context.contentResolver,
                        PRESENCE_CHECK_DELAY_SETTING,
                        value.asApiValue,
                    )
                }
            }
        }
    }

    companion object {
        const val KEY = "nfc_and_payment_screen"
        const val PREFERENCE_KEY_USE_NFC = "use_nfc"
        const val PREFERENCE_KEY_SECURE_NFC = "require_device_unlock_for_nfc"
        const val PREFERENCE_KEY_PRESENCE_CHECK_DELAY = "nfc_presence_check_delay"
        const val PRESENCE_CHECK_DELAY_SETTING = "nfc_presence_check_delay_ms"
        const val DEFAULT_PRESENCE_CHECK_DELAY = 1000
        private const val TAG = "NfcAndPaymentApiScreen"
    }
}
