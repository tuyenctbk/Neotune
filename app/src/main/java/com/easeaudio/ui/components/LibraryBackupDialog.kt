package com.easeaudio.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.easeaudio.R
import com.easeaudio.data.RadioStation
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ParsedBackupData(
    val stations: List<RadioStation>,
    val listenLater: List<RadioStation>,
    val eqPreset: String? = null,
    val eqBandGains: List<Float>? = null,
    val sleepFadeOutSeconds: Int? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryBackupDialog(
    favorites: List<RadioStation>,
    listenLater: List<com.easeaudio.data.ListenLaterItem> = emptyList(),
    activeEqPreset: String = "Balanced",
    eqBandGains: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
    sleepFadeOutSeconds: Int = 15,
    onImportStations: (List<RadioStation>) -> Unit = {},
    onRestoreBackup: (
        stations: List<RadioStation>,
        listenLater: List<RadioStation>,
        eqPreset: String?,
        eqBands: List<Float>?,
        sleepFadeSeconds: Int?
    ) -> Unit = { stations, _, _, _, _ -> onImportStations(stations) },
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0: Export, 1: Import
    var importJsonText by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    var importedCount by remember { mutableStateOf<Int?>(null) }

    // Generate formatted v2.0 JSON string for export (favorites + listenLater + audio preferences)
    val exportJson = remember(favorites, listenLater, activeEqPreset, eqBandGains, sleepFadeOutSeconds) {
        try {
            val jsonArray = JSONArray()
            favorites.forEach { station ->
                val obj = JSONObject().apply {
                    put("id", station.id)
                    put("name", station.name)
                    put("genre", station.genre)
                    put("country", station.country)
                    put("streamUrl", station.streamUrl)
                    put("imageUrl", station.imageUrl)
                    put("bitrate", station.bitrate)
                    put("codec", station.codec)
                    put("isCustom", station.isCustom)
                    put("isPodcast", station.isPodcast)
                    put("isFavorite", true)
                }
                jsonArray.put(obj)
            }
            val laterArray = JSONArray()
            listenLater.forEach { item ->
                val obj = JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("genre", item.genre)
                    put("country", item.country)
                    put("streamUrl", item.streamUrl)
                    put("imageUrl", item.imageUrl)
                    put("bitrate", item.bitrate)
                    put("codec", item.codec)
                    put("isCustom", item.isCustom)
                    put("isPodcast", item.isPodcast)
                }
                laterArray.put(obj)
            }
            val bandsArray = JSONArray()
            eqBandGains.forEach { bandsArray.put(it.toDouble()) }
            val prefsObj = JSONObject().apply {
                put("eqPreset", activeEqPreset)
                put("eqBandGains", bandsArray)
                put("sleepFadeOutSeconds", sleepFadeOutSeconds)
            }
            val root = JSONObject().apply {
                put("app", "NeoTune")
                put("version", "2.0")
                put("exportedAt", System.currentTimeMillis())
                put("stations", jsonArray)
                put("listenLater", laterArray)
                put("preferences", prefsObj)
            }
            root.toString(2)
        } catch (e: Exception) {
            "[]"
        }
    }

    // Zero-permission Android SAF Save File (.json)
    val saveFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(exportJson.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, context.getString(R.string.backup_saved_file_success), Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(context, context.getString(R.string.backup_import_invalid_json), Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Zero-permission Android SAF Open File (.json)
    val openFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                if (content.isNotBlank()) {
                    importJsonText = content
                    importError = null
                    importedCount = null
                    Toast.makeText(context, context.getString(R.string.backup_loaded_file_success), Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                importError = context.getString(R.string.backup_import_invalid_json)
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(22.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Backup,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.backup_restore_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.backup_stats_format, favorites.size, listenLater.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("backup_close_btn")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.close),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Segmented Tabs: Export vs Import
                SecondaryTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.primary,
                    indicator = {},
                    divider = {},
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)),
                        text = {
                            Text(
                                text = stringResource(R.string.backup_tab_export),
                                fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.Normal,
                                color = if (selectedTab == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)),
                        text = {
                            Text(
                                text = stringResource(R.string.backup_tab_import),
                                fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.Normal,
                                color = if (selectedTab == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (selectedTab == 0) {
                    // EXPORT VIEW
                    Text(
                        text = stringResource(R.string.backup_export_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 170.dp)
                    ) {
                        Text(
                            text = exportJson,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp),
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val timestamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                saveFileLauncher.launch("neotune_backup_$timestamp.json")
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("backup_save_file_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SaveAlt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.backup_save_file), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        Button(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.backup_restore_title), exportJson))
                                Toast.makeText(context, context.getString(R.string.backup_copied_success), Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("backup_copy_json_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.backup_copy_json), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    // IMPORT VIEW
                    Text(
                        text = stringResource(R.string.backup_import_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = importJsonText,
                        onValueChange = {
                            importJsonText = it
                            importError = null
                            importedCount = null
                        },
                        placeholder = {
                            Text(
                                text = "{\n  \"stations\": [\n    {\n      \"name\": \"Station Name\",\n      \"streamUrl\": \"...\"\n    }\n  ]\n}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(136.dp)
                            .testTag("backup_import_input"),
                        shape = RoundedCornerShape(12.dp),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    )

                    importError?.let { err ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    importedCount?.let { count ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.backup_import_success_format, count),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                openFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("backup_open_file_btn")
                        ) {
                            Icon(imageVector = Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.backup_open_file), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = clipboard.primaryClip
                                if (clip != null && clip.itemCount > 0) {
                                    importJsonText = clip.getItemAt(0).text?.toString() ?: ""
                                    importError = null
                                    importedCount = null
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("backup_paste_btn")
                        ) {
                            Icon(imageVector = Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.paste), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Button(
                        onClick = {
                            try {
                                val parsed = parseBackupPayload(importJsonText.trim())
                                val totalItems = parsed.stations.size + parsed.listenLater.size
                                val hasPrefs = parsed.eqPreset != null || parsed.sleepFadeOutSeconds != null
                                if (totalItems > 0 || hasPrefs) {
                                    onRestoreBackup(
                                        parsed.stations,
                                        parsed.listenLater,
                                        parsed.eqPreset,
                                        parsed.eqBandGains,
                                        parsed.sleepFadeOutSeconds
                                    )
                                    importedCount = totalItems
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.backup_import_success_format, totalItems),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    importError = context.getString(R.string.backup_import_no_stations)
                                }
                            } catch (e: Exception) {
                                importError = context.getString(R.string.backup_import_invalid_json)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        enabled = importJsonText.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("backup_restore_btn")
                    ) {
                        Text(stringResource(R.string.backup_restore_btn))
                    }
                }
            }
        }
    }
}

private fun parseBackupPayload(trimmed: String): ParsedBackupData {
    val stationsList = mutableListOf<RadioStation>()
    val laterList = mutableListOf<RadioStation>()
    var eqPreset: String? = null
    var eqBands: List<Float>? = null
    var sleepFadeSeconds: Int? = null

    if (trimmed.startsWith("[")) {
        val array = JSONArray(trimmed)
        for (i in 0 until array.length()) {
            parseStationJson(array.getJSONObject(i), defaultFavorite = true)?.let {
                stationsList.add(it)
            }
        }
    } else {
        val root = JSONObject(trimmed)
        val stationsArray = root.optJSONArray("stations") ?: JSONArray()
        for (i in 0 until stationsArray.length()) {
            parseStationJson(stationsArray.getJSONObject(i), defaultFavorite = true)?.let {
                stationsList.add(it)
            }
        }
        val laterArray = root.optJSONArray("listenLater") ?: JSONArray()
        for (i in 0 until laterArray.length()) {
            parseStationJson(laterArray.getJSONObject(i), defaultFavorite = false)?.let {
                laterList.add(it)
            }
        }
        root.optJSONObject("preferences")?.let { prefsObj ->
            val preset = prefsObj.optString("eqPreset", "")
            if (preset.isNotBlank()) eqPreset = preset
            val bandsArr = prefsObj.optJSONArray("eqBandGains")
            if (bandsArr != null && bandsArr.length() == 5) {
                eqBands = List(5) { idx -> bandsArr.optDouble(idx, 0.0).toFloat().coerceIn(-12f, 12f) }
            }
            if (prefsObj.has("sleepFadeOutSeconds")) {
                sleepFadeSeconds = prefsObj.optInt("sleepFadeOutSeconds", 15).coerceIn(0, 60)
            }
        }
    }

    return ParsedBackupData(
        stations = stationsList,
        listenLater = laterList,
        eqPreset = eqPreset,
        eqBandGains = eqBands,
        sleepFadeOutSeconds = sleepFadeSeconds
    )
}

private fun parseStationJson(obj: JSONObject, defaultFavorite: Boolean): RadioStation? {
    val streamUrl = obj.optString("streamUrl", "").trim()
    if (streamUrl.isBlank()) return null
    val id = obj.optString("id", "").ifBlank { java.util.UUID.randomUUID().toString() }
    val name = obj.optString("name", "Restored Station").ifBlank { "Restored Station" }
    val isPodcastJson = obj.optBoolean("isPodcast", false)
    val rawBitrate = obj.optString("bitrate", "128 kbps")
    val resolvedBitrate = if (
        isPodcastJson &&
        !rawBitrate.equals("Podcast", ignoreCase = true) &&
        !id.startsWith("itunes_", ignoreCase = true) &&
        !id.startsWith("pi_", ignoreCase = true)
    ) {
        "Podcast"
    } else {
        rawBitrate
    }
    return RadioStation(
        id = id,
        name = name,
        genre = obj.optString("genre", "Custom").ifBlank { "Custom" },
        country = obj.optString("country", "Global").ifBlank { "Global" },
        streamUrl = streamUrl,
        imageUrl = obj.optString("imageUrl", ""),
        bitrate = resolvedBitrate,
        codec = obj.optString("codec", "AAC/MP3"),
        isFavorite = if (obj.has("isFavorite")) obj.optBoolean("isFavorite", defaultFavorite) else defaultFavorite,
        isCustom = obj.optBoolean("isCustom", false)
    )
}
