package com.easeaudio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.TextUnit

@Composable
fun StationMonogramAvatar(
    name: String,
    genre: String = "",
    isPodcast: Boolean = false,
    shape: Shape? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    isPlaying: Boolean = false,
    modifier: Modifier = Modifier
) {
    StationGradientPlaceholder(
        stationName = name,
        genre = genre,
        isPodcast = isPodcast,
        shape = shape,
        fontSize = fontSize,
        isPlaying = isPlaying,
        isLoading = false,
        modifier = modifier
    )
}
