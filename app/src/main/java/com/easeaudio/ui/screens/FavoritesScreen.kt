package com.easeaudio.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.easeaudio.R
import com.easeaudio.data.ListenLaterItem
import com.easeaudio.data.PodcastDownloadLogic
import com.easeaudio.data.PodcastDownloadManager
import com.easeaudio.data.PodcastEpisode
import com.easeaudio.data.RadioStation
import com.easeaudio.ui.components.StationCard
import com.easeaudio.ui.components.StationMonogramAvatar
import com.easeaudio.ui.theme.*

enum class LibraryTab {
    FAVORITES,
    LISTEN_LATER,
    HISTORY,
    DOWNLOADS
}

enum class LibraryFilter {
    ALL, RADIO, PODCASTS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    favoriteStations: List<RadioStation>,
    listenLaterItems: List<ListenLaterItem> = emptyList(),
    recentHistory: List<RadioStation> = emptyList(),
    upNextCount: Int = 0,
    currentStation: RadioStation?,
    isPlaying: Boolean,
    isLoading: Boolean = false,
    demotedStationIds: Set<String> = emptySet(),
    failedStationIds: Set<String> = emptySet(),
    onStationSelect: (RadioStation) -> Unit,
    onToggleFavorite: (RadioStation) -> Unit,
    onToggleListenLater: (RadioStation) -> Unit = {},
    onClearListenLater: () -> Unit = {},
    onOpenQueue: () -> Unit = {},
    onPlayDownloadedEpisode: (RadioStation, PodcastEpisode) -> Unit = { _, _ -> },
    onBlockStation: (RadioStation) -> Unit = {},
    onDemoteStation: (RadioStation) -> Unit = {},
    onUndemoteStation: (RadioStation) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val downloadManager = remember(context) { PodcastDownloadManager.getInstance(context) }
    val downloadedMap by downloadManager.downloads.collectAsState()
    val downloadedList = remember(downloadedMap) {
        downloadedMap.values.sortedByDescending { it.downloadedAt }
    }

    var selectedTab by remember { mutableStateOf(LibraryTab.FAVORITES) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(LibraryFilter.ALL) }
    val keyboardController = LocalSoftwareKeyboardController.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val favColumns = if (maxWidth >= 840.dp) 2 else 1

    val listenLaterAsStations = remember(listenLaterItems) {
        listenLaterItems.map { item ->
            RadioStation(
                id = item.id,
                name = item.name,
                genre = item.genre,
                country = item.country,
                streamUrl = item.streamUrl,
                imageUrl = item.imageUrl,
                bitrate = if (item.isPodcast && !item.bitrate.equals("Podcast", ignoreCase = true) && !item.id.startsWith("itunes_", ignoreCase = true)) "Podcast" else item.bitrate,
                codec = item.codec,
                isCustom = item.isCustom,
                isFavorite = favoriteStations.any { it.id == item.id }
            )
        }
    }

    val historySyncedStations = remember(recentHistory, favoriteStations) {
        val favIds = favoriteStations.map { it.id }.toSet()
        recentHistory.map { st -> st.copy(isFavorite = favIds.contains(st.id)) }
    }

    val activeStationList = when (selectedTab) {
        LibraryTab.FAVORITES -> favoriteStations
        LibraryTab.LISTEN_LATER -> listenLaterAsStations
        LibraryTab.HISTORY -> historySyncedStations
        LibraryTab.DOWNLOADS -> emptyList()
    }

    val filteredList = remember(activeStationList, searchQuery, selectedFilter) {
        activeStationList.filter { station ->
            val matchesSearch = if (searchQuery.isBlank()) {
                true
            } else {
                station.name.contains(searchQuery, ignoreCase = true) ||
                station.genre.contains(searchQuery, ignoreCase = true)
            }
            val matchesFilter = when (selectedFilter) {
                LibraryFilter.ALL -> true
                LibraryFilter.RADIO -> !station.isPodcast
                LibraryFilter.PODCASTS -> station.isPodcast
            }
            matchesSearch && matchesFilter
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth()
            ) {
                // Header Segmented Tabs (Favorites vs Listen Later)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(4.dp)
                        ) {
                            // Favorites Tab
                            val isFavSelected = selectedTab == LibraryTab.FAVORITES
                            var isFavFocused by remember { mutableStateOf(false) }
                            val favScale by animateFloatAsState(
                                targetValue = if (isFavFocused) 1.05f else 1.0f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                label = "favTabScale"
                            )
                            Button(
                                onClick = { selectedTab = LibraryTab.FAVORITES },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isFavSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    contentColor = if (isFavSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                ),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .onFocusChanged { isFavFocused = it.isFocused }
                                    .scale(favScale)
                                    .border(
                                        width = if (isFavFocused) 2.dp else 0.dp,
                                        color = if (isFavFocused) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .testTag("tab_library_favorites")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Favorite,
                                    contentDescription = null,
                                    tint = if (isFavSelected) MaterialTheme.colorScheme.onPrimary else FavoriteHeartColor,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${stringResource(R.string.favorites)} (${favoriteStations.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Spacer(modifier = Modifier.width(4.dp))

                            // Listen Later Tab
                            val isLaterSelected = selectedTab == LibraryTab.LISTEN_LATER
                            var isLaterFocused by remember { mutableStateOf(false) }
                            val laterScale by animateFloatAsState(
                                targetValue = if (isLaterFocused) 1.05f else 1.0f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                label = "laterTabScale"
                            )
                            Button(
                                onClick = { selectedTab = LibraryTab.LISTEN_LATER },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isLaterSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    contentColor = if (isLaterSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                ),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .onFocusChanged { isLaterFocused = it.isFocused }
                                    .scale(laterScale)
                                    .border(
                                        width = if (isLaterFocused) 2.dp else 0.dp,
                                        color = if (isLaterFocused) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .testTag("tab_library_listen_later")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Bookmark,
                                    contentDescription = null,
                                    tint = if (isLaterSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${stringResource(R.string.tab_listen_later)} (${listenLaterItems.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Spacer(modifier = Modifier.width(4.dp))

                            // History Tab
                            val isHistorySelected = selectedTab == LibraryTab.HISTORY
                            var isHistoryFocused by remember { mutableStateOf(false) }
                            val historyScale by animateFloatAsState(
                                targetValue = if (isHistoryFocused) 1.05f else 1.0f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                label = "historyTabScale"
                            )
                            Button(
                                onClick = { selectedTab = LibraryTab.HISTORY },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isHistorySelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    contentColor = if (isHistorySelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                ),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .onFocusChanged { isHistoryFocused = it.isFocused }
                                    .scale(historyScale)
                                    .border(
                                        width = if (isHistoryFocused) 2.dp else 0.dp,
                                        color = if (isHistoryFocused) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .testTag("tab_library_history")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.History,
                                    contentDescription = null,
                                    tint = if (isHistorySelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${stringResource(R.string.history_tab_title)} (${historySyncedStations.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Spacer(modifier = Modifier.width(4.dp))

                            // Offline Downloads Tab
                            val isDownloadsSelected = selectedTab == LibraryTab.DOWNLOADS
                            var isDownloadsFocused by remember { mutableStateOf(false) }
                            val downloadsScale by animateFloatAsState(
                                targetValue = if (isDownloadsFocused) 1.05f else 1.0f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                label = "downloadsTabScale"
                            )
                            Button(
                                onClick = { selectedTab = LibraryTab.DOWNLOADS },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isDownloadsSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    contentColor = if (isDownloadsSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                ),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .onFocusChanged { isDownloadsFocused = it.isFocused }
                                    .scale(downloadsScale)
                                    .border(
                                        width = if (isDownloadsFocused) 2.dp else 0.dp,
                                        color = if (isDownloadsFocused) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .testTag("tab_library_downloads")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DownloadDone,
                                    contentDescription = null,
                                    tint = if (isDownloadsSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${stringResource(R.string.tab_downloads)} (${downloadedList.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    IconButton(
                        onClick = onOpenQueue,
                        modifier = Modifier.testTag("btn_library_open_queue")
                    ) {
                        BadgedBox(
                            badge = {
                                if (upNextCount > 0) {
                                    Badge { Text(upNextCount.toString()) }
                                }
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                    contentDescription = stringResource(R.string.up_next_title),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    if (selectedTab == LibraryTab.LISTEN_LATER && listenLaterItems.isNotEmpty()) {
                        IconButton(
                            onClick = onClearListenLater,
                            modifier = Modifier.testTag("btn_clear_listen_later")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteSweep,
                                    contentDescription = stringResource(R.string.clear_queue),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                // Search Bar and Filter pills
                if (activeStationList.isNotEmpty()) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(stringResource(R.string.search_placeholder), color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)) },
                        leadingIcon = { Icon(imageVector = Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.clear_search),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { keyboardController?.hide() }),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = Color.Transparent,
                            disabledBorderColor = Color.Transparent,
                            errorBorderColor = Color.Transparent,
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 2.dp)
                            .testTag("favorites_search_input")
                    )

                    // Filter Category Pills
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LibraryFilter.entries.forEach { filter ->
                            val isSelected = selectedFilter == filter
                            var isPillFocused by remember { mutableStateOf(false) }
                            val label = when (filter) {
                                LibraryFilter.ALL -> stringResource(R.string.all)
                                LibraryFilter.RADIO -> stringResource(R.string.nav_radio)
                                LibraryFilter.PODCASTS -> stringResource(R.string.nav_podcast)
                            }
                            val bgColors = ButtonDefaults.buttonColors(
                                containerColor = if (isSelected) MaterialTheme.colorScheme.primary else if (isPillFocused) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
                                contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else if (isPillFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                            val pillScale by animateFloatAsState(
                                targetValue = if (isPillFocused) 1.06f else 1.0f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                label = "libPillScale"
                            )
                            Button(
                                onClick = { selectedFilter = filter },
                                colors = bgColors,
                                shape = RoundedCornerShape(100.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .onFocusChanged { isPillFocused = it.isFocused }
                                    .scale(pillScale)
                                    .border(
                                        width = if (isPillFocused) 2.dp else 0.dp,
                                        color = if (isPillFocused) MaterialTheme.colorScheme.primary else Color.Transparent,
                                        shape = RoundedCornerShape(100.dp)
                                    )
                                    .testTag("lib_filter_${filter.name.lowercase()}")
                            ) {
                                Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        (fadeIn(tween(220)) + scaleIn(initialScale = 0.98f, animationSpec = tween(220))) togetherWith
                            fadeOut(tween(150))
                    },
                    label = "LibraryTabContentTransition",
                    modifier = Modifier.weight(1f)
                ) { tab ->
                    val tabEmpty = when (tab) {
                        LibraryTab.FAVORITES -> favoriteStations.isEmpty()
                        LibraryTab.LISTEN_LATER -> listenLaterAsStations.isEmpty()
                        LibraryTab.HISTORY -> historySyncedStations.isEmpty()
                        LibraryTab.DOWNLOADS -> downloadedList.isEmpty()
                    }
                    if (tabEmpty) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = when (tab) {
                                        LibraryTab.FAVORITES -> Icons.Outlined.FavoriteBorder
                                        LibraryTab.LISTEN_LATER -> Icons.Filled.BookmarkBorder
                                        LibraryTab.HISTORY -> Icons.Filled.History
                                        LibraryTab.DOWNLOADS -> Icons.Filled.DownloadDone
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(64.dp)
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = when (tab) {
                                        LibraryTab.FAVORITES -> stringResource(R.string.no_saved_favorites)
                                        LibraryTab.LISTEN_LATER -> stringResource(R.string.listen_later_empty_title)
                                        LibraryTab.HISTORY -> stringResource(R.string.history_empty_title)
                                        LibraryTab.DOWNLOADS -> stringResource(R.string.downloads_empty_title)
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                if (tab != LibraryTab.FAVORITES) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = stringResource(
                                            when (tab) {
                                                LibraryTab.LISTEN_LATER -> R.string.listen_later_empty_desc
                                                LibraryTab.HISTORY -> R.string.history_empty_desc
                                                LibraryTab.DOWNLOADS -> R.string.downloads_empty_desc
                                                else -> R.string.history_empty_desc
                                            }
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 24.dp)
                                    )
                                }
                            }
                        }
                    } else if (tab == LibraryTab.DOWNLOADS) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Text(
                                text = stringResource(
                                    R.string.downloads_storage_summary,
                                    downloadedList.size,
                                    PodcastDownloadLogic.formatFileSize(downloadManager.totalDownloadedBytes())
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp)
                            )
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(favColumns),
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 108.dp)
                            ) {
                                items(downloadedList, key = { it.episode.id }) { item ->
                                    Surface(
                                        onClick = { onPlayDownloadedEpisode(item.show, item.episode) },
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        tonalElevation = 2.dp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("downloaded_episode_${item.episode.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            StationMonogramAvatar(
                                                name = item.show.name,
                                                genre = item.show.genre,
                                                isPodcast = true,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.size(48.dp)
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = item.episode.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = "${item.show.name} • ${PodcastDownloadLogic.formatFileSize(item.fileSizeBytes)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = { onPlayDownloadedEpisode(item.show, item.episode) },
                                                modifier = Modifier.testTag("btn_play_download_${item.episode.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.PlayArrow,
                                                    contentDescription = stringResource(R.string.play),
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            IconButton(
                                                onClick = { downloadManager.deleteDownload(item.episode.id) },
                                                modifier = Modifier.testTag("btn_delete_download_${item.episode.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.DeleteOutline,
                                                    contentDescription = stringResource(R.string.remove_download),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (filteredList.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(64.dp)
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = stringResource(R.string.no_matching_favorites),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(favColumns),
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 108.dp)
                        ) {
                            items(filteredList, key = { it.id }) { station ->
                                val isSelected = currentStation?.id == station.id
                                val isUnreachable = failedStationIds.contains(station.id)
                                val isSavedToLater = listenLaterItems.any { it.id == station.id }
                                StationCard(
                                    station = station,
                                    isSelected = isSelected,
                                    isPlaying = isSelected && isPlaying,
                                    isDemoted = demotedStationIds.contains(station.id),
                                    isLoading = isSelected && isLoading,
                                    isUnreachable = isUnreachable,
                                    isListenLater = isSavedToLater,
                                    onSelect = { onStationSelect(station) },
                                    onToggleFavorite = { onToggleFavorite(station) },
                                    onToggleListenLater = { onToggleListenLater(station) },
                                    onBlockStation = { onBlockStation(station) },
                                    onDemoteStation = { onDemoteStation(station) },
                                    onUndemoteStation = { onUndemoteStation(station) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    }
}
