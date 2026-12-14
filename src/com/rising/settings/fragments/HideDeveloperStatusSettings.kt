package com.rising.settings.fragments

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.android.settingslib.spa.framework.theme.SettingsSpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class HideDeveloperStatusSettings : SettingsPreferenceFragment() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requireActivity().title = getString(R.string.hide_developer_status_title)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            ExpressiveTheme {
                HideDeveloperStatusContent()
            }
        }
    }

    override fun getMetricsCategory(): Int = MetricsEvent.VIEW_UNKNOWN

    private data class AppEntry(
        val packageName: String,
        val label: String,
        val isSystem: Boolean,
        val icon: Drawable?,
    )

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    private fun HideDeveloperStatusContent() {
        val context = LocalContext.current
        val resolver = context.contentResolver
        val pm = context.packageManager
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

        var searchQuery by remember { mutableStateOf("") }
        var showSystem by remember { mutableStateOf(false) }
        var allApps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
        var isLoading by remember { mutableStateOf(true) }

        var hiddenPackages by remember {
            val raw = Settings.Secure.getString(resolver, Settings.Secure.HIDE_DEVELOPER_STATUS) ?: ""
            mutableStateOf(
                raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            )
        }

        LaunchedEffect(Unit) {
            allApps = withContext(Dispatchers.IO) {
                pm.getInstalledApplications(PackageManager.MATCH_ALL)
                    .filter {
                        it.packageName != "android"
                            && !it.packageName.startsWith("com.android.")
                            && !it.packageName.startsWith("com.google.android.")
                    }
                    .map { info ->
                        val isSys = (info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                        val label = info.loadLabel(pm).toString()
                        val icon = try { info.loadIcon(pm) } catch (_: Exception) { null }
                        AppEntry(info.packageName, label, isSys, icon)
                    }
            }
            isLoading = false
        }

        val displayedApps = remember(allApps, searchQuery, showSystem, hiddenPackages) {
            allApps.filter { app ->
                (showSystem || !app.isSystem || app.packageName in hiddenPackages) &&
                    (searchQuery.isBlank() ||
                        app.label.contains(searchQuery, ignoreCase = true) ||
                        app.packageName.contains(searchQuery, ignoreCase = true))
            }.sortedWith(
                compareBy<AppEntry>(
                    { it.packageName !in hiddenPackages },
                    { it.label.lowercase() },
                )
            )
        }

        fun updateHidden(newSet: Set<String>, changedPkg: String?) {
            hiddenPackages = newSet
            Settings.Secure.putString(
                resolver,
                Settings.Secure.HIDE_DEVELOPER_STATUS,
                newSet.sorted().joinToString(","),
            )
            if (changedPkg != null) {
                stopPackage(am, changedPkg)
            }
        }

        Column(modifier = Modifier.fillMaxSize().padding(horizontal = SettingsSpace.small1)) {
            Spacer(Modifier.height(SettingsSpace.small1))
            AppPickerSearchField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
            )
            Spacer(Modifier.height(SettingsSpace.small1))
            ExpressiveSwitchRow(
                titleText = stringResource(R.string.show_system_apps),
                summaryText = "",
                isChecked = showSystem,
                onChange = { showSystem = it },
            )
            Spacer(Modifier.height(SettingsSpace.small1))

            if (isLoading) {
                ExpressiveLoadingBox(Modifier.fillMaxSize())
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(displayedApps, key = { _, app -> app.packageName }) { index, app ->
                        val isHidden = app.packageName in hiddenPackages
                        AppPickerItem(
                            packageName = app.packageName,
                            label = app.label,
                            icon = app.icon,
                            isSystem = app.isSystem,
                            checked = isHidden,
                            shapes = expressiveRowShapes(index = index, count = displayedApps.size),
                            onToggle = { newChecked ->
                                val next = if (newChecked) hiddenPackages + app.packageName
                                           else hiddenPackages - app.packageName
                                updateHidden(next, app.packageName)
                            },
                        )
                    }
                }
            }
        }
    }
}
