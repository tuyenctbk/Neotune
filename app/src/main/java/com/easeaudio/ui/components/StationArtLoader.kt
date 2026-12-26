package com.easeaudio.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.request.ImageRequest
import com.easeaudio.util.StationLogoResolver
import kotlin.math.abs

/**
 * Curated dark-luminous audiophile gradient palettes for station artwork fallbacks.
 */
data class StationGradientPreset(
    val name: String,
    val colors: List<Color>,
    val accentColor: Color
)

object StationGradientPalette {
    val presets = listOf(
        StationGradientPreset(
            name = "Cyber Cyan",
            colors = listOf(Color(0xFF041426), Color(0xFF083A63), Color(0xFF00C2E0)),
            accentColor = Color(0xFF00F0FF)
        ),
        StationGradientPreset(
            name = "Synthwave Fuchsia",
            colors = listOf(Color(0xFF1A0630), Color(0xFF581C87), Color(0xFFDB2777)),
            accentColor = Color(0xFFEC4899)
        ),
        StationGradientPreset(
            name = "Sunset Amber",
            colors = listOf(Color(0xFF230F04), Color(0xFF9A3412), Color(0xFFD97706)),
            accentColor = Color(0xFFFBBF24)
        ),
        StationGradientPreset(
            name = "Electric Emerald",
            colors = listOf(Color(0xFF021C16), Color(0xFF065F46), Color(0xFF10B981)),
            accentColor = Color(0xFF34D399)
        ),
        StationGradientPreset(
            name = "Ultraviolet",
            colors = listOf(Color(0xFF0E0B2E), Color(0xFF312E81), Color(0xFF6366F1)),
            accentColor = Color(0xFF818CF8)
        ),
        StationGradientPreset(
            name = "Neon Rose",
            colors = listOf(Color(0xFF260412), Color(0xFF9F1239), Color(0xFFE11D48)),
            accentColor = Color(0xFFFB7185)
        ),
        StationGradientPreset(
            name = "Cosmic Purple",
            colors = listOf(Color(0xFF120424), Color(0xFF5B21B6), Color(0xFF8B5CF6)),
            accentColor = Color(0xFFC084FC)
        ),
        StationGradientPreset(
            name = "Oceanic Teal",
            colors = listOf(Color(0xFF031B1C), Color(0xFF115E59), Color(0xFF0D9488)),
            accentColor = Color(0xFF2DD4BF)
        ),
        StationGradientPreset(
            name = "Royal Gold",
            colors = listOf(Color(0xFF1B1206), Color(0xFF713F12), Color(0xFFCA8A04)),
            accentColor = Color(0xFFFACC15)
        ),
        StationGradientPreset(
            name = "Sonic Blue",
            colors = listOf(Color(0xFF061533), Color(0xFF1E40AF), Color(0xFF2563EB)),
            accentColor = Color(0xFF38BDF8)
        ),
        StationGradientPreset(
            name = "Cyber Coral",
            colors = listOf(Color(0xFF240712), Color(0xFF9A3412), Color(0xFFE11D48)),
            accentColor = Color(0xFFFB923C)
        ),
        StationGradientPreset(
            name = "Aurora Mint",
            colors = listOf(Color(0xFF031912), Color(0xFF047857), Color(0xFF059669)),
            accentColor = Color(0xFF6EE7B7)
        )
    )

    private val jazzIndices = listOf(2, 8, 4)        // Sunset Amber, Royal Gold, Ultraviolet
    private val chillIndices = listOf(7, 6, 11, 0)    // Oceanic Teal, Cosmic Purple, Aurora Mint, Cyber Cyan
    private val rockIndices = listOf(5, 10, 2)        // Neon Rose, Cyber Coral, Sunset Amber
    private val classicalIndices = listOf(4, 8, 9)    // Ultraviolet, Royal Gold, Sonic Blue
    private val newsIndices = listOf(9, 0, 7)         // Sonic Blue, Cyber Cyan, Oceanic Teal
    private val electronicIndices = listOf(0, 1, 4, 6) // Cyber Cyan, Synthwave Fuchsia, Ultraviolet, Cosmic Purple
    private val podcastIndices = listOf(6, 0, 10, 4)  // Cosmic Purple, Cyber Cyan, Cyber Coral, Ultraviolet

    fun getPresetForStation(
        name: String,
        genre: String = "",
        isPodcast: Boolean = false
    ): StationGradientPreset {
        val lowerGenre = genre.trim().lowercase()
        val lowerName = name.trim().lowercase()
        val seedSource = if (lowerName.isBlank() && lowerGenre.isBlank()) "neotune" else lowerName
        val seed = abs(seedSource.hashCode())

        val pool = when {
            isPodcast || lowerGenre.contains("podcast") || lowerName.contains("podcast") -> podcastIndices
            lowerGenre.contains("jazz") || lowerGenre.contains("blues") || lowerGenre.contains("soul") -> jazzIndices
            lowerGenre.contains("lo-fi") || lowerGenre.contains("lofi") || lowerGenre.contains("chill") ||
                lowerGenre.contains("ambient") || lowerGenre.contains("sleep") || lowerGenre.contains("lounge") -> chillIndices
            lowerGenre.contains("rock") || lowerGenre.contains("metal") || lowerGenre.contains("punk") -> rockIndices
            lowerGenre.contains("classic") || lowerGenre.contains("opera") || lowerGenre.contains("piano") -> classicalIndices
            lowerGenre.contains("news") || lowerGenre.contains("talk") || lowerGenre.contains("sport") ||
                lowerGenre.contains("info") -> newsIndices
            lowerGenre.contains("edm") || lowerGenre.contains("dance") || lowerGenre.contains("house") ||
                lowerGenre.contains("techno") || lowerGenre.contains("pop") || lowerGenre.contains("hit") -> electronicIndices
            else -> presets.indices.toList()
        }

        val index = pool[seed % pool.size]
        return presets[index]
    }
}

/**
 * Generates a polished dark-luminous, NeoTune-branded placeholder for any station or podcast.
 * Includes genre-aware deterministic color palettes, concentric broadcast signal arcs (radio)
 * or acoustic wave rings (podcast), subtle 5-bar bottom equalizer motif (animated when playing),
 * glassmorphic inner rim stroke, crisp framed monogram initials, and shimmer during loading.
 */
@Composable
fun StationGradientPlaceholder(
    stationName: String,
    modifier: Modifier = Modifier,
    genre: String = "",
    isPodcast: Boolean = false,
    shape: Shape? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    isPlaying: Boolean = false,
    isLoading: Boolean = false
) {
    val safeName = stationName.ifBlank { if (isPodcast) "Podcast" else "Radio" }
    val isActuallyPodcast = isPodcast ||
        genre.contains("podcast", ignoreCase = true) ||
        safeName.contains("podcast", ignoreCase = true)

    val preset = remember(safeName, genre, isActuallyPodcast) {
        StationGradientPalette.getPresetForStation(safeName, genre, isActuallyPodcast)
    }

    val initials = remember(safeName) {
        val clean = safeName.trim().replace(Regex("""\([^)]*\)"""), "").trim()
        val parts = clean.split(Regex("""[\s\-_.]+""")).filter { it.isNotBlank() }
        when {
            parts.isEmpty() -> "♪"
            parts[0].length in 2..4 && parts[0].all { it.isUpperCase() || it.isDigit() } -> parts[0]
            parts.size >= 2 -> "${parts[0].take(1)}${parts[1].take(1)}".uppercase()
            clean.length >= 2 -> clean.take(2).uppercase()
            else -> clean.uppercase()
        }
    }

    // Shimmer sweep animation only when actively in loading state
    val shimmerOffset = if (isLoading) {
        val shimmerTransition = rememberInfiniteTransition(label = "shimmerTransition")
        val anim by shimmerTransition.animateFloat(
            initialValue = -1f,
            targetValue = 2f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "shimmerSweep"
        )
        anim
    } else {
        0f
    }

    // 5-bar sculpted spectrum motif animations only when actively playing
    val eqTransition = if (isPlaying) rememberInfiniteTransition(label = "eqAnim") else null
    val eq0 = eqTransition?.animateFloat(
        initialValue = 0.25f, targetValue = 0.72f,
        animationSpec = infiniteRepeatable(tween(460, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq0"
    )?.value ?: 0.34f
    val eq1 = eqTransition?.animateFloat(
        initialValue = 0.75f, targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(380, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq1"
    )?.value ?: 0.62f
    val eq2 = eqTransition?.animateFloat(
        initialValue = 0.45f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(340, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq2"
    )?.value ?: 0.92f
    val eq3 = eqTransition?.animateFloat(
        initialValue = 0.85f, targetValue = 0.28f,
        animationSpec = infiniteRepeatable(tween(430, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq3"
    )?.value ?: 0.62f
    val eq4 = eqTransition?.animateFloat(
        initialValue = 0.22f, targetValue = 0.68f,
        animationSpec = infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "eq4"
    )?.value ?: 0.34f

    val eqHeights = listOf(eq0, eq1, eq2, eq3, eq4)

    BoxWithConstraints(
        modifier = modifier
            .then(if (shape != null) Modifier.clip(shape) else Modifier)
            .background(
                Brush.linearGradient(
                    colors = preset.colors,
                    start = Offset.Zero,
                    end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        val minDim = minOf(maxWidth, maxHeight)
        val isLargeBadge = minDim >= 64.dp
        val showSpectrum = minDim >= 44.dp

        // Multi-layered studio backdrop: ambient bloom, broadcast arcs / wave rings, spectrum bars, glass rim
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val minSide = minOf(w, h)
            val center = Offset(w * 0.5f, h * 0.48f)

            // 1. Soft radial accent bloom behind center emblem
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        preset.accentColor.copy(alpha = 0.30f),
                        preset.accentColor.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = minSide * 0.62f
                ),
                radius = minSide * 0.62f,
                center = center
            )

            // 2. Top-left subtle glass specular highlight
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(w * 0.18f, h * 0.16f),
                    radius = minSide * 0.55f
                ),
                radius = minSide * 0.55f,
                center = Offset(w * 0.18f, h * 0.16f)
            )

            // 3. NeoTune concentric broadcast arcs (radio) or studio acoustic rings (podcast)
            val strokePx = (minSide * 0.018f).coerceIn(1.dp.toPx(), 2.5.dp.toPx())
            val arcBrush = Brush.horizontalGradient(
                colors = listOf(
                    preset.accentColor.copy(alpha = 0.06f),
                    preset.accentColor.copy(alpha = 0.32f),
                    Color.White.copy(alpha = 0.24f),
                    preset.accentColor.copy(alpha = 0.32f),
                    preset.accentColor.copy(alpha = 0.06f)
                )
            )

            if (isActuallyPodcast) {
                val ringScales = listOf(0.38f, 0.56f, 0.74f)
                ringScales.forEachIndexed { idx, s ->
                    drawCircle(
                        color = preset.accentColor.copy(alpha = (0.20f - idx * 0.05f).coerceAtLeast(0.06f)),
                        radius = minSide * s * 0.5f,
                        center = center,
                        style = Stroke(width = strokePx * 0.85f)
                    )
                }
            } else {
                val arcScales = listOf(0.56f, 0.76f, 0.96f)
                arcScales.forEachIndexed { idx, s ->
                    val diameter = minSide * s
                    val topLeft = Offset(center.x - diameter / 2f, center.y - diameter / 2f)
                    val alpha = (0.34f - idx * 0.09f).coerceAtLeast(0.09f)
                    drawArc(
                        brush = arcBrush,
                        startAngle = 205f,
                        sweepAngle = 130f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = Size(diameter, diameter),
                        alpha = alpha,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }

            // 4. Sculpted 5-bar bottom acoustic spectrum motif
            if (showSpectrum) {
                val barCount = 5
                val barWidth = (minSide * 0.048f).coerceIn(2.dp.toPx(), 6.dp.toPx())
                val barGap = (minSide * 0.032f).coerceIn(1.5.dp.toPx(), 5.dp.toPx())
                val totalBarsWidth = barCount * barWidth + (barCount - 1) * barGap
                val maxBarHeight = (minSide * 0.14f).coerceIn(6.dp.toPx(), 24.dp.toPx())
                val baseBottom = h - (minSide * 0.075f)
                val startX = (w - totalBarsWidth) / 2f
                val barAlpha = if (isPlaying) 0.88f else 0.30f

                for (i in 0 until barCount) {
                    val bh = (maxBarHeight * eqHeights[i]).coerceAtLeast(barWidth)
                    val x = startX + i * (barWidth + barGap)
                    val y = baseBottom - bh
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = barAlpha),
                                preset.accentColor.copy(alpha = barAlpha * 0.85f)
                            ),
                            startY = y,
                            endY = baseBottom
                        ),
                        topLeft = Offset(x, y),
                        size = Size(barWidth, bh),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }
            }

            // 5. Delicate glassmorphic inner rim stroke
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.22f),
                        Color.Transparent,
                        preset.accentColor.copy(alpha = 0.18f)
                    ),
                    start = Offset.Zero,
                    end = Offset(w, h)
                ),
                style = Stroke(width = 1.dp.toPx())
            )

            // 6. Animated diagonal shimmer sweep when loading
            if (isLoading) {
                val shimmerStart = Offset(w * shimmerOffset, 0f)
                val shimmerEnd = Offset(w * (shimmerOffset + 0.55f), h)
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.22f),
                            Color.Transparent
                        ),
                        start = shimmerStart,
                        end = shimmerEnd
                    )
                )
            }
        }

        // Foreground Monogram Emblem
        val calculatedFontSize = when {
            fontSize != TextUnit.Unspecified -> fontSize
            minDim >= 180.dp -> 42.sp
            minDim >= 130.dp -> 32.sp
            minDim >= 96.dp -> 24.sp
            minDim >= 64.dp -> 17.sp
            minDim >= 48.dp -> 14.sp
            minDim >= 36.dp -> 12.sp
            else -> 10.sp
        }

        if (isLargeBadge) {
            val badgeSize = (minDim * 0.48f).coerceIn(36.dp, 112.dp)
            Box(
                modifier = Modifier
                    .offset(y = -(minDim * 0.04f))
                    .size(badgeSize)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF0A0F24).copy(alpha = 0.55f),
                                Color(0xFF0A0F24).copy(alpha = 0.35f)
                            )
                        )
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                preset.accentColor.copy(alpha = 0.65f),
                                Color.White.copy(alpha = 0.25f)
                            )
                        ),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = calculatedFontSize,
                        color = Color.White,
                        letterSpacing = if (initials.length > 2) 0.sp else 0.8.sp,
                        shadow = Shadow(
                            color = preset.accentColor.copy(alpha = 0.55f),
                            offset = Offset(0f, 1f),
                            blurRadius = 8f
                        )
                    ),
                    maxLines = 1
                )
            }

            // Crisp micro-type badge icon in top-end corner (radio wave or mic)
            val iconBadgeSize = (minDim * 0.16f).coerceIn(18.dp, 28.dp)
            val iconGlyphSize = (iconBadgeSize * 0.60f).coerceIn(11.dp, 16.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding((minDim * 0.07f).coerceIn(5.dp, 12.dp))
                    .size(iconBadgeSize)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.32f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isActuallyPodcast) Icons.Filled.Mic else Icons.Filled.Radio,
                    contentDescription = null,
                    tint = preset.accentColor.copy(alpha = 0.92f),
                    modifier = Modifier.size(iconGlyphSize)
                )
            }
        } else {
            Text(
                text = initials,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = calculatedFontSize,
                    color = Color.White,
                    letterSpacing = if (initials.length > 2) 0.sp else 0.5.sp,
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.5f),
                        offset = Offset(0f, 1f),
                        blurRadius = 4f
                    )
                ),
                maxLines = 1,
                modifier = if (showSpectrum) Modifier.offset(y = -(minDim * 0.04f)) else Modifier
            )
        }
    }
}

/**
 * Universal station artwork loader with intelligent fallback to a colorful gradient placeholder.
 *
 * 1. Checks and resolves URL via [StationLogoResolver].
 * 2. Fetches via Coil with crossfade enabled.
 * 3. While loading, displays [StationGradientPlaceholder] with a smooth luminous shimmer sweep.
 * 4. On Coil failure (HTTP error, connection timeout, missing art), automatically displays
 *    the station's unique colorful gradient placeholder.
 * 5. Smoothly crossfades between placeholder and loaded artwork.
 */
@Composable
fun StationArtLoader(
    imageUrl: String?,
    stationName: String,
    modifier: Modifier = Modifier,
    genre: String = "",
    isPodcast: Boolean = false,
    contentDescription: String? = stationName,
    shape: Shape = RoundedCornerShape(12.dp),
    contentScale: ContentScale = ContentScale.Crop,
    isPlaying: Boolean = false,
    borderWidth: Dp = 0.dp,
    borderColor: Color = Color.Transparent
) {
    val context = LocalContext.current
    val resolvedUrl = remember(imageUrl, stationName, genre) {
        if (!imageUrl.isNullOrBlank()) {
            imageUrl
        } else {
            StationLogoResolver.resolveStationLogo(
                name = stationName,
                favicon = "",
                homepage = "",
                tags = genre
            )
        }
    }

    val imageRequest = remember(resolvedUrl) {
        ImageRequest.Builder(context)
            .data(resolvedUrl.ifBlank { null })
            .crossfade(300)
            .build()
    }

    Box(
        modifier = modifier
            .clip(shape)
            .then(if (borderWidth > 0.dp) Modifier.border(borderWidth, borderColor, shape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        SubcomposeAsyncImage(
            model = imageRequest,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = Modifier.fillMaxSize()
        ) {
            when (painter.state) {
                is AsyncImagePainter.State.Success -> {
                    SubcomposeAsyncImageContent()
                }
                is AsyncImagePainter.State.Loading -> {
                    StationGradientPlaceholder(
                        stationName = stationName,
                        genre = genre,
                        isPodcast = isPodcast,
                        shape = shape,
                        isPlaying = isPlaying,
                        isLoading = true,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                is AsyncImagePainter.State.Error -> {
                    // Guaranteed fallback mechanism: renders custom colorful gradient placeholder
                    StationGradientPlaceholder(
                        stationName = stationName,
                        genre = genre,
                        isPodcast = isPodcast,
                        shape = shape,
                        isPlaying = isPlaying,
                        isLoading = false,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                else -> {
                    StationGradientPlaceholder(
                        stationName = stationName,
                        genre = genre,
                        isPodcast = isPodcast,
                        shape = shape,
                        isPlaying = isPlaying,
                        isLoading = false,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}
