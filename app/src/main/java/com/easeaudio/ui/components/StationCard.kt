package com.easeaudio.ui.components

import android.content.Intent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImageContent
import com.easeaudio.R
import com.easeaudio.data.RadioStation
import com.easeaudio.ui.theme.FavoriteHeartColor

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StationCard(
    station: RadioStation,
    isSelected: Boolean,
    isPlaying: Boolean,
    isDemoted: Boolean = false,
    isLoading: Boolean = false,
    isUnreachable: Boolean = false,
    isListenLater: Boolean = false,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleListenLater: () -> Unit = {},
    onBlockStation: () -> Unit = {},
    onDemoteStation: () -> Unit = {},
    onUndemoteStation: () -> Unit = {},
    focusRequester: FocusRequester? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val activeAccent = MaterialTheme.colorScheme.primary
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val focusScale by animateFloatAsState(
        targetValue = when {
            isPressed -> 0.975f
            isFocused -> 1.05f
            else -> 1.0f
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "station_card_focus_scale"
    )

    // Only animate glow when this card is active (focused or selected) — avoids
    // running 40+ concurrent infinite animations when a full grid is on screen.
    val isActive = isFocused || isSelected
    val glowPulse = rememberStationCardGlow(isActive = isActive)

    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged { isFocused = it.isFocused }
                .onKeyEvent { keyEvent ->
                    if (keyEvent.type == KeyEventType.KeyUp) {
                        when (keyEvent.key) {
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onSelect()
                                true
                            }
                            Key.Menu, Key.Spacebar -> {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                showMenu = true
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                }
                .scale(focusScale)
                .shadow(
                    elevation = if (isFocused) (14.dp + 6.dp * glowPulse) else 0.dp,
                    shape = RoundedCornerShape(18.dp),
                    spotColor = activeAccent,
                    ambientColor = activeAccent.copy(alpha = if (isFocused) 0.6f * glowPulse else 0f)
                )
                .clip(RoundedCornerShape(18.dp))
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(color = activeAccent.copy(alpha = 0.25f)),
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSelect()
                    },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        showMenu = true
                    }
                )
                .border(
                    width = if (isFocused) 3.5.dp else if (isSelected) 1.5.dp else 1.dp,
                    brush = if (isFocused) {
                        Brush.horizontalGradient(
                            listOf(
                                activeAccent,
                                Color.White.copy(alpha = 0.9f + 0.1f * glowPulse),
                                activeAccent
                            )
                        )
                    } else if (isSelected) {
                        Brush.horizontalGradient(
                            listOf(
                                activeAccent.copy(alpha = 0.8f),
                                activeAccent.copy(alpha = 0.4f)
                            )
                        )
                    } else {
                        Brush.horizontalGradient(
                            listOf(
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                            )
                        )
                    },
                    shape = RoundedCornerShape(18.dp)
                )
                .testTag("station_card_${station.id}"),
            color = if (isFocused) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f) else if (isSelected) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f) else MaterialTheme.colorScheme.surface
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isFocused) {
                            Modifier.background(
                                Brush.horizontalGradient(
                                    listOf(
                                        activeAccent.copy(alpha = 0.28f * glowPulse),
                                        activeAccent.copy(alpha = 0.08f),
                                        Color.Transparent
                                    )
                                )
                            )
                        } else Modifier
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val cardContext = LocalContext.current
                    val resolvedImageUrl = remember(station.name, station.imageUrl) {
                        com.easeaudio.util.StationLogoResolver.resolveStationLogo(
                            name = station.name,
                            favicon = station.imageUrl,
                            homepage = "",
                            tags = station.genre
                        )
                    }
                    val imageRequest = remember(resolvedImageUrl) {
                        coil.request.ImageRequest.Builder(cardContext)
                            .data(resolvedImageUrl.ifBlank { null })
                            .crossfade(true)
                            .build()
                    }
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(
                                width = if (isFocused) 2.5.dp else if (isSelected) 1.5.dp else 0.dp,
                                color = if (isFocused) activeAccent else if (isSelected) activeAccent.copy(alpha = 0.5f) else Color.Transparent,
                                shape = RoundedCornerShape(16.dp)
                            )
                    ) {
                        StationArtLoader(
                            imageUrl = resolvedImageUrl,
                            stationName = station.name,
                            genre = station.genre,
                            isPodcast = station.isPodcast,
                            isPlaying = isSelected && isPlaying,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxSize()
                        )
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.55f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(24.dp),
                                        color = activeAccent,
                                        strokeWidth = 2.5.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        tint = activeAccent,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 6.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = station.name,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = if (isFocused || isSelected) FontWeight.Black else FontWeight.Bold,
                                fontSize = if (isFocused) 16.sp else 15.sp
                            ),
                            color = if (isFocused) Color.White else if (isSelected) activeAccent else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        if (isSelected && isLoading) {
                            Text(
                                text = stringResource(R.string.buffering_stream),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                color = activeAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else if (isUnreachable) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = null,
                                    tint = Color(0xFFFFB74D),
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.stream_unreachable),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFFFB74D),
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val genreText = station.genre.ifBlank { stringResource(R.string.nav_radio) }
                                Text(
                                    text = genreText,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (isFocused) activeAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (station.bitrate.isNotBlank()) {
                                    Text(
                                        text = " • ${station.bitrate}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isFocused) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    )
                                }
                            }
                        }
                    }

                    if (isSelected) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = activeAccent,
                            modifier = Modifier.padding(start = 4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.background,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (isPlaying) stringResource(R.string.status_playing) else stringResource(R.string.status_tune_in),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Black,
                                        fontSize = 11.sp
                                    ),
                                    color = MaterialTheme.colorScheme.background
                                )
                            }
                        }
                    } else {
                        val favHeartScale by animateFloatAsState(
                            targetValue = if (station.isFavorite) 1.15f else 1.0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "card_fav_scale"
                        )
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggleFavorite()
                            },
                            modifier = Modifier
                                .focusProperties { canFocus = false }
                                .testTag("favorite_button_${station.id}")
                        ) {
                            Icon(
                                imageVector = if (station.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = stringResource(R.string.favorites),
                                tint = if (station.isFavorite) FavoriteHeartColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .size(22.dp)
                                    .scale(favHeartScale)
                            )
                        }
                    }
                }
            }
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            DropdownMenuItem(
                text = { Text(if (station.isFavorite) stringResource(R.string.remove_from_favorites) else stringResource(R.string.add_to_favorites), color = MaterialTheme.colorScheme.onSurface) },
                leadingIcon = { 
                    Icon(
                        imageVector = if (station.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, 
                        contentDescription = null, 
                        tint = if (station.isFavorite) FavoriteHeartColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    ) 
                },
                onClick = {
                    showMenu = false
                    onToggleFavorite()
                }
            )

            DropdownMenuItem(
                text = { Text(if (isListenLater) stringResource(R.string.remove_from_listen_later) else stringResource(R.string.add_to_listen_later), color = MaterialTheme.colorScheme.onSurface) },
                leadingIcon = { 
                    Icon(
                        imageVector = if (isListenLater) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, 
                        contentDescription = null, 
                        tint = MaterialTheme.colorScheme.primary
                    ) 
                },
                onClick = {
                    showMenu = false
                    onToggleListenLater()
                }
            )
            
            DropdownMenuItem(
                text = { 
                    Text(
                        if (isDemoted) stringResource(R.string.move_to_top) else stringResource(R.string.move_to_bottom), 
                        color = MaterialTheme.colorScheme.onSurface
                    ) 
                },
                leadingIcon = { 
                    Icon(
                        imageVector = if (isDemoted) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward, 
                        contentDescription = null, 
                        tint = MaterialTheme.colorScheme.primary
                    ) 
                },
                onClick = {
                    showMenu = false
                    if (isDemoted) onUndemoteStation() else onDemoteStation()
                }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline, thickness = 1.dp)

            DropdownMenuItem(
                text = { Text(stringResource(R.string.share_station), color = MaterialTheme.colorScheme.onSurface) },
                leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                onClick = {
                    showMenu = false
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val shareText = context.getString(R.string.share_station_format, station.name, station.genre, station.streamUrl)
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, station.name)
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share_station)))
                }
            )

            DropdownMenuItem(
                text = { Text(stringResource(R.string.block_this_station), color = Color(0xFFEF5350)) },
                leadingIcon = { Icon(Icons.Filled.Block, contentDescription = null, tint = Color(0xFFEF5350)) },
                onClick = {
                    showMenu = false
                    onBlockStation()
                }
            )
        }
    }
}

@Composable
private fun rememberStationCardGlow(isActive: Boolean): Float {
    if (!isActive) return 0.6f
    val infiniteTransition = rememberInfiniteTransition(label = "station_card_glow")
    val glowPulse by infiniteTransition.animateFloat(
        initialValue = 0.6f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_pulse"
    )
    return glowPulse
}

@Composable
fun StationCardShimmerPlaceholder(modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "station_shimmer")
    val shimmerOffset by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_x"
    )
    val baseColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    val highlightColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
    val shimmerBrush = Brush.linearGradient(
        colors = listOf(baseColor, highlightColor, baseColor),
        start = androidx.compose.ui.geometry.Offset(shimmerOffset - 320f, 0f),
        end = androidx.compose.ui.geometry.Offset(shimmerOffset, 0f)
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                shape = RoundedCornerShape(18.dp)
            ),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(shimmerBrush)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .height(16.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(shimmerBrush)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.46f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(shimmerBrush)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(shimmerBrush)
            )
        }
    }
}


