package com.easeaudio.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Coffee
import com.easeaudio.ui.components.DonationDialog
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easeaudio.R
import com.easeaudio.ui.theme.*

@Composable
fun SettingsScreen(
    sleepTimerRemaining: Int?,
    sleepFadeOutSeconds: Int = 15,
    activeEqPreset: String = "Balanced",
    favoritesCount: Int = 0,
    listenLaterCount: Int = 0,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenRadioAlarm: () -> Unit,
    selectedCountry: String = "Global",
    onOpenCountryPicker: () -> Unit = {},
    isBatterySaverEnabled: Boolean = false,
    onToggleBatterySaver: () -> Unit = {},
    isAutoPlayOnStartupEnabled: Boolean = true,
    onToggleAutoPlayOnStartup: () -> Unit = {},
    isAutoScreensaverEnabled: Boolean = false,
    onToggleAutoScreensaver: () -> Unit = {},
    isVolumeSafetyEnabled: Boolean = false,
    onToggleVolumeSafety: () -> Unit = {},
    isNightAudioModeEnabled: Boolean = false,
    onToggleNightAudioMode: () -> Unit = {},
    todayListeningMinutes: Int = 0,
    currentStreakDays: Int = 1,
    last7DaysListening: List<com.easeaudio.data.DailyListeningEntry> = emptyList(),
    onOpenListeningInsights: () -> Unit = {},
    onOpenAppearance: () -> Unit,
    onOpenOnboarding: () -> Unit = {},
    onOpenBlockedDialog: () -> Unit,
    onOpenAttribution: () -> Unit,
    onOpenBackup: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    bottomPadding: androidx.compose.ui.unit.Dp = 108.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showRecordingsDialog by remember { mutableStateOf(false) }
    var showDonationDialog by remember { mutableStateOf(false) }

    if (showDonationDialog) {
        DonationDialog(onDismiss = { showDonationDialog = false })
    }

    if (showRecordingsDialog) {
        com.easeaudio.ui.components.RecordingsDialog(
            onDismiss = { showRecordingsDialog = false },
            onPlayRecording = { item ->
                val stationForRec = com.easeaudio.data.RadioStation(
                    id = item.id,
                    name = item.stationName,
                    genre = "Local Recording",
                    streamUrl = item.file.toURI().toString(),
                    country = "Local",
                    imageUrl = ""
                )
                com.easeaudio.service.RadioPlayerManager.getInstance(context).playStation(stationForRec)
            }
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = 700.dp),
                contentPadding = PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = bottomPadding),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {

                // Daily Listening Habits & 7-Day Insights Banner (100% on-device)
                item {
                    val weeklySummary = remember(last7DaysListening) {
                        com.easeaudio.data.ListeningInsightsLogic.summarize7Days(last7DaysListening)
                    }
                    Card(
                        onClick = onOpenListeningInsights,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("card_listening_insights"),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f, fill = false),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.LocalFireDepartment,
                                        contentDescription = null,
                                        tint = Color(0xFFFF7043),
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.listening_stats_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color(0xFFFF7043).copy(alpha = 0.15f)
                                ) {
                                    Text(
                                        text = "$currentStreakDays ${stringResource(R.string.listening_stats_streak)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFFF7043),
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = stringResource(R.string.listening_stats_today),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val hours = todayListeningMinutes / 60
                                    val mins = todayListeningMinutes % 60
                                    val formattedTime = if (hours > 0) {
                                        stringResource(R.string.listening_stats_hours_mins, hours, mins)
                                    } else {
                                        stringResource(R.string.listening_stats_minutes, mins)
                                    }
                                    Text(
                                        text = formattedTime,
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                // Mini 7-day sparkline bars
                                if (last7DaysListening.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1.25f)
                                            .height(42.dp),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.Bottom
                                    ) {
                                        last7DaysListening.forEach { day ->
                                            val frac = com.easeaudio.data.ListeningInsightsLogic.computeBarFraction(
                                                day.minutes,
                                                weeklySummary.maxMinutes
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight(),
                                                contentAlignment = Alignment.BottomCenter
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .fillMaxHeight(if (day.minutes > 0) frac else 0.12f)
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(
                                                            when {
                                                                day.isToday && day.minutes > 0 -> MaterialTheme.colorScheme.primary
                                                                day.minutes > 0 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
                                                            }
                                                        )
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.listening_stats_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.view_insights_action),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Icon(
                                        imageVector = Icons.Filled.BarChart,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Header
                item {
                    Text(
                        text = stringResource(R.string.nav_settings),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.5).sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }

                // Audio Comfort & Protection Section
                item {
                    SettingsSectionHeader(title = stringResource(R.string.settings_section_audio_comfort))
                }

                item {
                    SettingsCard {
                        SettingsSwitchItem(
                            icon = Icons.Filled.HealthAndSafety,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.settings_volume_safety_title),
                            subtitle = stringResource(R.string.settings_volume_safety_desc),
                            checked = isVolumeSafetyEnabled,
                            onCheckedChange = { onToggleVolumeSafety() },
                            testTag = "setting_volume_safety"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)
                        SettingsSwitchItem(
                            icon = Icons.Filled.NightsStay,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.settings_night_mode_title),
                            subtitle = stringResource(R.string.settings_night_mode_desc),
                            checked = isNightAudioModeEnabled,
                            onCheckedChange = { onToggleNightAudioMode() },
                            testTag = "setting_night_mode"
                        )
                    }
                }

                // Audio & Playback Section
                item {
                    SettingsSectionHeader(title = stringResource(R.string.settings_section_audio_playback))
                }

                item {
                    val eqLabel = when (activeEqPreset) {
                        "Custom" -> stringResource(R.string.eq_custom)
                        "Balanced" -> stringResource(R.string.balanced)
                        "Rock" -> stringResource(R.string.rock)
                        "Jazz" -> stringResource(R.string.jazz)
                        "Acoustic" -> stringResource(R.string.acoustic)
                        "Bass Boost" -> stringResource(R.string.bass_boost)
                        "Chill Lounge" -> stringResource(R.string.chill_lounge)
                        "Vocal Focus", "Speech" -> stringResource(R.string.vocal_focus)
                        else -> activeEqPreset
                    }
                    val fadeLabel = if (sleepFadeOutSeconds <= 0) {
                        stringResource(R.string.sleep_fade_off)
                    } else {
                        stringResource(R.string.sleep_fade_seconds_abbr, sleepFadeOutSeconds)
                    }
                    val sleepSubtitle = if (sleepTimerRemaining != null) {
                        "${stringResource(R.string.sleeping_in, sleepTimerRemaining)} • ${stringResource(R.string.sleep_fade_out_title)}: $fadeLabel"
                    } else {
                        "${stringResource(R.string.sleep_fade_out_title)}: $fadeLabel • ${stringResource(R.string.settings_sleep_timer_desc)}"
                    }
                    SettingsCard {
                        SettingsItem(
                            icon = Icons.Filled.Equalizer,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.equalizer),
                            subtitle = "$eqLabel • ${stringResource(R.string.settings_equalizer_desc)}",
                            onClick = onOpenEqualizer,
                            testTag = "setting_equalizer"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)
                        SettingsItem(
                            icon = Icons.Filled.Bedtime,
                            iconTint = if (sleepTimerRemaining != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            title = stringResource(R.string.sleep_timer),
                            subtitle = sleepSubtitle,
                            onClick = onOpenSleepTimer,
                            testTag = "setting_sleep_timer"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)
                        SettingsItem(
                            icon = Icons.Filled.Alarm,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.radio_alarm),
                            subtitle = stringResource(R.string.settings_radio_alarm_desc),
                            onClick = onOpenRadioAlarm,
                            testTag = "setting_radio_alarm"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)
                        SettingsSwitchItem(
                            icon = Icons.Filled.BatterySaver,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.battery_saver_mode),
                            subtitle = stringResource(R.string.battery_saver_mode_desc),
                            checked = isBatterySaverEnabled,
                            onCheckedChange = { onToggleBatterySaver() },
                            testTag = "setting_battery_saver"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)
                        SettingsSwitchItem(
                            icon = Icons.Filled.PlayCircle,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.settings_auto_play),
                            subtitle = stringResource(R.string.settings_auto_play_desc),
                            checked = isAutoPlayOnStartupEnabled,
                            onCheckedChange = { onToggleAutoPlayOnStartup() },
                            testTag = "setting_auto_play"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)
                        SettingsSwitchItem(
                            icon = Icons.Filled.Bedtime,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.settings_auto_screensaver),
                            subtitle = stringResource(R.string.settings_auto_screensaver_desc),
                            checked = isAutoScreensaverEnabled,
                            onCheckedChange = { onToggleAutoScreensaver() },
                            testTag = "setting_auto_screensaver"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)
                        SettingsItem(
                            icon = Icons.Filled.Speed,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.settings_diagnostics_title),
                            subtitle = stringResource(R.string.settings_diagnostics_desc),
                            onClick = onOpenDiagnostics,
                            testTag = "setting_diagnostics"
                        )
                    }
                }

                // Appearance & App Tour Section
                item {
                    SettingsSectionHeader(title = stringResource(R.string.settings_section_appearance_tour))
                }

                item {
                    SettingsCard {
                        SettingsItem(
                            icon = Icons.Filled.Palette,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.appearance),
                            subtitle = stringResource(R.string.settings_appearance_desc),
                            onClick = onOpenAppearance,
                            testTag = "setting_appearance"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)
                        SettingsItem(
                            icon = Icons.Filled.Explore,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.onboarding_app_tour),
                            subtitle = stringResource(R.string.settings_onboarding_desc),
                            onClick = onOpenOnboarding,
                            testTag = "setting_onboarding"
                        )
                    }
                }

                // Safety & Filters Section
                item {
                    SettingsSectionHeader(title = stringResource(R.string.settings_section_content_privacy))
                }

                item {
                    SettingsCard {
                        SettingsItem(
                            icon = Icons.Filled.Shield,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.content_filters_blocklist),
                            subtitle = stringResource(R.string.settings_content_filters_desc),
                            onClick = onOpenBlockedDialog,
                            testTag = "setting_blocked_stations"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)
                        SettingsItem(
                            icon = Icons.Filled.Info,
                            iconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            title = stringResource(R.string.info),
                            subtitle = stringResource(R.string.settings_attribution_desc),
                            onClick = onOpenAttribution,
                            testTag = "setting_attribution"
                        )
                    }
                }

                // Data & Backup Section
                item {
                    SettingsSectionHeader(title = stringResource(R.string.settings_section_data_backup))
                }

                item {
                    SettingsCard {
                        SettingsItem(
                            icon = Icons.Filled.Backup,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.settings_backup_title),
                            subtitle = stringResource(R.string.backup_stats_format, favoritesCount, listenLaterCount),
                            onClick = onOpenBackup,
                            testTag = "setting_backup_restore"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)
                        SettingsItem(
                            icon = Icons.Filled.FiberManualRecord,
                            iconTint = MaterialTheme.colorScheme.error,
                            title = stringResource(R.string.settings_recordings_title),
                            subtitle = stringResource(R.string.settings_recordings_desc),
                            onClick = { showRecordingsDialog = true },
                            testTag = "setting_recordings"
                        )
                    }
                }

                // Community & Support Section
                item {
                    SettingsSectionHeader(title = stringResource(R.string.support_development_header))
                }

                item {
                    SettingsCard {
                        val activity = context as? android.app.Activity
                        SettingsItem(
                            icon = Icons.Outlined.Coffee,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.support_development_btn),
                            subtitle = stringResource(R.string.settings_support_dev_desc),
                            onClick = { showDonationDialog = true },
                            testTag = "setting_support_dev"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)
                        SettingsItem(
                            icon = Icons.Filled.Star,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.settings_rate_title),
                            subtitle = stringResource(R.string.settings_rate_desc),
                            onClick = {
                                com.easeaudio.engagement.SmartEngagementManager.getInstance(context).onRatingCompleted(5, activity)
                            },
                            testTag = "setting_rate_app"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)
                        SettingsItem(
                            icon = Icons.Filled.Share,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.settings_share_app_title),
                            subtitle = stringResource(R.string.settings_share_app_desc),
                            onClick = {
                                com.easeaudio.engagement.SmartEngagementManager.getInstance(context).onShareCompleted()
                            },
                            testTag = "setting_share_app"
                        )
                    }
                }

                // Web & Cross-Platform Section
                item {
                    SettingsSectionHeader(title = stringResource(R.string.settings_section_web_pwa))
                }

                item {
                    SettingsCard {
                        SettingsItem(
                            icon = Icons.Filled.Language,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = stringResource(R.string.settings_pwa_title),
                            subtitle = stringResource(R.string.settings_pwa_desc),
                            onClick = {
                                try {
                                    val pwaIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://neotune.ai.studio"))
                                    context.startActivity(pwaIntent)
                                } catch (e: Exception) {
                                    Log.e("SettingsScreen", "Failed to open PWA link: ${e.message}")
                                }
                            },
                            testTag = "setting_open_pwa"
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp
        ),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}

@Composable
fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            content()
        }
    }
}

@Composable
fun SettingsItem(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String = ""
) {
    var isFocused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isFocused) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun SettingsSwitchItem(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String = ""
) {
    var isFocused by remember { mutableStateOf(false) }
    // Active icon tint: full primary when enabled, muted when disabled
    val activeIconTint = if (checked) iconTint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    val activeIconBg = if (checked) iconTint.copy(alpha = 0.15f) else Color.Transparent
    Surface(
        onClick = { onCheckedChange(!checked) },
        shape = RoundedCornerShape(12.dp),
        color = if (isFocused) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Icon with subtle background circle when active
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(activeIconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = activeIconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
    }
}
