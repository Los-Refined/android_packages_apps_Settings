package com.rising.settings.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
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

class RefinedSettings : SettingsPreferenceFragment() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requireActivity().title = getString(R.string.refined_settings_title)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            ExpressiveTheme {
                RefinedSettingsContent()
            }
        }
    }

    override fun getMetricsCategory(): Int = MetricsEvent.VIEW_UNKNOWN

    @Composable
    private fun RefinedSettingsContent() {
        val context = LocalContext.current

        fun openFragment(fragmentClass: Class<*>, titleRes: Int) {
            SubSettingLauncher(context)
                .setDestination(fragmentClass.name)
                .setTitleRes(titleRes)
                .setSourceMetricsCategory(metricsCategory)
                .launch()
        }

        ExpressiveScreen {
            ExpressiveGroup(title = stringResource(R.string.refined_settings_title)) {
                item {
                    ExpressiveNavRow(
                        title = stringResource(R.string.spoofing_title),
                        summary = stringResource(R.string.play_integrity_fix_summary),
                        onClick = { openFragment(Spoof::class.java, R.string.spoofing_title) },
                    )
                }
                item {
                    ExpressiveNavRow(
                        title = stringResource(R.string.security_title),
                        summary = stringResource(R.string.security_summary),
                        onClick = {
                            openFragment(SecurityPrivacySettings::class.java, R.string.security_title)
                        },
                    )
                }
            }
            Spacer(Modifier.height(SettingsSpace.small1))
        }
    }
}
