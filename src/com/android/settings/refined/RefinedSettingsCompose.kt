/*
 * Copyright (C) 2026 The Los-Refined Project
 *
 * Portions of the grouped spoofing UI are adapted from Project Infinity-X's
 * InfinitySuite implementation. The corresponding upstream spoofing
 * components carry the following attribution:
 * SPDX-FileCopyrightText: crDroid Android Project
 * SPDX-FileCopyrightText: Evolution X
 * InfinitySuite also credits Max (xyyx) and DarkNess reDefined ROM for its
 * base, tabs, and drawables.
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.android.settings.refined

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import com.android.settings.R
import com.android.settingslib.spa.framework.theme.SettingsDimension
import com.android.settingslib.spa.framework.theme.SettingsRadius
import com.android.settingslib.spa.framework.theme.SettingsTheme
import com.android.settingslib.spa.framework.theme.settingsBackground

private enum class RefinedPage { HOME, PIF, TRICKY_STORE, TENSOR, DEVELOPMENT }

private object RefinedShapes {
    val outer = SettingsRadius.large2
    val inner = SettingsRadius.extraSmall2
    val pill: Shape = CircleShape

    fun forIndex(index: Int, count: Int): Shape = when {
        count <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(
            topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner,
        )
        index == count - 1 -> RoundedCornerShape(
            topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer,
        )
        else -> RoundedCornerShape(inner)
    }
}

private enum class RefinedTone { POSITIVE, WARNING, NEGATIVE, NEUTRAL }

private data class RefinedAction(
    val text: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

private class RefinedGroupScope {
    val items = mutableListOf<@Composable () -> Unit>()

    fun item(content: @Composable () -> Unit) {
        items += content
    }
}

/** Creates the expressive Compose surface while retaining Settings' normal fragment host. */
fun createRefinedSettingsView(
    context: Context,
    host: RefinedSettingsDashboardFragment,
): ComposeView = ComposeView(context).apply {
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    ViewCompat.setNestedScrollingEnabled(this, true)
    setContent {
        SettingsTheme {
            RefinedSettingsContent(host)
        }
    }
}

@Composable
private fun RefinedSettingsContent(host: RefinedSettingsDashboardFragment) {
    var refreshToken by remember { mutableStateOf(0) }
    val listener = remember(host) { Runnable { refreshToken++ } }
    DisposableEffect(host) {
        host.setUiRefreshCallback(listener)
        onDispose { host.clearUiRefreshCallback(listener) }
    }
    // Reading the token makes every host notification re-read secure settings below.
    refreshToken

    var page by rememberSaveable { mutableStateOf(RefinedPage.HOME) }
    when (page) {
        RefinedPage.HOME -> RefinedHome(
            host = host,
            onPif = { page = RefinedPage.PIF },
            onTrickyStore = { page = RefinedPage.TRICKY_STORE },
            onTensor = { page = RefinedPage.TENSOR },
            onDevelopment = { page = RefinedPage.DEVELOPMENT },
        )
        RefinedPage.PIF -> RefinedPifPage(host, onBack = { page = RefinedPage.HOME })
        RefinedPage.TRICKY_STORE -> RefinedTrickyStorePage(
            host,
            onBack = { page = RefinedPage.HOME },
        )
        RefinedPage.TENSOR -> RefinedTensorPage(
            host,
            onBack = { page = RefinedPage.HOME },
        )
        RefinedPage.DEVELOPMENT -> RefinedDevelopmentPage(
            host,
            onBack = { page = RefinedPage.HOME },
        )
    }
}

@Composable
private fun RefinedScreen(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.settingsBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .nestedScroll(rememberNestedScrollInteropConnection())
            .verticalScroll(rememberScrollState())
            .padding(horizontal = SettingsDimension.paddingLarge)
            .padding(top = SettingsDimension.paddingSmall, bottom = 32.dp),
        content = content,
    )
}

@Composable
private fun RefinedGroup(
    title: String,
    content: RefinedGroupScope.() -> Unit,
) {
    val items = RefinedGroupScope().apply(content).items
    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items.forEachIndexed { index, item ->
                CompositionLocalProviderRefinedShape(RefinedShapes.forIndex(index, items.size)) {
                    item()
                }
            }
        }
    }
}

@Composable
private fun CompositionLocalProviderRefinedShape(
    shape: Shape,
    content: @Composable () -> Unit,
) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalRefinedShape provides shape,
        content = content,
    )
}

private val LocalRefinedShape = androidx.compose.runtime.compositionLocalOf<Shape> {
    RoundedCornerShape(RefinedShapes.outer)
}

@Composable
private fun RefinedRow(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    toggleableValue: Boolean = false,
    onToggle: ((Boolean) -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val shape = LocalRefinedShape.current
    val rowModifier = modifier
        .fillMaxWidth()
        .clip(shape)
        .semantics(mergeDescendants = true) {}
        .background(MaterialTheme.colorScheme.surfaceBright)
        .alpha(if (enabled) 1f else 0.38f)
        .then(if (onToggle != null) {
            Modifier.toggleable(
                value = toggleableValue,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = { value -> onToggle?.invoke(value) },
            )
        } else if (onClick != null) {
            Modifier.clickable(enabled = enabled, onClick = onClick)
        } else Modifier)
        .padding(
            start = SettingsDimension.itemPaddingStart,
            end = SettingsDimension.itemPaddingEnd,
            top = SettingsDimension.itemPaddingVertical,
            bottom = SettingsDimension.itemPaddingVertical,
        )

    Row(
        modifier = rowModifier.heightIn(min = SettingsDimension.preferenceMinHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(SettingsDimension.itemIconSize),
            )
            Spacer(Modifier.width(16.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!summary.isNullOrEmpty()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier.widthIn(min = 40.dp),
                contentAlignment = Alignment.Center,
            ) { trailing() }
        }
    }
}

@Composable
private fun RefinedNavRow(
    title: String,
    summary: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    chip: String? = null,
    tone: RefinedTone = RefinedTone.NEUTRAL,
) {
    RefinedRow(
        title = title,
        summary = summary,
        icon = icon,
        enabled = enabled,
        onClick = onClick,
        trailing = if (chip != null) {
            { RefinedStatusChip(chip, tone) }
        } else if (onClick != null) {
            {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else null,
    )
}

@Composable
private fun RefinedSwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    RefinedRow(
        title = title,
        summary = summary,
        icon = icon,
        enabled = enabled,
        toggleableValue = checked,
        onToggle = onCheckedChange,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                thumbContent = {
                    Icon(
                        imageVector = if (checked) Icons.Rounded.Check
                        else Icons.Rounded.Close,
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                    )
                },
            )
        },
    )
}

@Composable
private fun RefinedStatusChip(text: String, tone: RefinedTone) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (tone) {
        RefinedTone.POSITIVE -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        RefinedTone.WARNING -> scheme.secondaryContainer to scheme.onSecondaryContainer
        RefinedTone.NEGATIVE -> scheme.errorContainer to scheme.onErrorContainer
        RefinedTone.NEUTRAL -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
    Surface(
        shape = RefinedShapes.pill,
        color = container,
        contentColor = content,
        modifier = Modifier.widthIn(max = 150.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun RefinedActionRow(actions: List<RefinedAction>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        actions.forEach { action ->
            FilledTonalButton(
                onClick = action.onClick,
                enabled = action.enabled,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp),
                shape = RefinedShapes.pill,
                contentPadding = PaddingValues(horizontal = 12.dp),
            ) {
                Icon(action.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    action.text,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun RefinedPrimaryAction(
    text: String,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
        shape = RefinedShapes.pill,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, maxLines = 1)
    }
}

@Composable
private fun RefinedHeader(title: String, subtitle: String, icon: ImageVector) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SettingsRadius.large2),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun RefinedFooter(text: String) {
    Row(
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            Icons.Rounded.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RefinedBack(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClick) {
            Icon(
                Icons.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.refined_settings_title),
            )
        }
    }
    Spacer(Modifier.size(4.dp))
}

@Composable
private fun RefinedHome(
    host: RefinedSettingsDashboardFragment,
    onPif: () -> Unit,
    onTrickyStore: () -> Unit,
    onTensor: () -> Unit,
    onDevelopment: () -> Unit,
) {
    RefinedScreen {
        RefinedHeader(
            stringResource(R.string.refined_settings_title),
            stringResource(R.string.refined_settings_summary),
            Icons.Rounded.Security,
        )
        RefinedGroup(stringResource(R.string.refined_settings_integrity_category)) {
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_pif_config_title),
                    host.getPifConfigSummaryForUi(),
                    Icons.Rounded.Fingerprint,
                    onClick = onPif,
                )
            }
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_trickystore_category),
                    host.getKeyboxStatusForUi(),
                    Icons.Rounded.VpnKey,
                    onClick = onTrickyStore,
                )
            }
        }
        RefinedGroup(stringResource(R.string.refined_settings_spoofing_category)) {
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_game_props_title),
                    stringResource(R.string.refined_settings_game_props_summary),
                    Icons.Rounded.Tune,
                    onClick = {
                        host.editSecureValueForUi(
                            host.getStringForUi(R.string.refined_settings_game_props_title),
                            "spoof_gameprops_config",
                        )
                    },
                )
            }
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_tensor_title),
                    host.getTensorTargetsSummaryForUi(),
                    Icons.Rounded.Tune,
                    onClick = onTensor,
                )
            }
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_reset_title),
                    stringResource(R.string.refined_settings_reset_summary),
                    Icons.Rounded.History,
                    onClick = host::showResetConfirmationForUi,
                )
            }
        }
        RefinedGroup(stringResource(R.string.refined_settings_development_category)) {
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_developer_options_title),
                    stringResource(R.string.refined_settings_developer_options_summary),
                    Icons.Rounded.Build,
                    onClick = onDevelopment,
                )
            }
        }
    }
}

@Composable
private fun RefinedPifPage(host: RefinedSettingsDashboardFragment, onBack: () -> Unit) {
    val hasConfig = host.hasPifConfigForUi()
    val pifEnabled = host.isPifEnabledForUi()
    val pifFlagItems = refinedPifFlagItems(host, pifEnabled)
    var deleteConfirmation by remember { mutableStateOf(false) }
    var resetConfirmation by remember { mutableStateOf(false) }
    RefinedScreen {
        RefinedBack(onBack)
        RefinedHeader(
            stringResource(R.string.refined_settings_pif_config_title),
            host.getPifConfigSummaryForUi(),
            Icons.Rounded.Fingerprint,
        )
        Spacer(Modifier.size(16.dp))
        RefinedGroup(stringResource(R.string.refined_settings_pif_category)) {
            item {
                RefinedSwitchRow(
                    stringResource(R.string.refined_settings_pif_enabled_title),
                    stringResource(R.string.refined_settings_pif_enabled_summary),
                    checked = pifEnabled,
                ) { host.setPifEnabledForUi(it) }
            }
        }
        RefinedPrimaryAction(
            stringResource(R.string.refined_settings_pif_fetch_title),
            Icons.Rounded.CloudDownload,
            enabled = pifEnabled,
            onClick = host::fetchPifForUi,
        )
        Spacer(Modifier.size(8.dp))
        RefinedActionRow(
            listOf(
                RefinedAction(
                    stringResource(R.string.refined_settings_pif_import_title),
                    Icons.Rounded.FileOpen,
                    enabled = pifEnabled,
                    onClick = host::startPifImportForUi,
                ),
                RefinedAction(
                    stringResource(R.string.delete),
                    Icons.Rounded.DeleteOutline,
                    enabled = hasConfig,
                    onClick = { deleteConfirmation = true },
                ),
            ),
        )
        RefinedGroup(stringResource(R.string.refined_settings_pif_category)) {
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_pif_config_title),
                    host.getPifConfigSummaryForUi(),
                    Icons.Rounded.Policy,
                    enabled = hasConfig && pifEnabled,
                    onClick = host::showPifConfigEditorForUi,
                )
            }
            pifFlagItems.take(6).forEach { item(it) }
        }
        RefinedGroup(stringResource(R.string.refined_settings_spoofing_category)) {
            pifFlagItems.drop(6).forEach { item(it) }
        }
        RefinedNavRow(
            stringResource(R.string.refined_settings_reset_title),
            stringResource(R.string.refined_settings_reset_summary),
            Icons.Rounded.History,
            enabled = hasConfig,
            onClick = { resetConfirmation = true },
        )
        RefinedFooter(stringResource(R.string.refined_settings_pif_fetch_summary))
    }
    if (deleteConfirmation) {
        RefinedConfirmDialog(
            stringResource(R.string.refined_settings_pif_config_title),
            stringResource(R.string.refined_settings_reset_confirm_message),
            stringResource(R.string.delete),
            destructive = true,
            onDismiss = { deleteConfirmation = false },
            onConfirm = { deleteConfirmation = false; host.deletePifForUi() },
        )
    }
    if (resetConfirmation) {
        RefinedConfirmDialog(
            stringResource(R.string.refined_settings_reset_title),
            stringResource(R.string.refined_settings_reset_confirm_message),
            stringResource(R.string.refined_settings_reset_title),
            onDismiss = { resetConfirmation = false },
            onConfirm = { resetConfirmation = false; host.resetPifFlagsForUi() },
        )
    }
}

private fun refinedPifFlagItems(
    host: RefinedSettingsDashboardFragment,
    enabled: Boolean,
): List<@Composable () -> Unit> = listOf(
    {
        RefinedSwitchRow(
            stringResource(R.string.refined_settings_pif_build_title),
            stringResource(R.string.refined_settings_pif_build_summary),
            host.getPifFlagForUi("spoofBuild", true),
            enabled = enabled,
        ) { host.setPifFlagForUi("spoofBuild", it) }
    },
    {
        RefinedSwitchRow(
            stringResource(R.string.refined_settings_pif_props_title),
            stringResource(R.string.refined_settings_pif_props_summary),
            host.getPifFlagForUi("spoofProps", true),
            enabled = enabled,
        ) { host.setPifFlagForUi("spoofProps", it) }
    },
    {
        RefinedSwitchRow(
            stringResource(R.string.refined_settings_pif_provider_title),
            stringResource(R.string.refined_settings_pif_provider_summary),
            host.getPifFlagForUi("spoofProvider", false),
            enabled = enabled,
        ) { host.setPifFlagForUi("spoofProvider", it) }
    },
    {
        RefinedSwitchRow(
            stringResource(R.string.refined_settings_pif_signature_title),
            stringResource(R.string.refined_settings_pif_signature_summary),
            host.getPifFlagForUi("spoofSignature", false),
            enabled = enabled,
        ) { host.setPifFlagForUi("spoofSignature", it) }
    },
    {
        RefinedSwitchRow(
            stringResource(R.string.refined_settings_pif_vending_build_title),
            stringResource(R.string.refined_settings_pif_vending_build_summary),
            host.getPifFlagForUi("spoofVendingBuild", true),
            enabled = enabled,
        ) { host.setPifFlagForUi("spoofVendingBuild", it) }
    },
    {
        RefinedSwitchRow(
            stringResource(R.string.refined_settings_pif_vending_sdk_title),
            stringResource(R.string.refined_settings_pif_vending_sdk_summary),
            host.getPifFlagForUi("spoofVendingSdk", false),
            enabled = enabled,
        ) { host.setPifFlagForUi("spoofVendingSdk", it) }
    },
    {
        RefinedSwitchRow(
            stringResource(R.string.refined_settings_pif_photos_title),
            stringResource(R.string.refined_settings_pif_photos_summary),
            host.getSecureFlagForUi("spoof_pif_photos", true),
            enabled = enabled,
        ) { host.setSecureFlagForUi("spoof_pif_photos", it) }
    },
    {
        RefinedSwitchRow(
            stringResource(R.string.refined_settings_pif_netflix_title),
            stringResource(R.string.refined_settings_pif_netflix_summary),
            host.getSecureFlagForUi("spoof_pif_netflix", false),
            enabled = enabled,
        ) { host.setSecureFlagForUi("spoof_pif_netflix", it) }
    },
    {
        RefinedSwitchRow(
            stringResource(R.string.refined_settings_pif_snapchat_title),
            stringResource(R.string.refined_settings_pif_snapchat_summary),
            host.getSecureFlagForUi("spoof_pif_snapchat", false),
            enabled = enabled,
        ) { host.setSecureFlagForUi("spoof_pif_snapchat", it) }
    },
)

@Composable
private fun RefinedTrickyStorePage(
    host: RefinedSettingsDashboardFragment,
    onBack: () -> Unit,
) {
    val hasKeybox = host.hasKeyboxForUi()
    val trickystoreEnabled = host.isTrickyStoreEnabledForUi()
    var deleteConfirmation by remember { mutableStateOf(false) }
    RefinedScreen {
        RefinedBack(onBack)
        RefinedHeader(
            stringResource(R.string.refined_settings_trickystore_category),
            host.getKeyboxStatusForUi(),
            Icons.Rounded.VpnKey,
        )
        Spacer(Modifier.size(16.dp))
        RefinedGroup(stringResource(R.string.refined_settings_trickystore_category)) {
            item {
                RefinedSwitchRow(
                    stringResource(R.string.refined_settings_trickystore_enabled_title),
                    stringResource(R.string.refined_settings_trickystore_enabled_summary),
                    checked = trickystoreEnabled,
                ) { host.setTrickyStoreEnabledForUi(it) }
            }
        }
        RefinedPrimaryAction(
            stringResource(R.string.refined_settings_keybox_import_title),
            Icons.Rounded.FileOpen,
            enabled = trickystoreEnabled,
            onClick = host::startKeyboxImportForUi,
        )
        Spacer(Modifier.size(8.dp))
        RefinedNavRow(
            stringResource(R.string.refined_settings_keybox_fetch_title),
            stringResource(R.string.refined_settings_keybox_fetch_summary),
            Icons.Rounded.CloudDownload,
            enabled = trickystoreEnabled && host.isKeyboxFetchAllowedForUi(),
            onClick = host::fetchKeyboxForUi,
        )
        Spacer(Modifier.size(8.dp))
        RefinedActionRow(
            listOf(
                RefinedAction(
                    stringResource(R.string.refined_settings_keybox_check_title),
                    Icons.Rounded.Refresh,
                    enabled = hasKeybox && !host.isKeyboxCheckInProgressForUi(),
                    onClick = host::checkKeyboxForUi,
                ),
                RefinedAction(
                    stringResource(R.string.delete),
                    Icons.Rounded.DeleteOutline,
                    enabled = hasKeybox,
                    onClick = { deleteConfirmation = true },
                ),
            ),
        )
        RefinedGroup(stringResource(R.string.refined_settings_trickystore_category)) {
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_keybox_status_title),
                    host.getKeyboxStatusForUi(),
                    Icons.Rounded.Key,
                    chip = if (hasKeybox) stringResource(R.string.refined_settings_saved)
                    else stringResource(R.string.refined_settings_keybox_missing),
                    tone = if (hasKeybox) RefinedTone.POSITIVE else RefinedTone.NEUTRAL,
                )
            }
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_keybox_revocation_title),
                    host.getKeyboxRevocationStatusForUi(),
                    Icons.Rounded.Security,
                    enabled = hasKeybox && !host.isKeyboxCheckInProgressForUi(),
                    onClick = host::checkKeyboxForUi,
                    chip = host.getKeyboxRevocationChipForUi(),
                    tone = RefinedTone.NEUTRAL,
                )
            }
            item {
                RefinedSwitchRow(
                    stringResource(R.string.refined_settings_keybox_alerts_title),
                    stringResource(R.string.refined_settings_keybox_alerts_summary),
                    checked = host.areKeyboxAlertsEnabledForUi(),
                ) { host.setKeyboxAlertsEnabledForUi(it) }
            }
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_keybox_source_title),
                    host.getKeyboxSourceForUi(),
                    Icons.Rounded.Settings,
                    onClick = host::showKeyboxSourceEditorForUi,
                )
            }
        }
        RefinedGroup(stringResource(R.string.refined_settings_trickystore_config_category)) {
            item {
                RefinedSwitchRow(
                    stringResource(R.string.refined_settings_auto_target_title),
                    stringResource(R.string.refined_settings_auto_target_summary),
                    checked = host.isAutoTargetEnabledForUi(),
                ) { host.setAutoTargetEnabledForUi(it) }
            }
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_trickystore_targets_title),
                    stringResource(R.string.refined_settings_trickystore_targets_summary),
                    Icons.Rounded.Tune,
                    onClick = {
                        host.editSecureValueForUi(
                            host.getStringForUi(R.string.refined_settings_trickystore_targets_title),
                            "spoof_trickystore_target",
                        )
                    },
                )
            }
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_trickystore_patch_title),
                    stringResource(R.string.refined_settings_trickystore_patch_summary),
                    Icons.Rounded.Policy,
                    onClick = {
                        host.editSecureValueForUi(
                            host.getStringForUi(R.string.refined_settings_trickystore_patch_title),
                            "spoof_trickystore_patch",
                        )
                    },
                )
            }
        }
        RefinedFooter(stringResource(R.string.refined_settings_keybox_import_summary))
    }
    if (deleteConfirmation) {
        RefinedConfirmDialog(
            stringResource(R.string.refined_settings_keybox_delete_title),
            stringResource(R.string.refined_settings_keybox_delete_summary),
            stringResource(R.string.delete),
            destructive = true,
            onDismiss = { deleteConfirmation = false },
            onConfirm = { deleteConfirmation = false; host.deleteKeyboxForUi() },
        )
    }
}

@Composable
private fun RefinedDevelopmentPage(
    host: RefinedSettingsDashboardFragment,
    onBack: () -> Unit,
) {
    val developerEnabled = host.isDeveloperOptionsEnabledForUi()
    RefinedScreen {
        RefinedBack(onBack)
        RefinedHeader(
            stringResource(R.string.refined_settings_development_category),
            stringResource(R.string.refined_settings_developer_options_summary),
            Icons.Rounded.Build,
        )
        RefinedGroup(stringResource(R.string.refined_settings_developer_options_title)) {
            item {
                RefinedSwitchRow(
                    stringResource(R.string.refined_settings_hide_developer_options_title),
                    stringResource(R.string.refined_settings_hide_developer_options_summary),
                    checked = !developerEnabled,
                    icon = Icons.Rounded.Build,
                ) { host.setDeveloperOptionsHiddenForUi(it) }
            }
            item {
                RefinedSwitchRow(
                    stringResource(R.string.refined_settings_hide_adb_title),
                    stringResource(R.string.refined_settings_hide_adb_summary),
                    checked = host.isAdbHiddenForUi(),
                    enabled = developerEnabled,
                ) { host.setAdbHiddenForUi(it) }
            }
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_developer_options_title),
                    stringResource(R.string.refined_settings_developer_options_summary),
                    Icons.Rounded.Settings,
                    enabled = developerEnabled,
                    onClick = host::openDeveloperOptionsForUi,
                )
            }
        }
        RefinedFooter(stringResource(R.string.refined_settings_developer_options_summary))
    }
}

@Composable
private fun RefinedTensorPage(
    host: RefinedSettingsDashboardFragment,
    onBack: () -> Unit,
) {
    val enabled = host.isTensorSpoofEnabledForUi()
    RefinedScreen {
        RefinedBack(onBack)
        RefinedHeader(
            stringResource(R.string.refined_settings_tensor_title),
            host.getTensorTargetsSummaryForUi(),
            Icons.Rounded.Tune,
        )
        RefinedGroup(stringResource(R.string.refined_settings_tensor_category)) {
            item {
                RefinedSwitchRow(
                    stringResource(R.string.refined_settings_tensor_enabled_title),
                    stringResource(R.string.refined_settings_tensor_enabled_summary),
                    checked = enabled,
                ) { host.setTensorSpoofEnabledForUi(it) }
            }
            item {
                RefinedSwitchRow(
                    stringResource(R.string.refined_settings_tensor_timed_title),
                    stringResource(R.string.refined_settings_tensor_timed_summary),
                    checked = host.isTensorTimedForUi(),
                    enabled = enabled,
                ) { host.setTensorTimedForUi(it) }
            }
            item {
                RefinedNavRow(
                    stringResource(R.string.refined_settings_tensor_targets_title),
                    host.getTensorTargetsSummaryForUi(),
                    Icons.Rounded.Tune,
                    enabled = enabled,
                    onClick = host::editTensorTargetsForUi,
                )
            }
        }
        RefinedFooter(stringResource(R.string.refined_settings_tensor_summary))
    }
}

@Composable
private fun RefinedConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    destructive: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(message, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = if (destructive) {
                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                } else ButtonDefaults.textButtonColors(),
            ) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}
