package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AuraThemeType
import com.example.data.DownloadServerMode
import com.example.data.Mp3Quality
import com.example.data.UriSchemeMode
import com.example.settings.AuraSettingsState
import com.example.ui.theme.AuraAllPalettes
import com.example.ui.theme.AuraPaletteSpec

/**
 * 5 dil, varsayılan MP3 kalitesi, 7 tema seçicisi, ekolayzır, arama geçmişi temizleme,
 * hata ayıklama (Test Tonu + URI şeması) ve hakkında ayarları ekranı.
 */
@Composable
fun SettingsScreen(
    settings: AuraSettingsState,
    lastStreamExtractionError: String?,
    onBack: () -> Unit,
    onSelectLanguage: (String) -> Unit,
    onSelectMp3Quality: (Mp3Quality) -> Unit,
    onToggleDarkMode: (Boolean) -> Unit,
    onSelectTheme: (AuraThemeType) -> Unit,
    onOpenEqualizer: () -> Unit,
    onSelectUriScheme: (UriSchemeMode) -> Unit,
    onPlayTestTone: () -> Unit,
    onClearSearchHistory: () -> Unit,
    onToggleFastDownload: (Boolean) -> Unit = {},
    onSelectDownloadServerMode: (DownloadServerMode) -> Unit = {},
    onToggleVolumeNormalization: (Boolean) -> Unit = {},
    onToggleDiscoveryMode: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    var showLanguageDialog by remember { mutableStateOf(false) }

    val languageLabels = mapOf(
        "tr" to stringResource(R.string.settings_language_tr),
        "en" to stringResource(R.string.settings_language_en),
        "es" to stringResource(R.string.settings_language_es),
        "ar" to stringResource(R.string.settings_language_ar),
        "ru" to stringResource(R.string.settings_language_ru)
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Üst gezinme çubuğu
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.player_back)
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineMedium
            )
        }

        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
            // GENEL BÖLÜMÜ
            SettingsSectionTitle(stringResource(R.string.settings_section_general))
            SettingsGroupCard {
                SettingsRowItem(
                    icon = Icons.Rounded.Language,
                    title = stringResource(R.string.settings_language),
                    subtitle = languageLabels[settings.languageCode] ?: settings.languageCode,
                    onClick = { showLanguageDialog = true },
                    testTag = "settings_language_row"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Audiotrack,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.settings_mp3_quality),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        Mp3Quality.entries.forEachIndexed { index, quality ->
                            SegmentedButton(
                                selected = settings.defaultMp3Quality == quality,
                                onClick = { onSelectMp3Quality(quality) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = Mp3Quality.entries.size
                                ),
                                modifier = Modifier.testTag("settings_quality_${quality.kbps}")
                            ) {
                                if (quality == Mp3Quality.Q128) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = "${quality.kbps} kbps",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = stringResource(R.string.quality_fast_tag),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 10.sp
                                            ),
                                            color = MaterialTheme.colorScheme.secondary,
                                            maxLines = 1
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "${quality.kbps} kbps",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = when (settings.defaultMp3Quality) {
                            Mp3Quality.Q128 -> stringResource(R.string.settings_mp3_quality_fast_hint)
                            Mp3Quality.Q192 -> stringResource(R.string.quality_192)
                            Mp3Quality.Q320 -> stringResource(R.string.quality_320)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (settings.defaultMp3Quality == Mp3Quality.Q128) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.testTag("settings_quality_summary")
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                SettingsRowItem(
                    icon = Icons.Rounded.Equalizer,
                    title = stringResource(R.string.equalizer_title),
                    subtitle = stringResource(R.string.settings_equalizer_desc),
                    onClick = onOpenEqualizer,
                    testTag = "settings_equalizer_row"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Ses Seviyesi Eşitleme (LoudnessEnhancer, varsayılan kapalı)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onToggleVolumeNormalization(!settings.volumeNormalizationEnabled) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("settings_volume_normalization_row")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_volume_normalization),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = stringResource(R.string.settings_volume_normalization_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.volumeNormalizationEnabled,
                        onCheckedChange = onToggleVolumeNormalization,
                        modifier = Modifier.testTag("settings_volume_normalization_switch")
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onToggleFastDownload(!settings.fastDownloadEnabled) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("settings_fast_download_row")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_fast_download),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = stringResource(R.string.settings_fast_download_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.fastDownloadEnabled,
                        onCheckedChange = onToggleFastDownload,
                        modifier = Modifier.testTag("settings_fast_download_switch")
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onToggleDiscoveryMode(!settings.discoveryModeEnabled) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("settings_discovery_mode_row")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.StarOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_discovery_mode),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = stringResource(R.string.settings_discovery_mode_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.discoveryModeEnabled,
                        onCheckedChange = onToggleDiscoveryMode,
                        modifier = Modifier.testTag("settings_discovery_mode_switch")
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // İndirme Sunucusu seçimi
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Dns,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_download_server),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.settings_download_server_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    val serverOptions = listOf(
                        DownloadServerMode.AUTO to stringResource(R.string.download_server_auto),
                        DownloadServerMode.DIRECT_YOUTUBE to stringResource(R.string.download_server_direct),
                        DownloadServerMode.PROXY_FALLBACK to stringResource(R.string.download_server_proxy)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        serverOptions.forEach { (mode, label) ->
                            val selected = settings.downloadServerMode == mode
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { onSelectDownloadServerMode(mode) }
                                    .testTag("settings_server_mode_${mode.name}")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = { onSelectDownloadServerMode(mode) }
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                SettingsRowItem(
                    icon = Icons.Rounded.Folder,
                    title = stringResource(R.string.settings_download_location),
                    subtitle = stringResource(R.string.settings_download_location_value),
                    onClick = null,
                    testTag = "settings_download_location_row"
                )
            }

            // GÖRÜNÜM VE 6 TEMA SEÇİCİSİ
            SettingsSectionTitle(stringResource(R.string.settings_section_appearance))
            SettingsGroupCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { onToggleDarkMode(!settings.darkMode) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("settings_dark_mode_row")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DarkMode,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_dark_mode),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = stringResource(R.string.settings_dark_mode_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.darkMode,
                        onCheckedChange = onToggleDarkMode,
                        modifier = Modifier.testTag("settings_dark_mode_switch")
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.settings_themes_title),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Spacer(Modifier.height(12.dp))

                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val columns = if (maxWidth >= 520.dp) 3 else 2
                        val rows = AuraAllPalettes.chunked(columns)
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            rows.forEach { rowPalettes ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    rowPalettes.forEach { palette ->
                                        ThemePreviewCard(
                                            palette = palette,
                                            label = themeLabelFor(palette.type),
                                            selected = settings.selectedTheme == palette.type,
                                            onClick = { onSelectTheme(palette.type) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (rowPalettes.size > 1) {
                                        repeat(columns - rowPalettes.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ARAMA VE VERİ BÖLÜMÜ
            SettingsSectionTitle(stringResource(R.string.settings_section_history))
            SettingsGroupCard {
                SettingsRowItem(
                    icon = Icons.Rounded.DeleteSweep,
                    title = stringResource(R.string.settings_clear_history),
                    subtitle = stringResource(R.string.settings_clear_history_active_desc),
                    onClick = onClearSearchHistory,
                    testTag = "settings_clear_history_row"
                )
            }

            // HATA AYIKLAMA (DEBUG) BÖLÜMÜ
            SettingsSectionTitle(stringResource(R.string.settings_section_debug))
            SettingsGroupCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.BugReport,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_test_tone),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.settings_test_tone_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onPlayTestTone,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_test_tone_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayCircle,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(text = stringResource(R.string.settings_test_tone))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable {
                            val next = if (settings.uriSchemeMode == UriSchemeMode.CONTENT) {
                                UriSchemeMode.FILE
                            } else {
                                UriSchemeMode.CONTENT
                            }
                            onSelectUriScheme(next)
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("settings_uri_scheme_row")
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_uri_scheme),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = if (settings.uriSchemeMode == UriSchemeMode.CONTENT) {
                                stringResource(R.string.settings_uri_scheme_content)
                            } else {
                                stringResource(R.string.settings_uri_scheme_file)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Switch(
                        checked = settings.uriSchemeMode == UriSchemeMode.FILE,
                        onCheckedChange = { useFile ->
                            onSelectUriScheme(
                                if (useFile) UriSchemeMode.FILE else UriSchemeMode.CONTENT
                            )
                        },
                        modifier = Modifier.testTag("settings_uri_scheme_switch")
                    )
                }
            }

            // HATA AYIKLAMA BİLGİSİ (DEBUG INFO) BÖLÜMÜ
            SettingsSectionTitle(stringResource(R.string.settings_section_debug_info))
            SettingsGroupCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .testTag("settings_debug_info_card"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_debug_last_error_label),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (lastStreamExtractionError != null) {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = lastStreamExtractionError
                                ?: stringResource(R.string.settings_debug_no_error),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (lastStreamExtractionError != null) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier
                                .padding(10.dp)
                                .testTag("settings_debug_last_error_text")
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_debug_ip_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("settings_debug_ip_note_text")
                    )
                }
            }

            // HAKKINDA BÖLÜMÜ
            SettingsSectionTitle(stringResource(R.string.settings_section_about))
            SettingsGroupCard {
                SettingsRowItem(
                    icon = Icons.Rounded.Info,
                    title = "${stringResource(R.string.app_name)} · ${stringResource(R.string.settings_version)}",
                    subtitle = stringResource(R.string.settings_about_desc),
                    onClick = null,
                    testTag = "settings_about_row"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                // Uygulamayı Puanla (gelecekteki mağaza sürümü için devre dışı/pasif satır)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(enabled = false) {}
                        .alpha(0.55f)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("settings_rate_app_row")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.StarOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.settings_rate_app),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Geliştirici telif hakkı imzası
            Text(
                text = stringResource(R.string.settings_copyright),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .testTag("settings_copyright_text")
            )

            Spacer(Modifier.height(24.dp + navBarBottom))
            }
        }
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.settings_language),
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    languageLabels.forEach { (code, label) ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (settings.languageCode == code) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showLanguageDialog = false
                                    onSelectLanguage(code)
                                }
                                .testTag("language_option_$code")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                RadioButton(
                                    selected = settings.languageCode == code,
                                    onClick = {
                                        showLanguageDialog = false
                                        onSelectLanguage(code)
                                    }
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

/**
 * Her tema türü için yerelleştirilmiş tema adını döndürür.
 */
@Composable
private fun themeLabelFor(type: AuraThemeType): String = when (type) {
    AuraThemeType.AURORA -> stringResource(R.string.theme_aurora)
    AuraThemeType.DARK -> stringResource(R.string.theme_dark)
    AuraThemeType.LIGHT -> stringResource(R.string.theme_light)
    AuraThemeType.EMERALD -> stringResource(R.string.theme_emerald)
    AuraThemeType.TURQUOISE -> stringResource(R.string.theme_turquoise)
    AuraThemeType.NIGHT_ELEGANCE -> stringResource(R.string.theme_night_elegance)
    AuraThemeType.LUXURY_GOLD -> stringResource(R.string.theme_luxury_gold)
}

/**
 * 7 tema seçicisi içinde tek bir görsel tema önizleme kartı çizer.
 */
@Composable
private fun ThemePreviewCard(
    palette: AuraPaletteSpec,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = palette.background,
        border = BorderStroke(
            width = if (selected) 2.5.dp else 1.dp,
            color = if (selected) palette.accentPrimary else palette.outline
        ),
        shadowElevation = if (selected) 6.dp else 1.dp,
        modifier = modifier
            .height(92.dp)
            .testTag("theme_card_${palette.type.name}")
    ) {
        Column(
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(palette.accentPrimary, palette.accentSecondary)
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(palette.surface)
                    )
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = palette.accentPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = palette.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
        }
    }
}

/**
 * Ayarlar bölüm başlığını çizer.
 */
@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

/**
 * Ayarlar grubunu saran konteyner kartı.
 */
@Composable
private fun SettingsGroupCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

/**
 * Standart ayar satırını ikon, başlık ve alt başlıkla çizer.
 */
@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)?,
    testTag: String
) {
    val rowModifier = if (onClick != null) {
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
    } else {
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = rowModifier
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
