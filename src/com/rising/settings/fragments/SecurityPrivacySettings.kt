package com.rising.settings.fragments

import android.os.Bundle
import android.os.SystemProperties
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import com.android.internal.logging.nano.MetricsProto.MetricsEvent
import com.android.settings.R
import com.android.settings.SettingsPreferenceFragment
import com.android.settings.core.SubSettingLauncher
import com.android.settingslib.spa.framework.theme.SettingsSpace

class SecurityPrivacySettings : SettingsPreferenceFragment() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requireActivity().title = getString(R.string.security_title)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            ExpressiveTheme {
                SecurityPrivacyContent()
            }
        }
    }

    override fun getMetricsCategory(): Int = MetricsEvent.VIEW_UNKNOWN

    @Composable
    private fun SecurityPrivacyContent() {
        val context = LocalContext.current
        val resolver = context.contentResolver

        var hideCaptureStatus by remember {
            mutableStateOf(Settings.Global.getInt(resolver, Settings.Global.HIDE_SCREEN_CAPTURE_STATUS, 0) != 0)
        }
        var ignoreSecure by remember {
            mutableStateOf(Settings.Global.getInt(resolver, Settings.Global.WINDOW_IGNORE_SECURE, 0) != 0)
        }
        var blockScreenshotDetection by remember {
            mutableStateOf(Settings.Global.getInt(resolver, Settings.Global.EVOLUTION_WINDOW_BLOCK_SCREENSHOT_DETECTION, 0) != 0)
        }
        var blockScreenrecordDetection by remember {
            mutableStateOf(Settings.Global.getInt(resolver, Settings.Global.EVOLUTION_WINDOW_BLOCK_SCREENRECORD_DETECTION, 0) != 0)
        }
        var blockPairip by remember {
            mutableStateOf(SystemProperties.getBoolean("persist.sys.pairip.activity.block", false))
        }
        var noStorageRestrict by remember {
            mutableStateOf(Settings.Global.getInt(resolver, Settings.Global.NO_STORAGE_RESTRICT, 0) != 0)
        }
        var allowDowngrade by remember {
            mutableStateOf(Settings.Global.getInt(resolver, Settings.Global.PM_DOWNGRADE_ALLOWED, 0) != 0)
        }

        ExpressiveScreen {
            ExpressiveGroup(title = stringResource(R.string.security_title)) {
                item {
                    ExpressiveNavRow(
                        title = stringResource(R.string.hide_developer_status_title),
                        summary = stringResource(R.string.hide_developer_status_summary),
                        onClick = {
                            SubSettingLauncher(context)
                                .setDestination(HideDeveloperStatusSettings::class.java.name)
                                .setTitleRes(R.string.hide_developer_status_title)
                                .setSourceMetricsCategory(metricsCategory)
                                .launch()
                        },
                    )
                }
                item {
                    ExpressiveSwitchRow(
                        titleText = stringResource(R.string.hide_screen_capture_status_title),
                        summaryText = stringResource(R.string.hide_screen_capture_status_summary),
                        isChecked = hideCaptureStatus,
                        onChange = {
                            hideCaptureStatus = it
                            Settings.Global.putInt(resolver, Settings.Global.HIDE_SCREEN_CAPTURE_STATUS, if (it) 1 else 0)
                        },
                    )
                }
                item {
                    ExpressiveSwitchRow(
                        titleText = stringResource(R.string.laboratory_ignore_window_secure_title),
                        summaryText = stringResource(R.string.laboratory_ignore_window_secure_summary),
                        isChecked = ignoreSecure,
                        onChange = {
                            ignoreSecure = it
                            Settings.Global.putInt(resolver, Settings.Global.WINDOW_IGNORE_SECURE, if (it) 1 else 0)
                        },
                    )
                }
                item {
                    ExpressiveSwitchRow(
                        titleText = stringResource(R.string.miscellaneous_block_screenshot_detection_title),
                        summaryText = stringResource(R.string.miscellaneous_block_screenshot_detection_summary),
                        isChecked = blockScreenshotDetection,
                        onChange = {
                            blockScreenshotDetection = it
                            Settings.Global.putInt(resolver, Settings.Global.EVOLUTION_WINDOW_BLOCK_SCREENSHOT_DETECTION, if (it) 1 else 0)
                        },
                    )
                }
                item {
                    ExpressiveSwitchRow(
                        titleText = stringResource(R.string.miscellaneous_block_screenrecord_detection_title),
                        summaryText = stringResource(R.string.miscellaneous_block_screenrecord_detection_summary),
                        isChecked = blockScreenrecordDetection,
                        onChange = {
                            blockScreenrecordDetection = it
                            Settings.Global.putInt(resolver, Settings.Global.EVOLUTION_WINDOW_BLOCK_SCREENRECORD_DETECTION, if (it) 1 else 0)
                        },
                    )
                }
                item {
                    ExpressiveSwitchRow(
                        titleText = stringResource(R.string.miscellaneous_pairip_activity_block_title),
                        summaryText = stringResource(R.string.miscellaneous_pairip_activity_block_summary),
                        isChecked = blockPairip,
                        onChange = {
                            blockPairip = it
                            SystemProperties.set("persist.sys.pairip.activity.block", if (it) "true" else "false")
                        },
                    )
                }
                item {
                    ExpressiveSwitchRow(
                        titleText = stringResource(R.string.no_storage_restrict_title),
                        summaryText = stringResource(R.string.no_storage_restrict_summary),
                        isChecked = noStorageRestrict,
                        onChange = {
                            noStorageRestrict = it
                            Settings.Global.putInt(resolver, Settings.Global.NO_STORAGE_RESTRICT, if (it) 1 else 0)
                        },
                    )
                }
                item {
                    ExpressiveSwitchRow(
                        titleText = stringResource(R.string.miscellaneous_app_downgrade_title),
                        summaryText = stringResource(R.string.miscellaneous_app_downgrade_summary),
                        isChecked = allowDowngrade,
                        onChange = {
                            allowDowngrade = it
                            Settings.Global.putInt(resolver, Settings.Global.PM_DOWNGRADE_ALLOWED, if (it) 1 else 0)
                        },
                    )
                }
            }
            Spacer(Modifier.height(SettingsSpace.small1))
        }
    }
}
