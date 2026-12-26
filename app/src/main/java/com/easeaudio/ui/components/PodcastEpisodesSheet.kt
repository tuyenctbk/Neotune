package com.easeaudio.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import com.easeaudio.R
import com.easeaudio.data.DownloadedEpisode
import com.easeaudio.data.EpisodeChapter
import com.easeaudio.data.PodcastDownloadLogic
import com.easeaudio.data.PodcastDownloadManager
import com.easeaudio.data.PodcastEpisode
import com.easeaudio.data.PodcastPlaybackProgress
import com.easeaudio.data.PodcastProgressLogic
import com.easeaudio.data.PodcastProgressManager
import com.easeaudio.data.RadioStation

fun resolveChaptersForEpisode(episode: PodcastEpisode): List<EpisodeChapter> {
    if (episode.chapters.isNotEmpty()) return episode.chapters
    val parsed = com.easeaudio.data.PodcastEpisodeService.parseChaptersFromDescription(episode.description)
    if (parsed.isNotEmpty()) return parsed

    val durationMs = if (episode.durationMs > 0L) episode.durationMs else 15 * 60 * 1000L
    val count = 4
    val chapterDurationMs = durationMs / count
    val defaultTitles = listOf(
        "Introduction & Episode Preview",
        "Key Topic & Deep Dive",
        "Host Discussion & Insights",
        "Summary & Takeaways"
    )
    return defaultTitles.mapIndexed { index, title ->
        val startMs = index * chapterDurationMs
        val durMins = chapterDurationMs / 1000L / 60L
        EpisodeChapter(
            title = title,
            startTimeMs = startMs,
            durationText = "${durMins}m"
        )
    }
}

private fun sharePodcastEpisode(context: Context, show: RadioStation, episode: PodcastEpisode) {
    val shareText = "${episode.title} — ${show.name}\n${episode.audioUrl}"
    try {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, episode.title)
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        context.startActivity(
            Intent.createChooser(
                shareIntent,
                context.getString(R.string.share_episode)
            )
        )
    } catch (_: Exception) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(context.getString(R.string.stream_link), shareText)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, context.getString(R.string.share_link_copied), Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastEpisodesSheet(
    show: RadioStation,
    episodes: List<PodcastEpisode>,
    currentEpisode: PodcastEpisode?,
    isPlaying: Boolean,
    isLoading: Boolean,
    currentPlaybackPosition: Long = 0L,
    queuedEpisodeIds: Set<String> = emptySet(),
    onSelectEpisode: (PodcastEpisode) -> Unit,
    onEnqueueEpisode: (PodcastEpisode) -> Unit = {},
    onPlayEpisodeNext: (PodcastEpisode) -> Unit = {},
    onOpenQueue: (() -> Unit)? = null,
    onSeek: (Long) -> Unit = {},
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val downloadManager = remember(context) { PodcastDownloadManager.getInstance(context) }
    val downloadedMap by downloadManager.downloads.collectAsState()
    val activeDownloadProgress by downloadManager.activeProgress.collectAsState()
    val progressMap by PodcastProgressManager.progressMap.collectAsState()
    val finishedIds by PodcastProgressManager.finishedIds.collectAsState()

    LaunchedEffect(Unit) {
        PodcastProgressManager.ensureLoaded(context)
    }

    var selectedDetailEpisode by remember { mutableStateOf<PodcastEpisode?>(null) }
    var hidePlayed by remember { mutableStateOf(false) }
    var onlyDownloaded by remember { mutableStateOf(false) }

    val showDownloadedCount = remember(episodes, downloadedMap) {
        episodes.count { downloadedMap.containsKey(it.id) }
    }
    val showPlayedCount = remember(episodes, finishedIds) {
        episodes.count { finishedIds.contains(it.id) }
    }
    val filteredEpisodes = remember(episodes, hidePlayed, onlyDownloaded, finishedIds, downloadedMap) {
        episodes.filter { ep ->
            val passPlayed = !hidePlayed || !finishedIds.contains(ep.id)
            val passDownload = !onlyDownloaded || downloadedMap.containsKey(ep.id)
            passPlayed && passDownload
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.background,
        scrimColor = Color.Black.copy(alpha = 0.65f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)) },
        modifier = modifier
    ) {
        AnimatedContent(
            targetState = selectedDetailEpisode,
            transitionSpec = {
                if (targetState != null) {
                    slideInHorizontally { width -> width } + fadeIn() togetherWith
                        slideOutHorizontally { width -> -width } + fadeOut()
                } else {
                    slideInHorizontally { width -> -width } + fadeIn() togetherWith
                        slideOutHorizontally { width -> width } + fadeOut()
                }
            },
            label = "EpisodeNavigation"
        ) { targetEpisode ->
            if (targetEpisode == null) {
                // List view
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    // Top Header: Show Cover & Info
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SubcomposeAsyncImage(
                            model = show.imageUrl,
                            contentDescription = show.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(14.dp))
                        ) {
                            val state = painter.state
                            if (state is AsyncImagePainter.State.Success) {
                                SubcomposeAsyncImageContent()
                            } else {
                                StationMonogramAvatar(
                                    name = show.name,
                                    genre = show.genre,
                                    isPodcast = true,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = show.name,
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = show.genre,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.episodes_available, episodes.size),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        if (onOpenQueue != null) {
                            IconButton(
                                onClick = onOpenQueue,
                                modifier = Modifier.testTag("btn_episodes_open_queue")
                            ) {
                                BadgedBox(
                                    badge = {
                                        if (queuedEpisodeIds.isNotEmpty()) {
                                            Badge {
                                                Text(queuedEpisodeIds.size.toString())
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                        contentDescription = stringResource(R.string.up_next_title),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.close),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            )
                        }
                    }

                    // Filter Chips Row: Hide Played & Downloaded
                    if (episodes.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = hidePlayed,
                                onClick = { hidePlayed = !hidePlayed },
                                modifier = Modifier.testTag("chip_hide_played_episodes"),
                                label = {
                                    Text(
                                        if (showPlayedCount > 0) {
                                            "${stringResource(R.string.hide_played_filter)} ($showPlayedCount)"
                                        } else {
                                            stringResource(R.string.hide_played_filter)
                                        }
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (hidePlayed) Icons.Filled.VisibilityOff else Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )

                            FilterChip(
                                selected = onlyDownloaded,
                                onClick = { onlyDownloaded = !onlyDownloaded },
                                modifier = Modifier.testTag("chip_downloaded_only_episodes"),
                                label = {
                                    Text(
                                        if (showDownloadedCount > 0) {
                                            "${stringResource(R.string.tab_downloads)} ($showDownloadedCount)"
                                        } else {
                                            stringResource(R.string.tab_downloads)
                                        }
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.DownloadDone,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 1.dp)
                    Spacer(modifier = Modifier.height(8.dp))

                    // Episodes List
                    if (episodes.isEmpty() && isLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, strokeWidth = 3.dp)
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = stringResource(R.string.loading_podcast_episodes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                        }
                    } else if (filteredEpisodes.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = if (episodes.isNotEmpty() && (hidePlayed || onlyDownloaded)) {
                                        stringResource(R.string.no_filtered_episodes)
                                    } else {
                                        stringResource(R.string.no_episodes_available)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                                if (episodes.isNotEmpty() && (hidePlayed || onlyDownloaded)) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    TextButton(onClick = {
                                        hidePlayed = false
                                        onlyDownloaded = false
                                    }) {
                                        Text(stringResource(R.string.show_all_episodes))
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 460.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            items(filteredEpisodes, key = { it.id }) { episode ->
                                val isSelected = currentEpisode?.id == episode.id || (currentEpisode == null && episode.audioUrl == show.streamUrl)
                                val isEpisodePlaying = isSelected && isPlaying
                                val isFinished = finishedIds.contains(episode.id)
                                val savedProgress = progressMap[episode.id]
                                val downloadedEntry = downloadedMap[episode.id]
                                val downloadProg = activeDownloadProgress[episode.id]
                                val effectiveDurationMs = maxOf(
                                    episode.durationMs,
                                    savedProgress?.durationMs ?: 0L
                                )
                                val effectivePositionMs = when {
                                    isSelected && currentPlaybackPosition > 0L -> currentPlaybackPosition
                                    else -> savedProgress?.positionMs ?: 0L
                                }
                                val progressFraction = if (isFinished) {
                                    1f
                                } else {
                                    PodcastProgressLogic.computeProgressFraction(effectivePositionMs, effectiveDurationMs)
                                }
                                val remainingMs = PodcastProgressLogic.computeRemainingMs(effectivePositionMs, effectiveDurationMs)

                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { selectedDetailEpisode = episode }
                                        .border(
                                            width = if (isSelected) 1.5.dp else 0.dp,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                        .alpha(if (isFinished && !isSelected) 0.72f else 1f)
                                        .testTag("episode_item_${episode.id}"),
                                    color = if (isSelected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            // Play / Pause indicator button (48dp touch target)
                                            Box(
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .size(44.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                                    .clickable { onSelectEpisode(episode) },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isSelected && isLoading) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(20.dp),
                                                        color = MaterialTheme.colorScheme.background,
                                                        strokeWidth = 2.5.dp
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = if (isEpisodePlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                                        contentDescription = stringResource(if (isEpisodePlaying) R.string.pause else R.string.play),
                                                        tint = if (isSelected) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface,
                                                        modifier = Modifier.size(24.dp)
                                                    )
                                                }
                                            }

                                            Spacer(modifier = Modifier.width(12.dp))

                                            // Episode details
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = episode.title,
                                                    style = MaterialTheme.typography.titleMedium.copy(
                                                        fontSize = 15.sp,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                                    ),
                                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (episode.description.isNotBlank()) {
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    Text(
                                                        text = episode.description,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    modifier = Modifier.horizontalScroll(rememberScrollState())
                                                ) {
                                                    if (isFinished) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(6.dp))
                                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Filled.CheckCircle,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.size(12.dp)
                                                            )
                                                            Spacer(modifier = Modifier.width(3.dp))
                                                            Text(
                                                                text = stringResource(R.string.episode_played_badge),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.Bold,
                                                                color = MaterialTheme.colorScheme.primary
                                                            )
                                                        }
                                                    } else if (progressFraction > 0.01f && remainingMs > 0L) {
                                                        Text(
                                                            text = stringResource(
                                                                R.string.time_left_format,
                                                                PodcastProgressLogic.formatCompactDuration(remainingMs)
                                                            ),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                    } else if (effectiveDurationMs > 0L) {
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            Icon(
                                                                imageVector = Icons.Filled.Schedule,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                                                modifier = Modifier.size(12.dp)
                                                            )
                                                            Spacer(modifier = Modifier.width(3.dp))
                                                            Text(
                                                                text = formatDurationMs(effectiveDurationMs),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }

                                                    if (downloadedEntry != null) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(6.dp))
                                                                .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f))
                                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Filled.DownloadDone,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                                modifier = Modifier.size(12.dp)
                                                            )
                                                            Spacer(modifier = Modifier.width(3.dp))
                                                            Text(
                                                                text = PodcastDownloadLogic.formatFileSize(downloadedEntry.fileSizeBytes),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                                            )
                                                        }
                                                    }

                                                    if (episode.pubDate.isNotBlank()) {
                                                        Text(
                                                            text = episode.pubDate,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                                        )
                                                    }
                                                }
                                            }

                                            // Download / Progress / Delete button (48dp touch target)
                                            IconButton(
                                                onClick = {
                                                    when {
                                                        downloadProg != null -> {
                                                            downloadManager.cancelDownload(episode.id)
                                                            Toast.makeText(context, context.getString(R.string.download_cancelled), Toast.LENGTH_SHORT).show()
                                                        }
                                                        downloadedEntry != null -> {
                                                            downloadManager.deleteDownload(episode.id)
                                                            Toast.makeText(context, context.getString(R.string.removed_from_downloads), Toast.LENGTH_SHORT).show()
                                                        }
                                                        else -> {
                                                            Toast.makeText(context, context.getString(R.string.downloading_episode), Toast.LENGTH_SHORT).show()
                                                            downloadManager.downloadEpisode(show, episode) { ok ->
                                                                Toast.makeText(
                                                                    context,
                                                                    context.getString(if (ok) R.string.episode_downloaded else R.string.download_failed),
                                                                    Toast.LENGTH_SHORT
                                                                ).show()
                                                            }
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.testTag("btn_download_episode_${episode.id}")
                                            ) {
                                                when {
                                                    downloadProg != null -> {
                                                        if (downloadProg >= 0f) {
                                                            CircularProgressIndicator(
                                                                progress = { downloadProg },
                                                                modifier = Modifier.size(22.dp),
                                                                strokeWidth = 2.5.dp,
                                                                color = MaterialTheme.colorScheme.primary
                                                            )
                                                        } else {
                                                            CircularProgressIndicator(
                                                                modifier = Modifier.size(22.dp),
                                                                strokeWidth = 2.5.dp,
                                                                color = MaterialTheme.colorScheme.primary
                                                            )
                                                        }
                                                    }
                                                    downloadedEntry != null -> {
                                                        Icon(
                                                            imageVector = Icons.Filled.DownloadDone,
                                                            contentDescription = stringResource(R.string.remove_download),
                                                            tint = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                    else -> {
                                                        Icon(
                                                            imageVector = Icons.Outlined.DownloadForOffline,
                                                            contentDescription = stringResource(R.string.download_file),
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                            }

                                            // Enqueue button (48dp touch target)
                                            val isQueued = queuedEpisodeIds.contains(episode.id)
                                            IconButton(
                                                onClick = { onEnqueueEpisode(episode) },
                                                modifier = Modifier.testTag("btn_enqueue_episode_${episode.id}")
                                            ) {
                                                Icon(
                                                    imageVector = if (isQueued) Icons.AutoMirrored.Filled.PlaylistAddCheck else Icons.AutoMirrored.Filled.PlaylistAdd,
                                                    contentDescription = stringResource(if (isQueued) R.string.in_up_next_queue else R.string.add_to_queue),
                                                    tint = if (isQueued) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }

                                        // Progress Bar for partially listened episodes
                                        if (!isFinished && progressFraction > 0.01f) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            LinearProgressIndicator(
                                                progress = { progressFraction },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(4.dp)
                                                    .clip(RoundedCornerShape(2.dp)),
                                                color = MaterialTheme.colorScheme.primary,
                                                trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.16f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Detail view
                PodcastEpisodeDetailView(
                    episode = targetEpisode,
                    show = show,
                    currentEpisode = currentEpisode,
                    isPlaying = isPlaying,
                    isLoading = isLoading,
                    currentPlaybackPosition = currentPlaybackPosition,
                    isQueued = queuedEpisodeIds.contains(targetEpisode.id),
                    isFinished = finishedIds.contains(targetEpisode.id),
                    savedProgress = progressMap[targetEpisode.id],
                    downloadedEntry = downloadedMap[targetEpisode.id],
                    downloadProgress = activeDownloadProgress[targetEpisode.id],
                    onSelectEpisode = onSelectEpisode,
                    onEnqueueEpisode = { onEnqueueEpisode(targetEpisode) },
                    onPlayEpisodeNext = { onPlayEpisodeNext(targetEpisode) },
                    onToggleFinished = { nextFinished ->
                        PodcastProgressManager.markFinished(context, targetEpisode.id, nextFinished)
                        Toast.makeText(
                            context,
                            context.getString(if (nextFinished) R.string.marked_as_played else R.string.marked_as_unplayed),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onToggleDownload = {
                        val active = activeDownloadProgress[targetEpisode.id]
                        val existing = downloadedMap[targetEpisode.id]
                        when {
                            active != null -> {
                                downloadManager.cancelDownload(targetEpisode.id)
                                Toast.makeText(context, context.getString(R.string.download_cancelled), Toast.LENGTH_SHORT).show()
                            }
                            existing != null -> {
                                downloadManager.deleteDownload(targetEpisode.id)
                                Toast.makeText(context, context.getString(R.string.removed_from_downloads), Toast.LENGTH_SHORT).show()
                            }
                            else -> {
                                Toast.makeText(context, context.getString(R.string.downloading_episode), Toast.LENGTH_SHORT).show()
                                downloadManager.downloadEpisode(show, targetEpisode) { ok ->
                                    Toast.makeText(
                                        context,
                                        context.getString(if (ok) R.string.episode_downloaded else R.string.download_failed),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    },
                    onSeek = onSeek,
                    onBack = { selectedDetailEpisode = null }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastEpisodeDetailView(
    episode: PodcastEpisode,
    show: RadioStation,
    currentEpisode: PodcastEpisode?,
    isPlaying: Boolean,
    isLoading: Boolean,
    currentPlaybackPosition: Long,
    isQueued: Boolean = false,
    isFinished: Boolean = false,
    savedProgress: PodcastPlaybackProgress? = null,
    downloadedEntry: DownloadedEpisode? = null,
    downloadProgress: Float? = null,
    onSelectEpisode: (PodcastEpisode) -> Unit,
    onEnqueueEpisode: () -> Unit = {},
    onPlayEpisodeNext: () -> Unit = {},
    onToggleFinished: (Boolean) -> Unit = {},
    onToggleDownload: () -> Unit = {},
    onSeek: (Long) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val isSelected = currentEpisode?.id == episode.id || (currentEpisode == null && episode.audioUrl == show.streamUrl)
    val isEpisodePlaying = isSelected && isPlaying

    var descriptionExpanded by remember { mutableStateOf(false) }
    var showMoreOptionsSheet by remember { mutableStateOf(false) }

    val effectiveDurationMs = maxOf(episode.durationMs, savedProgress?.durationMs ?: 0L)
    val effectivePosMs = if (isSelected && currentPlaybackPosition > 0L) currentPlaybackPosition else (savedProgress?.positionMs ?: 0L)
    val progressFraction = if (isFinished) 1f else PodcastProgressLogic.computeProgressFraction(effectivePosMs, effectiveDurationMs)
    val remainingMs = PodcastProgressLogic.computeRemainingMs(effectivePosMs, effectiveDurationMs)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 520.dp)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 8.dp)
    ) {
        // Sub Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back_to_list),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = show.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.episode_details),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Artwork & Title Block
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SubcomposeAsyncImage(
                model = episode.artworkUrl.ifBlank { show.imageUrl },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(90.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
            ) {
                val state = painter.state
                if (state is AsyncImagePainter.State.Success) {
                    SubcomposeAsyncImageContent()
                } else {
                    StationMonogramAvatar(
                        name = show.name,
                        genre = show.genre,
                        isPodcast = true,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = episode.title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        lineHeight = 24.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = buildString {
                        if (episode.pubDate.isNotBlank()) append(episode.pubDate)
                        if (effectiveDurationMs > 0L) {
                            if (isNotEmpty()) append(" • ")
                            append(formatDurationMs(effectiveDurationMs))
                        }
                        if (downloadedEntry != null) {
                            if (isNotEmpty()) append(" • ")
                            append(PodcastDownloadLogic.formatFileSize(downloadedEntry.fileSizeBytes))
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Listening Progress / Played Indicator
        if (isFinished || progressFraction > 0.01f) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Text(
                    text = if (isFinished) {
                        stringResource(R.string.episode_played_badge)
                    } else {
                        stringResource(
                            R.string.time_left_format,
                            PodcastProgressLogic.formatCompactDuration(remainingMs)
                        )
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Control Bar (Download, Mark Played, Play Next, Queue, Share, More, Play FAB)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Real Offline Download Button
                IconButton(
                    onClick = onToggleDownload,
                    modifier = Modifier.testTag("btn_detail_download")
                ) {
                    when {
                        downloadProgress != null -> {
                            if (downloadProgress >= 0f) {
                                CircularProgressIndicator(
                                    progress = { downloadProgress },
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.5.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.5.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        downloadedEntry != null -> {
                            Icon(
                                imageVector = Icons.Filled.DownloadDone,
                                contentDescription = stringResource(R.string.remove_download),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Outlined.DownloadForOffline,
                                contentDescription = stringResource(R.string.download_file),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                // Mark as Played / Unplayed Button
                IconButton(
                    onClick = { onToggleFinished(!isFinished) },
                    modifier = Modifier.testTag("btn_detail_mark_played")
                ) {
                    Icon(
                        imageVector = if (isFinished) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                        contentDescription = stringResource(if (isFinished) R.string.mark_as_unplayed else R.string.mark_as_finished),
                        tint = if (isFinished) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // Play Next Button
                IconButton(
                    onClick = onPlayEpisodeNext,
                    modifier = Modifier.testTag("btn_detail_play_next")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                        contentDescription = stringResource(R.string.play_next),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // Add to Queue Button
                IconButton(
                    onClick = onEnqueueEpisode,
                    modifier = Modifier.testTag("btn_detail_add_queue")
                ) {
                    Icon(
                        imageVector = if (isQueued) Icons.AutoMirrored.Filled.PlaylistAddCheck else Icons.AutoMirrored.Filled.PlaylistAdd,
                        contentDescription = stringResource(if (isQueued) R.string.in_up_next_queue else R.string.add_to_queue),
                        tint = if (isQueued) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // More options button
                IconButton(
                    onClick = { showMoreOptionsSheet = true },
                    modifier = Modifier.testTag("btn_detail_more_options")
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.more_options),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Giant Play/Pause FAB Button
            FloatingActionButton(
                onClick = { onSelectEpisode(episode) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.background,
                shape = CircleShape,
                modifier = Modifier
                    .size(54.dp)
                    .testTag("btn_detail_play_fab")
            ) {
                if (isSelected && isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.background,
                        strokeWidth = 3.dp
                    )
                } else {
                    Icon(
                        imageVector = if (isEpisodePlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(if (isEpisodePlaying) R.string.pause else R.string.play),
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Dynamic Tags row derived from show & episode metadata
        val dynamicTags = remember(show, episode, downloadedEntry) {
            buildList {
                if (downloadedEntry != null) add(context.getString(R.string.offline_ready_badge))
                if (show.name.isNotBlank()) add(show.name)
                show.genre.split(",", "•", "&").map { it.trim() }.filter { it.isNotBlank() }.forEach { add(it) }
                if (show.country.isNotBlank() && !show.country.equals("Global", ignoreCase = true)) add(show.country)
                if (episode.durationMs > 0L) add(formatDurationMs(episode.durationMs))
            }.distinct().take(5)
        }
        if (dynamicTags.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                dynamicTags.forEach { tag ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = tag,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Expandable Description
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.episode_description),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = episode.description.ifBlank { stringResource(R.string.episode_description_fallback) },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 21.sp,
                maxLines = if (descriptionExpanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(if (descriptionExpanded) R.string.see_less else R.string.see_more),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { descriptionExpanded = !descriptionExpanded }
                    .padding(vertical = 4.dp, horizontal = 2.dp)
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        // Chapters Section (Podcasting 2.0 & Auto-Generated)
        var chapters by remember(episode) { mutableStateOf(resolveChaptersForEpisode(episode)) }
        var transcriptText by remember(episode) { mutableStateOf<String?>(null) }

        LaunchedEffect(episode) {
            if (!episode.chaptersUrl.isNullOrBlank()) {
                val fetched = com.easeaudio.data.PodcastEpisodeService.fetchChaptersForEpisode(episode)
                if (fetched.isNotEmpty()) {
                    chapters = fetched
                }
            }
            if (!episode.transcriptUrl.isNullOrBlank()) {
                transcriptText = com.easeaudio.data.PodcastEpisodeService.fetchTranscriptForEpisode(episode)
            }
        }

        val activeChapterIndex = remember(currentPlaybackPosition, isSelected, isEpisodePlaying, chapters) {
            if (isSelected) {
                chapters.indexOfLast { currentPlaybackPosition >= it.startTimeMs }
            } else {
                -1
            }
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.chapters),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.chapters_auto_generated),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.chapter_count, chapters.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            chapters.forEachIndexed { idx, chapter ->
                val isActive = idx == activeChapterIndex

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            if (!isSelected) {
                                onSelectEpisode(episode)
                            }
                            onSeek(chapter.startTimeMs)
                            Toast.makeText(context, context.getString(R.string.seeking_to, chapter.title), Toast.LENGTH_SHORT).show()
                        }
                        .border(
                            width = if (isActive) 1.dp else 0.dp,
                            color = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else Color.Transparent,
                            shape = RoundedCornerShape(10.dp)
                        ),
                    color = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isActive && isEpisodePlaying) Icons.AutoMirrored.Filled.VolumeUp else Icons.Filled.PlayArrow,
                                contentDescription = null,
                                tint = if (isActive) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = chapter.title,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.starts_at, formatDurationMs(chapter.startTimeMs)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            )
                        }

                        Text(
                            text = chapter.durationText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                    }
                }
            }
        }

        if (!transcriptText.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(20.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .padding(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Notes,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.tab_transcripts),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = transcriptText!!,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 22.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(30.dp))
    }

    // Real, fully-wired More Options Modal Bottom Sheet
    if (showMoreOptionsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMoreOptionsSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
            dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SubcomposeAsyncImage(
                        model = episode.artworkUrl.ifBlank { show.imageUrl },
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(8.dp))
                    ) {
                        val state = painter.state
                        if (state is AsyncImagePainter.State.Success) {
                            SubcomposeAsyncImageContent()
                        } else {
                            StationMonogramAvatar(
                                name = show.name,
                                genre = show.genre,
                                isPodcast = true,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text(
                            text = episode.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (show.country.isNotBlank()) "${show.name} • ${show.country}" else show.name,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Spacer(modifier = Modifier.height(10.dp))

                val options = listOf(
                    Triple(
                        if (downloadedEntry != null) Icons.Filled.DeleteOutline else Icons.Filled.Download,
                        stringResource(
                            when {
                                downloadProgress != null -> R.string.cancel_download
                                downloadedEntry != null -> R.string.remove_download
                                else -> R.string.download_file
                            }
                        )
                    ) { onToggleDownload() },
                    Triple(
                        if (isFinished) Icons.Outlined.CheckCircle else Icons.Filled.CheckCircle,
                        stringResource(if (isFinished) R.string.mark_as_unplayed else R.string.mark_as_finished)
                    ) { onToggleFinished(!isFinished) },
                    Triple(
                        Icons.AutoMirrored.Filled.PlaylistPlay,
                        stringResource(R.string.play_next)
                    ) { onPlayEpisodeNext() },
                    Triple(
                        if (isQueued) Icons.AutoMirrored.Filled.PlaylistAddCheck else Icons.AutoMirrored.Filled.PlaylistAdd,
                        stringResource(if (isQueued) R.string.in_up_next_queue else R.string.add_to_queue)
                    ) { onEnqueueEpisode() },
                    Triple(
                        Icons.Filled.Share,
                        stringResource(R.string.share_episode)
                    ) { sharePodcastEpisode(context, show, episode) }
                )

                options.forEach { (icon, title, action) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable {
                                action()
                                showMoreOptionsSheet = false
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

private fun formatDurationMs(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val hours = minutes / 60
    val remMinutes = minutes % 60
    return if (hours > 0) "${hours}h ${remMinutes}m" else "${minutes}m"
}
