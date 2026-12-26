package com.easeaudio.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.easeaudio.R
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.easeaudio.data.RadioDatabase
import com.easeaudio.data.RadioStation
import com.easeaudio.data.CuratedStationsService
import com.easeaudio.data.RadioBrowserService
import com.easeaudio.data.iTunesPodcastService
import com.easeaudio.data.TrackArtworkService
import com.easeaudio.data.LyricsService
import com.easeaudio.data.SongLyrics
import com.easeaudio.firebase.FirebaseConfigManager
import com.easeaudio.network.NetworkQualityManager
import com.easeaudio.network.NetworkStatus
import android.os.Build
import kotlin.random.Random
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.easeaudio.util.StationLogoResolver
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.CommandButton
import android.os.Bundle

data class PlaybackErrorDetails(
    val stationName: String,
    val stationId: String,
    val streamUrl: String,
    val resolvedUrl: String?,
    val errorCode: Int,
    val errorCodeName: String,
    val errorMessage: String?,
    val causeMessage: String?,
    val httpStatusCode: Int? = null,
    val timestamp: Long = System.currentTimeMillis()
) {
    fun toFormattedLog(): String {
        return """
            |========== MEDIA3 STREAM PLAYBACK FAILURE ==========
            | Timestamp   : ${java.util.Date(timestamp)}
            | Station Name: $stationName
            | Station ID  : $stationId
            | Original URL: $streamUrl
            | Resolved URL: ${resolvedUrl ?: "N/A"}
            | Error Code  : $errorCode ($errorCodeName)
            | Error Msg   : ${errorMessage ?: "N/A"}
            | Cause Msg   : ${causeMessage ?: "N/A"}
            | HTTP Status : ${httpStatusCode ?: "N/A"}
            |====================================================
        """.trimMargin()
    }

    fun toUserSummary(): String {
        val codeStr = if (errorCodeName.isNotBlank()) errorCodeName else "Code $errorCode"
        val httpStr = if (httpStatusCode != null) " [HTTP $httpStatusCode]" else ""
        return "Failed to load $stationName ($codeStr$httpStr)"
    }
}

@OptIn(UnstableApi::class)
class RadioPlayerManager(context: Context) {
    private val context: Context = context.applicationContext

    companion object {
        @Volatile
        var sharedMediaLibrarySession: MediaLibrarySession? = null

        var sharedMediaSession: MediaSession?
            get() = sharedMediaLibrarySession
            set(value) {
                if (value is MediaLibrarySession) {
                    sharedMediaLibrarySession = value
                } else if (value == null) {
                    sharedMediaLibrarySession = null
                }
            }

        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: RadioPlayerManager? = null

        fun getInstance(context: Context): RadioPlayerManager {
            return instance ?: synchronized(this) {
                instance ?: RadioPlayerManager(context.applicationContext).also { instance = it }
            }
        }

        // Custom session commands for Android Auto / AAOS media controls bar
        const val CMD_THUMB_UP   = "com.neotune.radio.CMD_THUMB_UP"
        const val CMD_SKIP_NEXT  = "com.neotune.radio.CMD_SKIP_NEXT"
        const val CMD_THUMB_DOWN = "com.neotune.radio.CMD_THUMB_DOWN"
    }

    private val TAG = "RadioPlayerManager"
    val parametricEqProcessor = ParametricEqAudioProcessor()
    // BUG-3 fix: scope is @Volatile var so release() can cancel it and a potential
    // re-initialization path can see the updated reference. SupervisorJob ensures one
    // failing child coroutine (e.g. a crashed wave loop) does not cancel siblings.
    @Volatile private var scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    val networkQualityManager = NetworkQualityManager(context)
    val firebaseConfigManager = FirebaseConfigManager(context)

    val networkStatus: StateFlow<NetworkStatus> = networkQualityManager.networkStatus
    val remoteConfig = firebaseConfigManager.configState

    private var exoPlayer: ExoPlayer? = null
    private var hlsMediaSourceFactory: HlsMediaSource.Factory? = null
    private var progressiveMediaSourceFactory: ProgressiveMediaSource.Factory? = null
    private var defaultMediaSourceFactory: DefaultMediaSourceFactory? = null

    private fun appendToDebugLog(message: String) {
        scope.launch(Dispatchers.IO) {
            try {
                val file = java.io.File(context.filesDir, "radio_player_debug.log")
                val timestamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())
                file.appendText("[$timestamp] $message\n")
                if (file.length() > 250 * 1024) {
                    val lines = file.readLines()
                    if (lines.size > 500) {
                        file.writeText(lines.takeLast(500).joinToString("\n") + "\n")
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to write to debug log: ${e.message}")
            }
        }
    }
    private var mediaLibrarySession: MediaLibrarySession? = null
    private var mediaSession: MediaSession?
        get() = mediaLibrarySession
        set(value) {
            if (value is MediaLibrarySession) {
                mediaLibrarySession = value
            }
        }
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

    private val _currentStation = MutableStateFlow<RadioStation?>(null)
    val currentStation: StateFlow<RadioStation?> = _currentStation.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _hasActiveSession = MutableStateFlow(false)
    val hasActiveSession: StateFlow<Boolean> = _hasActiveSession.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    private val _playbackErrorDetails = MutableStateFlow<PlaybackErrorDetails?>(null)
    val playbackErrorDetails: StateFlow<PlaybackErrorDetails?> = _playbackErrorDetails.asStateFlow()

    private val _failedStationIds = MutableStateFlow<Set<String>>(emptySet())
    val failedStationIds: StateFlow<Set<String>> = _failedStationIds.asStateFlow()

    private var currentStationList: List<RadioStation> = emptyList()

    private val stationFailureCounts = mutableMapOf<String, Int>()
    private val nextCheckTime = mutableMapOf<String, Long>()
    private val knownStations = mutableMapOf<String, RadioStation>()
    private var silentCheckJob: Job? = null

    val upNextQueueManager = com.easeaudio.data.UpNextQueueManager.getInstance(context)
    val upNextQueue: StateFlow<List<com.easeaudio.data.QueuedEpisode>> = upNextQueueManager.queue
    val isAutoAdvanceEnabled: StateFlow<Boolean> = upNextQueueManager.autoAdvanceEnabled

    val audioComfortManager = com.easeaudio.data.AudioComfortManager.getInstance(context)
    val isSkipSilenceEnabled: StateFlow<Boolean> = audioComfortManager.isSkipSilenceEnabled
    val isVoiceBoostEnabled: StateFlow<Boolean> = audioComfortManager.isVoiceBoostEnabled
    val skipBackSeconds: StateFlow<Int> = audioComfortManager.skipBackSeconds
    val skipForwardSeconds: StateFlow<Int> = audioComfortManager.skipForwardSeconds

    private val _currentPodcastEpisode = MutableStateFlow<com.easeaudio.data.PodcastEpisode?>(null)
    val currentPodcastEpisode: StateFlow<com.easeaudio.data.PodcastEpisode?> = _currentPodcastEpisode.asStateFlow()

    @Volatile
    private var currentShowEpisodesList: List<com.easeaudio.data.PodcastEpisode> = emptyList()

    fun updateShowEpisodes(episodes: List<com.easeaudio.data.PodcastEpisode>) {
        currentShowEpisodesList = episodes
    }

    fun enqueueEpisode(show: RadioStation, episode: com.easeaudio.data.PodcastEpisode): Boolean {
        return upNextQueueManager.enqueue(show, episode)
    }

    fun playEpisodeNext(show: RadioStation, episode: com.easeaudio.data.PodcastEpisode) {
        upNextQueueManager.playNext(show, episode)
    }

    fun removeQueuedEpisode(episodeId: String) {
        upNextQueueManager.remove(episodeId)
    }

    fun moveQueuedEpisodeUp(index: Int) {
        upNextQueueManager.moveUp(index)
    }

    fun moveQueuedEpisodeDown(index: Int) {
        upNextQueueManager.moveDown(index)
    }

    fun clearUpNextQueue() {
        upNextQueueManager.clear()
    }

    fun setAutoAdvanceEnabled(enabled: Boolean) {
        upNextQueueManager.setAutoAdvanceEnabled(enabled)
    }

    fun playNextInUpNextQueue(): Boolean {
        val nextQueued = upNextQueueManager.popNext() ?: return false
        playPodcastEpisode(nextQueued.show, nextQueued.episode)
        return true
    }

    private fun handlePodcastEpisodeEnded(
        endedShow: RadioStation,
        endedEpisode: com.easeaudio.data.PodcastEpisode?
    ) {
        if (endedEpisode != null && endedEpisode.id.isNotBlank()) {
            com.easeaudio.data.PodcastProgressManager.markFinished(context, endedEpisode.id, finished = true)
        }
        if (!upNextQueueManager.autoAdvanceEnabled.value) return
        val nextQueued = upNextQueueManager.popNext()
        if (nextQueued != null) {
            Log.i(TAG, "Auto-advancing to queued episode: '${nextQueued.episode.title}'")
            playPodcastEpisode(nextQueued.show, nextQueued.episode)
            return
        }
        val nextInShow = com.easeaudio.data.UpNextQueueLogic.findNextShowEpisode(
            showEpisodes = currentShowEpisodesList,
            currentEpisodeId = endedEpisode?.id
        )
        if (nextInShow != null) {
            Log.i(TAG, "Auto-advancing to next show episode: '${nextInShow.title}'")
            playPodcastEpisode(endedShow, nextInShow)
        }
    }

    fun updateStationList(list: List<RadioStation>) {
        currentStationList = list
        list.forEach { station ->
            knownStations[station.id] = station
        }
    }

    private val _streamTitle = MutableStateFlow<String?>("Live Audio Stream")
    val streamTitle: StateFlow<String?> = _streamTitle.asStateFlow()

    private val _trackArtworkUrl = MutableStateFlow<String?>(null)
    val trackArtworkUrl: StateFlow<String?> = _trackArtworkUrl.asStateFlow()
    private var artworkFetchJob: Job? = null

    private val _currentLyrics = MutableStateFlow<SongLyrics?>(null)
    val currentLyrics: StateFlow<SongLyrics?> = _currentLyrics.asStateFlow()

    private val _isLoadingLyrics = MutableStateFlow(false)
    val isLoadingLyrics: StateFlow<Boolean> = _isLoadingLyrics.asStateFlow()

    fun fetchLyricsForCurrentTrack() {
        val title = _streamTitle.value ?: return
        val current = _currentStation.value
        scope.launch {
            _isLoadingLyrics.value = true
            try {
                val lyrics = LyricsService.fetchLyrics(title, current?.name ?: "")
                _currentLyrics.value = lyrics
            } catch (e: Exception) {
                Log.w(TAG, "Error fetching lyrics: ${e.message}")
            } finally {
                _isLoadingLyrics.value = false
            }
        }
    }

    // Visualizer real-time & simulated wave amplitudes (16 frequency bands)
    private val _waveAmplitudes = MutableStateFlow(List(16) { 0.2f })
    val waveAmplitudes: StateFlow<List<Float>> = _waveAmplitudes.asStateFlow()

    // Volume level 0.0f to 1.0f
    private val _volume = MutableStateFlow(0.85f)
    val volume: StateFlow<Float> = _volume.asStateFlow()

    private val audioEnginePrefs = context.getSharedPreferences("neotune_eq_prefs", Context.MODE_PRIVATE)

    // Sleep Timer
    private val _sleepTimerMinutesRemaining = MutableStateFlow<Int?>(null)
    val sleepTimerMinutesRemaining: StateFlow<Int?> = _sleepTimerMinutesRemaining.asStateFlow()

    private val _sleepFadeOutSeconds = MutableStateFlow(
        audioEnginePrefs.getInt("sleep_fade_out_seconds", 15).coerceIn(0, 60)
    )
    val sleepFadeOutSeconds: StateFlow<Int> = _sleepFadeOutSeconds.asStateFlow()

    private val _activeEqPresetState = MutableStateFlow(
        audioEnginePrefs.getString("active_eq_preset", "Balanced") ?: "Balanced"
    )
    val activeEqPresetState: StateFlow<String> = _activeEqPresetState.asStateFlow()

    private val _eqBandGains = MutableStateFlow(loadSavedBandGains())
    val eqBandGains: StateFlow<List<Float>> = _eqBandGains.asStateFlow()

    private fun loadSavedBandGains(): List<Float> {
        val raw = audioEnginePrefs.getString("custom_eq_bands", null)
        if (!raw.isNullOrBlank()) {
            val parsed = raw.split(",").mapNotNull { it.toFloatOrNull() }
            if (parsed.size == 5) {
                return parsed.map { it.coerceIn(-12f, 12f) }
            }
        }
        return listOf(0f, 0f, 0f, 0f, 0f)
    }

    private fun saveEqState(presetName: String, bands: List<Float>) {
        audioEnginePrefs.edit()
            .putString("active_eq_preset", presetName)
            .putString("custom_eq_bands", bands.joinToString(","))
            .apply()
    }

    // Podcast playback position (ms) and duration (ms)
    private val _currentPosition = MutableStateFlow(0L)
    val currentPosition: StateFlow<Long> = _currentPosition.asStateFlow()

    private val _totalDuration = MutableStateFlow(0L)
    val totalDuration: StateFlow<Long> = _totalDuration.asStateFlow()

    // Playback Speed (1.0x, 1.25x, 1.5x, 2.0x)
    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    fun setPlaybackSpeed(speed: Float) {
        _playbackSpeed.value = speed
        exoPlayer?.playbackParameters = androidx.media3.common.PlaybackParameters(speed)
    }

    fun skipBackward(ms: Long = 15000L) {
        exoPlayer?.let { player ->
            val current = player.currentPosition
            val newPos = (current - ms).coerceAtLeast(0L)
            player.seekTo(newPos)
            _currentPosition.value = newPos
        }
    }

    fun skipForward(ms: Long = 30000L) {
        exoPlayer?.let { player ->
            val current = player.currentPosition
            val duration = player.duration.coerceAtLeast(0L)
            val newPos = if (duration > 0) (current + ms).coerceAtMost(duration) else current + ms
            player.seekTo(newPos)
            _currentPosition.value = newPos
        }
    }

    private var sleepTimerJob: Job? = null
    private var waveAnimationJob: Job? = null
    private var positionPollingJob: Job? = null

    init {
        // Apply persisted EQ preset or custom 5-band curve on startup
        if (_activeEqPresetState.value == "Custom") {
            parametricEqProcessor.setCustomBands(_eqBandGains.value)
        } else {
            parametricEqProcessor.setPreset(_activeEqPresetState.value)
            _eqBandGains.value = parametricEqProcessor.getBandGains()
        }
        setupPlayer()
        observeNetworkChanges()
        startSilentChecking()
        // Async background pre-warm of real cached stations from Room database
        scope.launch(Dispatchers.IO) {
            try {
                val dbStations = RadioDatabase.getDatabase(context).radioDao().getAllStationsDirect()
                dbStations.forEach { st -> knownStations[st.id] = st }
                if (currentStationList.isEmpty() && dbStations.isNotEmpty()) {
                    currentStationList = dbStations
                }
            } catch (e: Exception) {
                Log.w(TAG, "Background pre-warm error: ${e.message}")
            }
        }

        // Auto-sync Home Screen widgets on playback and metadata changes
        scope.launch {
            kotlinx.coroutines.flow.combine(_isPlaying, _currentStation, _streamTitle) { _, _, _ -> }
                .collect {
                    com.easeaudio.widget.NeoTuneAppWidgetProvider.updateAllWidgets(context)
                }
        }
    }

    val streamRecorder: com.easeaudio.data.RadioStreamRecorder =
        com.easeaudio.data.RadioStreamRecorder.getInstance(context)
    val recordingState: StateFlow<com.easeaudio.data.RecordingState> = streamRecorder.recordingState

    fun toggleStreamRecording(): Boolean {
        return if (streamRecorder.recordingState.value.isRecording) {
            val file = streamRecorder.stopRecording()
            if (file != null) {
                val mb = file.length().toDouble() / (1024 * 1024)
                val sizeStr = if (mb >= 1.0) String.format(java.util.Locale.US, "%.1f MB", mb) else "${file.length() / 1024} KB"
                val msg = context.getString(R.string.recording_saved, file.name, sizeStr)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                }
            } else {
                val msg = context.getString(R.string.recording_stopped)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            false
        } else {
            val current = _currentStation.value
            if (current == null) {
                val msg = context.getString(R.string.recordings_empty)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                }
                return false
            }
            val started = streamRecorder.startRecording(current, _streamTitle.value)
            if (started) {
                val msg = context.getString(R.string.recording_started)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            started
        }
    }

    // BUG-4 fix: flags are read/written from multiple threads (Main listener + IO coroutine);
    // @Volatile ensures visibility across threads without heavier synchronization.
    @Volatile private var isFallbackAttempt = false
    @Volatile private var isCurrentAttemptHls = false
    @Volatile private var isCurrentAttemptForcedProgressive = false

    @OptIn(UnstableApi::class)
    private fun setupPlayer() {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
        if (wifiManager != null) {
            @Suppress("DEPRECATION")
            val wifiLockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wifiManager.createWifiLock(
                wifiLockMode,
                "EaseAudio:WifiLock"
            ).apply {
                setReferenceCounted(false)
            }
        }

        val netStatus = networkStatus.value
        val cfg = remoteConfig.value

        val minBuf = if (netStatus.isWifi) 4000 else cfg.minBufferMsCellular.toInt().coerceAtLeast(3000)
        val maxBuf = if (netStatus.isWifi) 15000 else cfg.maxBufferMsCellular.toInt().coerceAtLeast(10000)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                minBuf,
                maxBuf,
                1000,
                2000
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val userAgentStr = "Mozilla/5.0 (Linux; Android 14; Mobile EaseAudio/1.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgentStr)
            .setDefaultRequestProperties(
                mapOf(
                    "Accept" to "*/*",
                    "Accept-Language" to "en-US,en;q=0.9",
                    "Icy-MetaData" to "1",
                    "User-Agent" to userAgentStr
                )
            )
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10000)
            .setReadTimeoutMs(10000)

        val dataSourceFactory = DefaultDataSource.Factory(context.applicationContext, httpDataSourceFactory)

        val hlsFactory = HlsMediaSource.Factory(dataSourceFactory)
        val progressiveFactory = ProgressiveMediaSource.Factory(dataSourceFactory)
        val defaultFactory = DefaultMediaSourceFactory(dataSourceFactory)

        hlsMediaSourceFactory = hlsFactory
        progressiveMediaSourceFactory = progressiveFactory
        defaultMediaSourceFactory = defaultFactory

        val renderersFactory = object : DefaultRenderersFactory(context.applicationContext) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(parametricEqProcessor))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }

        parametricEqProcessor.setVoiceBoostEnabled(audioComfortManager.isVoiceBoostEnabled.value)

        exoPlayer = ExoPlayer.Builder(context.applicationContext, renderersFactory)
            .setMediaSourceFactory(defaultFactory)
            .setAudioAttributes(audioAttributes, true)
            .setLoadControl(loadControl)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build().apply {
                volume = _volume.value
                skipSilenceEnabled = audioComfortManager.isSkipSilenceEnabled.value
                addListener(object : Player.Listener {
                    override fun onAudioSessionIdChanged(audioSessionId: Int) {
                        if (audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                            initEqualizer(audioSessionId)
                            initVisualizer(audioSessionId)
                            initLoudnessEnhancer(audioSessionId)
                        }
                        appendToDebugLog("AudioSessionIdChanged -> $audioSessionId")
                    }

                    override fun onIsPlayingChanged(isPlayingNow: Boolean) {
                        _isPlaying.value = isPlayingNow
                        _isLoading.value = false
                        appendToDebugLog("IsPlayingChanged -> $isPlayingNow, Station: '${_currentStation.value?.name}'")
                        if (isPlayingNow) {
                            FirebaseManager.stopStreamBufferingTrace(success = true)
                            acquireLocks()
                            startWaveAnimation()
                            startPositionPolling()
                            _currentStation.value?.let { current ->
                                if (_failedStationIds.value.contains(current.id)) {
                                    _failedStationIds.value = _failedStationIds.value - current.id
                                }
                            }
                        } else {
                            releaseLocks()
                            stopWaveAnimation()
                            stopPositionPolling()
                        }
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        val reasonStr = when (reason) {
                            Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> "REPEAT"
                            Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> "AUTO"
                            Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> "SEEK"
                            Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED -> "PLAYLIST_CHANGED"
                            else -> "UNKNOWN($reason)"
                        }
                        val logMsg = "Media3 onMediaItemTransition -> Station: '${_currentStation.value?.name}', Reason: $reasonStr, MediaId: ${mediaItem?.mediaId}, Uri: ${mediaItem?.localConfiguration?.uri}, Title: ${mediaItem?.mediaMetadata?.title}"
                        Log.d(TAG, logMsg)
                        appendToDebugLog(logMsg)
                    }

                    override fun onPlaybackStateChanged(state: Int) {
                        val stateStr = when (state) {
                            Player.STATE_IDLE -> "STATE_IDLE"
                            Player.STATE_BUFFERING -> "STATE_BUFFERING"
                            Player.STATE_READY -> "STATE_READY"
                            Player.STATE_ENDED -> "STATE_ENDED"
                            else -> "UNKNOWN($state)"
                        }
                        val current = _currentStation.value
                        val logMsg = "Media3 onPlaybackStateChanged -> State: $stateStr, Station: '${current?.name}', PlayWhenReady: ${exoPlayer?.playWhenReady}, IsPlaying: ${exoPlayer?.isPlaying}"
                        Log.i(TAG, logMsg)
                        appendToDebugLog(logMsg)

                        when (state) {
                            Player.STATE_BUFFERING -> {
                                _isLoading.value = true
                                _playbackError.value = null
                                _currentStation.value?.let { station ->
                                    FirebaseManager.startStreamBufferingTrace(station.name)
                                }
                            }
                            Player.STATE_READY -> {
                                _isLoading.value = false
                                _playbackError.value = null
                                FirebaseManager.stopStreamBufferingTrace(success = true)
                                _currentStation.value?.let { currentStation ->
                                    if (_failedStationIds.value.contains(currentStation.id)) {
                                        _failedStationIds.value = _failedStationIds.value - currentStation.id
                                    }
                                }
                            }
                            Player.STATE_ENDED -> {
                                _isPlaying.value = false
                                _isLoading.value = false
                                val endedStation = _currentStation.value
                                if (endedStation?.isPodcast == true) {
                                    handlePodcastEpisodeEnded(endedStation, _currentPodcastEpisode.value)
                                }
                            }
                            Player.STATE_IDLE -> {
                                _isLoading.value = false
                            }
                        }
                    }

                    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                        val title = mediaMetadata.title?.toString()
                        val artist = mediaMetadata.artist?.toString()
                        val albumTitle = mediaMetadata.albumTitle?.toString()
                        val genre = mediaMetadata.genre?.toString()

                        val logMsg = "MediaMetadata updated -> Station: ${_currentStation.value?.name}, Title: $title, Artist: $artist, Album: $albumTitle, Genre: $genre"
                        Log.d(TAG, logMsg)
                        appendToDebugLog(logMsg)

                        val newStreamTitle = when {
                            !title.isNullOrBlank() && !artist.isNullOrBlank() -> "$artist - $title"
                            !title.isNullOrBlank() -> title
                            !artist.isNullOrBlank() -> artist
                            else -> _currentStation.value?.name ?: context.getString(R.string.live_audio_stream)
                        }
                        _streamTitle.value = newStreamTitle
                        _currentLyrics.value = null

                        artworkFetchJob?.cancel()
                        _trackArtworkUrl.value = null

                        val current = _currentStation.value
                        val liveStreamDefault = context.getString(R.string.live_audio_stream)
                        if (current != null && !current.isPodcast &&
                            !newStreamTitle.equals(current.name, ignoreCase = true) &&
                            !newStreamTitle.equals(liveStreamDefault, ignoreCase = true)
                        ) {
                            artworkFetchJob = scope.launch {
                                val art = TrackArtworkService.fetchTrackArtwork(newStreamTitle, current.name)
                                if (isActive) {
                                    _trackArtworkUrl.value = art
                                }
                            }
                        }
                    }

                    override fun onTracksChanged(tracks: Tracks) {
                        val trackDetails = StringBuilder("TracksChanged -> ")
                        for (group in tracks.groups) {
                            for (i in 0 until group.length) {
                                val format = group.getTrackFormat(i)
                                val isSupported = group.isTrackSupported(i)
                                val isSelected = group.isTrackSelected(i)
                                val detail = "[Type: ${group.type}, Mime: ${format.sampleMimeType}, Codecs: ${format.codecs}, SampleRate: ${format.sampleRate}Hz, Supported: $isSupported, Selected: $isSelected] "
                                trackDetails.append(detail)
                                Log.d(TAG, detail)
                            }
                        }
                        appendToDebugLog(trackDetails.toString())
                    }

                    override fun onPlayerErrorChanged(error: PlaybackException?) {
                        if (error != null) {
                            val logMsg = "Player Error Changed -> Code: ${error.errorCode} (${error.errorCodeName}): ${error.message}"
                            Log.w(TAG, logMsg)
                            appendToDebugLog(logMsg)
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        FirebaseManager.stopStreamBufferingTrace(success = false, reason = error.message ?: "Player Error")
                        var httpCode: Int? = null
                        var currentCause: Throwable? = error.cause
                        val causeTree = StringBuilder()
                        var depth = 0
                        while (currentCause != null) {
                            causeTree.append(" [Depth $depth: ${currentCause.javaClass.simpleName}: ${currentCause.message}]")
                            if (currentCause is HttpDataSource.InvalidResponseCodeException) {
                                httpCode = currentCause.responseCode
                            }
                            currentCause = currentCause.cause
                            depth++
                        }

                        val current = _currentStation.value
                        val currentUrl = exoPlayer?.currentMediaItem?.localConfiguration?.uri?.toString() ?: current?.streamUrl
                        val audioFormat = exoPlayer?.audioFormat

                        val errorLog = "ExoPlayer Detailed Exception -> Station: '${current?.name}', URL: '$currentUrl', ErrorCode: ${error.errorCode} (${error.errorCodeName}), Message: '${error.message}', HTTP Code: $httpCode, AudioFormat: [Mime: ${audioFormat?.sampleMimeType}, SampleRate: ${audioFormat?.sampleRate}, Channels: ${audioFormat?.channelCount}, Codecs: ${audioFormat?.codecs}], Causes: $causeTree"
                        Log.e(TAG, errorLog, error)
                        appendToDebugLog(errorLog)

                        val details = PlaybackErrorDetails(
                            stationName = current?.name ?: context.getString(R.string.unknown_station),
                            stationId = current?.id ?: "",
                            streamUrl = current?.streamUrl ?: "",
                            resolvedUrl = currentUrl,
                            errorCode = error.errorCode,
                            errorCodeName = error.errorCodeName,
                            errorMessage = error.message,
                            causeMessage = if (causeTree.isNotEmpty()) causeTree.toString() else error.cause?.message,
                            httpStatusCode = httpCode
                        )

                        Log.e(TAG, details.toFormattedLog(), error)

                        try {
                            val crashlytics = com.google.firebase.crashlytics.FirebaseCrashlytics.getInstance()
                            crashlytics.setCustomKey("station_name", current?.name ?: "Unknown")
                            crashlytics.setCustomKey("station_id", current?.id ?: "")
                            crashlytics.setCustomKey("stream_url", current?.streamUrl ?: "")
                            crashlytics.setCustomKey("error_code_name", error.errorCodeName)
                            crashlytics.setCustomKey("error_message", error.message ?: "")
                            crashlytics.setCustomKey("http_status_code", httpCode ?: -1)
                            crashlytics.recordException(error)
                        } catch (e: Exception) {
                            // Firebase Crashlytics not configured or initialized yet
                        }

                        // Fallback 1: If stream failed with manifest malformed error while playing as HLS, retry as Progressive
                        if (current != null && isCurrentAttemptHls && (error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED || error.cause is androidx.media3.common.ParserException || error.message?.contains("#EXTM3U", ignoreCase = true) == true)) {
                            Log.w(TAG, "Stream failed with manifest parsing error (${error.errorCodeName}). Retrying station '${current.name}' with ProgressiveMediaSource...")
                            playStationWithUrl(current, currentUrl ?: current.streamUrl, isFallback = true, forceProgressive = true)
                            return
                        }

                        // Fallback 2: If stream failed with container unsupported while playing as Progressive, retry as HLS
                        if (current != null && !isCurrentAttemptHls && !isCurrentAttemptForcedProgressive && error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) {
                            Log.w(TAG, "Progressive stream parsing failed with ${error.errorCodeName}. Retrying station '${current.name}' with HlsMediaSource...")
                            playStationWithUrl(current, currentUrl ?: current.streamUrl, isFallback = true, forceHls = true)
                            return
                        }

                        if (current != null && !isFallbackAttempt) {
                            val fallbackUrl = when {
                                currentUrl != null && currentUrl.startsWith("https://", ignoreCase = true) -> currentUrl.replaceFirst("https://", "http://", ignoreCase = true)
                                currentUrl != null && currentUrl.startsWith("http://", ignoreCase = true) -> currentUrl.replaceFirst("http://", "https://", ignoreCase = true)
                                else -> null
                            }
                            if (fallbackUrl != null && fallbackUrl != currentUrl) {
                                Log.w(TAG, "Stream failed with ${error.errorCodeName}. Retrying station '${current.name}' with fallback URL: $fallbackUrl")
                                playStationWithUrl(current, fallbackUrl, isFallback = true)
                                return
                            }
                        }

                        if (current != null && !isHealingAttempt) {
                            tryAutoHealStream(current, currentUrl)
                        }

                        _playbackErrorDetails.value = details
                        _isLoading.value = false
                        _isPlaying.value = false

                        // Reset player source properly when station load fails
                        try {
                            exoPlayer?.stop()
                            exoPlayer?.clearMediaItems()
                        } catch (e: Exception) {
                            Log.w(TAG, "Error resetting player source on failure: ${e.message}")
                        }

                        val isConnected = networkStatus.value.isConnected
                        if (isConnected) {
                            _currentStation.value?.let { st ->
                                _failedStationIds.value = _failedStationIds.value + st.id
                            }
                            _playbackError.value = if (httpCode == 403 || error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS) {
                                context.getString(R.string.stream_offline_notice)
                            } else {
                                "${context.getString(R.string.unable_connect_error)} [${error.errorCodeName}]"
                            }
                        } else {
                            _playbackError.value = context.getString(R.string.no_internet_error)
                        }
                        stopWaveAnimation()
                    }
                })
            }

        exoPlayer?.let { player ->
            try {
                val intent = com.easeaudio.util.AppIconManager.getLaunchIntent(context).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val forwardingPlayer = object : androidx.media3.common.ForwardingPlayer(player) {
                    override fun getAvailableCommands(): Player.Commands {
                        return super.getAvailableCommands().buildUpon()
                            .add(Player.COMMAND_SEEK_TO_NEXT)
                            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                            .remove(Player.COMMAND_SEEK_BACK)
                            .remove(Player.COMMAND_SEEK_FORWARD)
                            .build()
                    }

                    override fun isCommandAvailable(command: Int): Boolean {
                        if (command == Player.COMMAND_SEEK_TO_NEXT ||
                            command == Player.COMMAND_SEEK_TO_PREVIOUS ||
                            command == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ||
                            command == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) {
                            return true
                        }
                        val currentStation = _currentStation.value
                        val isPodcast = currentStation?.isPodcast == true
                        return if (!isPodcast && (command == Player.COMMAND_SEEK_BACK || command == Player.COMMAND_SEEK_FORWARD)) {
                            false
                        } else {
                            super.isCommandAvailable(command)
                        }
                    }

                    override fun seekToNext() {
                        playNextStation(currentStationList)
                    }

                    override fun seekToNextMediaItem() {
                        playNextStation(currentStationList)
                    }

                    override fun seekToPrevious() {
                        playPreviousStation(currentStationList)
                    }

                    override fun seekToPreviousMediaItem() {
                        playPreviousStation(currentStationList)
                    }

                    override fun isCurrentMediaItemLive(): Boolean {
                        val currentStation = _currentStation.value
                        return currentStation?.isPodcast != true
                    }

                    override fun isCurrentMediaItemSeekable(): Boolean {
                        val currentStation = _currentStation.value
                        return currentStation?.isPodcast == true
                    }

                    override fun getPlayerError(): PlaybackException? {
                        // Prevent AAOS Car Media Center from entering FATAL_ERROR (blank black screen) on offline network drops
                        return null
                    }

                    override fun getPlaybackState(): Int {
                        val state = super.getPlaybackState()
                        return if (state == Player.STATE_IDLE && _currentStation.value != null) {
                            if (_isLoading.value) Player.STATE_BUFFERING else Player.STATE_READY
                        } else {
                            state
                        }
                    }

                    override fun getCurrentMediaItem(): MediaItem? {
                        val superItem = super.getCurrentMediaItem()
                        if (superItem != null) return superItem
                        val st = _currentStation.value
                        return if (st != null) stationToMediaItem(st) else null
                    }

                    override fun play() {
                        val currentStation = _currentStation.value
                        if (currentStation != null && (player.playbackState == Player.STATE_IDLE ||
                                    player.playbackState == Player.STATE_ENDED ||
                                    player.mediaItemCount == 0 ||
                                    player.currentMediaItem == null ||
                                    _playbackError.value != null)) {
                            playStation(currentStation)
                        } else {
                            super.play()
                        }
                    }
                }

                // CommandButtons shown in Android Auto / AAOS media controls bar.
                // Declared before the callback so onConnect() can reference them when setting the custom layout.
                val thumbUpButton = CommandButton.Builder(CommandButton.ICON_HEART_UNFILLED)
                    .setDisplayName(context.getString(R.string.favorites))
                    .setSessionCommand(SessionCommand(CMD_THUMB_UP, Bundle.EMPTY))
                    .build()
                val skipNextButton = CommandButton.Builder(CommandButton.ICON_NEXT)
                    .setDisplayName(context.getString(R.string.next_station))
                    .setSessionCommand(SessionCommand(CMD_SKIP_NEXT, Bundle.EMPTY))
                    .build()
                val thumbDownButton = CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_5)
                    .setDisplayName(context.getString(R.string.skip_station))
                    .setSessionCommand(SessionCommand(CMD_THUMB_DOWN, Bundle.EMPTY))
                    .build()

                val mediaLibraryCallback = object : MediaLibrarySession.Callback {

                    // Grant Car Media / Android Auto full playback + browsing permissions when they connect.
                    // Without this, com.android.car.media and com.google.android.projection.gearhead
                    // connect but receive SessionResult.RESULT_ERROR_PERMISSION_DENIED on every command.
                    override fun onConnect(
                        session: MediaSession,
                        controller: MediaSession.ControllerInfo
                    ): MediaSession.ConnectionResult {
                        val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                            .add(SessionCommand(CMD_THUMB_UP, Bundle.EMPTY))
                            .add(SessionCommand(CMD_SKIP_NEXT, Bundle.EMPTY))
                            .add(SessionCommand(CMD_THUMB_DOWN, Bundle.EMPTY))
                            .build()
                        val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                            .add(Player.COMMAND_SEEK_TO_NEXT)
                            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                            .build()
                        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                            .setAvailableSessionCommands(sessionCommands)
                            .setAvailablePlayerCommands(playerCommands)
                            .setCustomLayout(listOf(thumbUpButton, skipNextButton, thumbDownButton))
                            .build()
                    }

                    override fun onGetLibraryRoot(
                        session: MediaLibrarySession,
                        browser: MediaSession.ControllerInfo,
                        params: MediaLibraryService.LibraryParams?
                    ): ListenableFuture<LibraryResult<MediaItem>> {
                        // When AAOS / Android Auto asks for "recent" root (e.g. after phone reconnects),
                        // return the same root and let onGetChildren serve recently played items from "folder_recent".
                        // Returning an error here would cause the car HMI to show a blank / not-available state.
                        val rootId = if (params?.isRecent == true) "folder_recent" else "root_neotune"
                        val rootTitle = if (params?.isRecent == true) context.getString(R.string.media_folder_recent_title) else context.getString(R.string.app_name)
                        val rootItem = createFolderItem(
                            id = rootId,
                            title = rootTitle,
                            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                            subtitle = if (params?.isRecent == true) context.getString(R.string.media_root_recent_subtitle) else context.getString(R.string.media_root_subtitle)
                        )
                        return Futures.immediateFuture(LibraryResult.ofItem(rootItem, params))
                    }

                    override fun onGetChildren(
                        session: MediaLibrarySession,
                        browser: MediaSession.ControllerInfo,
                        parentId: String,
                        page: Int,
                        pageSize: Int,
                        params: MediaLibraryService.LibraryParams?
                    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
                        val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
                        scope.launch(Dispatchers.IO) {
                            try {
                                val items = mutableListOf<MediaItem>()
                                when (parentId) {
                                    // When AAOS uses "folder_recent" as the library root (isRecent=true flow),
                                    // it will call onGetChildren("folder_recent") directly — handled by the
                                    // dedicated "folder_recent" branch below. The standard root still provides
                                    // the full folder hierarchy.
                                    "root_neotune", "root", "/" -> {
                                        items.add(createFolderItem("folder_favorites", context.getString(R.string.favorites), MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS, context.getString(R.string.favorites_subtitle)))
                                        items.add(createFolderItem("folder_top", context.getString(R.string.media_folder_top_title), MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS, context.getString(R.string.media_folder_top_desc)))
                                        items.add(createFolderItem("folder_recent", context.getString(R.string.media_folder_recent_title), MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS, context.getString(R.string.media_folder_recent_desc)))
                                        items.add(createFolderItem("folder_genres", context.getString(R.string.media_folder_genres_title), MediaMetadata.MEDIA_TYPE_FOLDER_GENRES, context.getString(R.string.media_folder_genres_desc)))
                                        items.add(createFolderItem("folder_podcasts", context.getString(R.string.media_folder_podcasts_title), MediaMetadata.MEDIA_TYPE_FOLDER_PODCASTS, context.getString(R.string.media_folder_podcasts_desc)))
                                    }
                                    "folder_favorites" -> {
                                        val favs = RadioDatabase.getDatabase(context).favoriteDao().getAllFavoritesDirect()
                                        if (favs.isNotEmpty()) {
                                            items.addAll(favs.map { fav ->
                                                val st = knownStations[fav.id] ?: RadioStation(
                                                    id = fav.id,
                                                    name = fav.name,
                                                    streamUrl = fav.streamUrl,
                                                    genre = fav.genre,
                                                    country = fav.country,
                                                    imageUrl = fav.imageUrl,
                                                    bitrate = fav.bitrate,
                                                    codec = fav.codec,
                                                    isCustom = fav.isCustom,
                                                    isFavorite = true
                                                )
                                                knownStations[st.id] = st
                                                stationToMediaItem(st)
                                            })
                                        } else {
                                            val favList = knownStations.values.filter { it.isFavorite }
                                            if (favList.isNotEmpty()) {
                                                items.addAll(favList.map { stationToMediaItem(it) })
                                            }
                                        }
                                    }
                                    "folder_top" -> {
                                        val topList = when {
                                            currentStationList.isNotEmpty() -> currentStationList
                                            else -> {
                                                val dbStations = RadioDatabase.getDatabase(context).radioDao().getAllStationsDirect()
                                                val list = if (dbStations.isNotEmpty()) dbStations else CuratedStationsService.getCuratedStations()
                                                currentStationList = list
                                                list.forEach { knownStations[it.id] = it }
                                                list
                                            }
                                        }
                                        items.addAll(topList.take(40).map { stationToMediaItem(it) })
                                    }
                                    "folder_recent" -> {
                                        val recents = RadioDatabase.getDatabase(context).radioDao().getRecentStationsDirect()
                                        if (recents.isNotEmpty()) {
                                            recents.forEach { knownStations[it.id] = it }
                                            items.addAll(recents.map { stationToMediaItem(it) })
                                        }
                                    }
                                    "folder_genres" -> {
                                        val genreList = listOf(
                                            "Pop" to "genre_pop",
                                            "Rock" to "genre_rock",
                                            "Jazz" to "genre_jazz",
                                            "Classical" to "genre_classical",
                                            "News & Talk" to "genre_news",
                                            "Electronic" to "genre_electronic",
                                            "Country" to "genre_country",
                                            "Dance" to "genre_dance",
                                            "Ambient" to "genre_ambient",
                                            "Hip Hop" to "genre_hiphop",
                                            "Lo-Fi" to "genre_lofi",
                                            "Metal" to "genre_metal",
                                            "Blues" to "genre_blues"
                                        )
                                        items.addAll(genreList.map { (name, id) ->
                                            createFolderItem(id, name, MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
                                        })
                                    }
                                    "folder_podcasts" -> {
                                        val podcasts = knownStations.values.filter { it.isPodcast }
                                        items.addAll(podcasts.map { stationToMediaItem(it) })
                                    }
                                    else -> {
                                        if (parentId.startsWith("genre_")) {
                                            val genreKeyword = parentId.removePrefix("genre_")
                                            val matching = knownStations.values.filter {
                                                it.genre.contains(genreKeyword, ignoreCase = true) ||
                                                it.name.contains(genreKeyword, ignoreCase = true)
                                            }.toMutableList()

                                            if (matching.isEmpty()) {
                                                val liveMatches = com.easeaudio.data.RadioBrowserService.fetchTopStations(limit = 20, genreTag = genreKeyword)
                                                liveMatches.forEach { knownStations[it.id] = it }
                                                matching.addAll(liveMatches)
                                            }
                                            items.addAll(matching.distinctBy { it.id }.take(30).map { stationToMediaItem(it) })
                                        }
                                    }
                                }

                                val fromIndex = (page * pageSize).coerceAtMost(items.size)
                                val toIndex = if (pageSize > 0) ((page + 1) * pageSize).coerceAtMost(items.size) else items.size
                                val paged = if (fromIndex < toIndex) items.subList(fromIndex, toIndex) else items
                                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(paged), params))
                            } catch (e: Exception) {
                                Log.e(TAG, "Error resolving children for $parentId: ${e.message}", e)
                                future.set(LibraryResult.ofError(SessionError.ERROR_UNKNOWN))
                            }
                        }
                        return future
                    }

                    override fun onGetItem(
                        session: MediaLibrarySession,
                        browser: MediaSession.ControllerInfo,
                        mediaId: String
                    ): ListenableFuture<LibraryResult<MediaItem>> {
                        val station = knownStations[mediaId]
                        if (station != null) {
                            return Futures.immediateFuture(LibraryResult.ofItem(stationToMediaItem(station), null))
                        }
                        if (mediaId.startsWith("folder_") || mediaId.startsWith("genre_") || mediaId == "root_neotune") {
                            val title = mediaId.removePrefix("folder_").removePrefix("genre_").replaceFirstChar { it.uppercase() }
                            return Futures.immediateFuture(LibraryResult.ofItem(createFolderItem(mediaId, title, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED), null))
                        }
                        val future = SettableFuture.create<LibraryResult<MediaItem>>()
                        scope.launch(Dispatchers.IO) {
                            try {
                                val dbStation = RadioDatabase.getDatabase(context).radioDao().getStationById(mediaId)
                                if (dbStation != null) {
                                    knownStations[dbStation.id] = dbStation
                                    future.set(LibraryResult.ofItem(stationToMediaItem(dbStation), null))
                                } else {
                                    future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
                                }
                            } catch (e: Exception) {
                                future.set(LibraryResult.ofError(SessionError.ERROR_UNKNOWN))
                            }
                        }
                        return future
                    }

                    override fun onAddMediaItems(
                        mediaSession: MediaSession,
                        controller: MediaSession.ControllerInfo,
                        mediaItems: MutableList<MediaItem>
                    ): ListenableFuture<MutableList<MediaItem>> {
                        val updatedItems = mediaItems.map { item ->
                            val station = knownStations[item.mediaId]
                            if (station != null) {
                                stationToMediaItem(station)
                            } else {
                                item
                            }
                        }.toMutableList()

                        val targetItem = updatedItems.firstOrNull()
                        if (targetItem != null) {
                            val targetId = targetItem.mediaId
                            val streamUriStr = targetItem.localConfiguration?.uri?.toString()
                                ?: targetItem.requestMetadata.mediaUri?.toString()
                                ?: targetId
                            val st = knownStations[targetId] ?: RadioStation(
                                id = targetId,
                                name = targetItem.mediaMetadata.title?.toString() ?: "Station",
                                streamUrl = streamUriStr,
                                genre = targetItem.mediaMetadata.artist?.toString() ?: "Radio",
                                country = "Global",
                                imageUrl = targetItem.mediaMetadata.artworkUri?.toString() ?: ""
                            )
                            scope.launch(Dispatchers.Main) {
                                playStation(st)
                            }
                        }
                        return Futures.immediateFuture(updatedItems)
                    }

                    override fun onSearch(
                        session: MediaLibrarySession,
                        browser: MediaSession.ControllerInfo,
                        query: String,
                        params: MediaLibraryService.LibraryParams?
                    ): ListenableFuture<LibraryResult<Void>> {
                        val future = SettableFuture.create<LibraryResult<Void>>()
                        scope.launch(Dispatchers.IO) {
                            val matching = searchStationsAsync(query)
                            session.notifySearchResultChanged(browser, query, matching.size, params)
                            future.set(LibraryResult.ofVoid(params))
                        }
                        return future
                    }

                    override fun onGetSearchResult(
                        session: MediaLibrarySession,
                        browser: MediaSession.ControllerInfo,
                        query: String,
                        page: Int,
                        pageSize: Int,
                        params: MediaLibraryService.LibraryParams?
                    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
                        val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
                        scope.launch(Dispatchers.IO) {
                            val matching = searchStationsAsync(query)
                            val fromIndex = (page * pageSize).coerceAtMost(matching.size)
                            val toIndex = if (pageSize > 0) ((page + 1) * pageSize).coerceAtMost(matching.size) else matching.size
                            val subList = if (fromIndex < toIndex) matching.subList(fromIndex, toIndex) else matching
                            val mediaItems = subList.map { stationToMediaItem(it) }
                            future.set(LibraryResult.ofItemList(ImmutableList.copyOf(mediaItems), params))
                        }
                        return future
                    }

                    @OptIn(UnstableApi::class)
                    override fun onPlaybackResumption(
                        mediaSession: MediaSession,
                        controller: MediaSession.ControllerInfo
                    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                        val current = _currentStation.value
                        if (current != null) {
                            val item = stationToMediaItem(current)
                            val itemsWithStart = MediaSession.MediaItemsWithStartPosition(
                                ImmutableList.of(item),
                                0,
                                exoPlayer?.currentPosition ?: 0L
                            )
                            return Futures.immediateFuture(itemsWithStart)
                        }
                        val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
                        scope.launch(Dispatchers.IO) {
                            try {
                                val recents = RadioDatabase.getDatabase(context).radioDao().getRecentStationsDirect()
                                val candidate = recents.firstOrNull() ?: currentStationList.firstOrNull()
                                if (candidate != null) {
                                    knownStations[candidate.id] = candidate
                                    val item = stationToMediaItem(candidate)
                                    val itemsWithStart = MediaSession.MediaItemsWithStartPosition(
                                        ImmutableList.of(item),
                                        0,
                                        0L
                                    )
                                    withContext(Dispatchers.Main) {
                                        setPreloadedStation(candidate)
                                    }
                                    future.set(itemsWithStart)
                                } else {
                                    future.setException(UnsupportedOperationException("No recent station to resume"))
                                }
                            } catch (e: Exception) {
                                future.setException(e)
                            }
                        }
                        return future
                    }

                    @Suppress("DEPRECATION")
                    override fun onPlayerCommandRequest(
                        session: MediaSession,
                        controller: MediaSession.ControllerInfo,
                        playerCommand: Int
                    ): Int {
                        if (playerCommand == Player.COMMAND_SEEK_TO_NEXT) {
                            scope.launch(Dispatchers.Main) {
                                playNextStation(currentStationList)
                            }
                        }
                        if (playerCommand == Player.COMMAND_SEEK_TO_PREVIOUS) {
                            scope.launch(Dispatchers.Main) {
                                playPreviousStation(currentStationList)
                            }
                        }
                        return super.onPlayerCommandRequest(session, controller, playerCommand)
                    }

                    override fun onCustomCommand(
                        session: MediaSession,
                        controller: MediaSession.ControllerInfo,
                        customCommand: SessionCommand,
                        args: Bundle
                    ): ListenableFuture<SessionResult> {
                        when (customCommand.customAction) {
                            CMD_THUMB_UP -> {
                                val station = _currentStation.value
                                if (station != null) {
                                    scope.launch(Dispatchers.IO) {
                                        try {
                                            val db = RadioDatabase.getDatabase(context)
                                            val isFav = db.favoriteDao().isFavoriteDirect(station.id)
                                            if (isFav) {
                                                db.favoriteDao().deleteFavoriteById(station.id)
                                                db.radioDao().updateFavoriteStatus(station.id, false)
                                                knownStations[station.id] = station.copy(isFavorite = false)
                                            } else {
                                                val favEntity = com.easeaudio.data.FavoriteStation(
                                                    id = station.id,
                                                    name = station.name,
                                                    streamUrl = station.streamUrl,
                                                    genre = station.genre,
                                                    country = station.country,
                                                    imageUrl = station.imageUrl,
                                                    bitrate = station.bitrate,
                                                    codec = station.codec,
                                                    isCustom = station.isCustom
                                                )
                                                db.favoriteDao().insertFavorite(favEntity)
                                                db.radioDao().updateFavoriteStatus(station.id, true)
                                                knownStations[station.id] = station.copy(isFavorite = true)
                                            }
                                            withContext(Dispatchers.Main) {
                                                _currentStation.value = knownStations[station.id]
                                            }
                                        } catch (e: Exception) {
                                            Log.w(TAG, "Error toggling favorite from Auto: ${e.message}")
                                        }
                                    }
                                }
                            }
                            CMD_SKIP_NEXT -> {
                                scope.launch(Dispatchers.Main) { playNextStation(currentStationList) }
                            }
                            CMD_THUMB_DOWN -> {
                                // Skip to next (thumb-down = skip this station)
                                scope.launch(Dispatchers.Main) { playNextStation(currentStationList) }
                            }
                        }
                        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                }

                // Use applicationContext + explicit session ID so AAOS CarMediaService can
                // reliably discover and reconnect to this session after process restart.
                mediaLibrarySession = MediaLibrarySession.Builder(context.applicationContext, forwardingPlayer, mediaLibraryCallback)
                    .setSessionActivity(pendingIntent)
                    .setId("neotune_radio_session")
                    .build().also {
                        sharedMediaLibrarySession = it
                    }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create MediaLibrarySession: ${e.message}", e)
            }
        }
    }

    fun stationToMediaItem(station: RadioStation): MediaItem {
        // Resolve best-available artwork URL (handles .ico files, blocked domains,
        // known broadcaster domains, and genre-themed Unsplash fallbacks).
        // This ensures Android Auto and AAOS always show a proper image in the
        // Now Playing card rather than a blank / broken icon.
        val resolvedArtworkUrl = try {
            StationLogoResolver.resolveStationLogo(
                name = station.name,
                favicon = station.imageUrl,
                homepage = "",
                tags = station.genre
            ).ifBlank { null }
        } catch (e: Exception) {
            if (station.imageUrl.isNotBlank()) station.imageUrl else null
        }
        val artworkUri = try {
            if (resolvedArtworkUrl != null) Uri.parse(resolvedArtworkUrl) else null
        } catch (e: Exception) {
            null
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(station.name)
            .setArtist(station.genre)
            .setSubtitle(if (station.isPodcast) "Podcast" else station.country)
            .setArtworkUri(artworkUri)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(if (station.isPodcast) MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE else MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .build()

        return MediaItem.Builder()
            .setMediaId(station.id)
            .setUri(station.streamUrl)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun createFolderItem(id: String, title: String, mediaType: Int, subtitle: String? = null): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setIsPlayable(false)
            .setIsBrowsable(true)
            .setMediaType(mediaType)
            .build()

        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(metadata)
            .build()
    }

    private suspend fun searchStationsAsync(query: String): List<RadioStation> = withContext(Dispatchers.IO) {
        val q = query.trim().lowercase()
        if (q.isBlank()) return@withContext (if (currentStationList.isNotEmpty()) currentStationList else CuratedStationsService.getCachedStations()).take(20)
        val localMatches = knownStations.values.filter {
            it.name.lowercase().contains(q) ||
            it.genre.lowercase().contains(q) ||
            it.country.lowercase().contains(q)
        }.toMutableList()

        if (localMatches.size < 10) {
            try {
                val onlineMatches = com.easeaudio.data.RadioBrowserService.fetchTopStations(limit = 30, searchQuery = q)
                onlineMatches.forEach { knownStations[it.id] = it }
                localMatches.addAll(onlineMatches)
            } catch (e: Exception) {
                Log.w(TAG, "Online search error for '$query': ${e.message}")
            }
        }
        return@withContext localMatches.distinctBy { it.id }.take(30)
    }

    @Volatile private var isHealingAttempt = false

    suspend fun attemptStreamHealing(station: RadioStation, failedUrl: String?): RadioStation? = withContext(Dispatchers.IO) {
        if (station.isPodcast) return@withContext null
        try {
            Log.i(TAG, "Attempting automated online stream healing for station '${station.name}'...")

            // 1. Try UUID lookup first if station.id is a RadioBrowser UUID
            if (station.id.length in 32..38 && station.id.contains("-")) {
                val uuidStation = com.easeaudio.data.RadioBrowserService.fetchStationByUuid(station.id)
                if (uuidStation != null &&
                    uuidStation.streamUrl.isNotBlank() &&
                    uuidStation.streamUrl != station.streamUrl &&
                    uuidStation.streamUrl != failedUrl
                ) {
                    Log.i(TAG, "Found fresh stream via UUID lookup for '${station.name}': ${uuidStation.streamUrl}")
                    return@withContext station.copy(streamUrl = uuidStation.streamUrl)
                }
            }

            // 2. Candidate names generation (cleaning leading '#', numbers, brackets, etc.)
            val rawName = station.name
            val candidates = mutableListOf<String>()

            val beforeHyphen = rawName.split("-").firstOrNull()?.trim() ?: rawName
            candidates.add(beforeHyphen)

            val cleanNoSymbols = beforeHyphen
                .replace(Regex("""^[\s#!*0-9._/]+"""), "")
                .replace(Regex("""[\(\[].*?[\)\]]"""), "")
                .trim()
            if (cleanNoSymbols.isNotBlank() && !candidates.contains(cleanNoSymbols)) {
                candidates.add(cleanNoSymbols)
            }

            val cleanNoLeadingHash = beforeHyphen
                .replace(Regex("""^[\s#*!]+"""), "")
                .replace(Regex("""[\(\[].*?[\)\]]"""), "")
                .trim()
            if (cleanNoLeadingHash.isNotBlank() && !candidates.contains(cleanNoLeadingHash)) {
                candidates.add(cleanNoLeadingHash)
            }

            for (queryName in candidates) {
                val results = com.easeaudio.data.RadioBrowserService.fetchTopStations(
                    limit = 10,
                    searchQuery = queryName,
                    country = if (station.country != "Global") station.country else ""
                )
                val freshStream = results.firstOrNull { candidate ->
                    candidate.streamUrl.isNotBlank() &&
                            candidate.streamUrl != station.streamUrl &&
                            candidate.streamUrl != failedUrl
                }
                if (freshStream != null) {
                    return@withContext station.copy(streamUrl = freshStream.streamUrl)
                }

                if (station.country.isNotBlank() && station.country != "Global") {
                    val globalResults = com.easeaudio.data.RadioBrowserService.fetchTopStations(
                        limit = 10,
                        searchQuery = queryName,
                        country = ""
                    )
                    val globalFresh = globalResults.firstOrNull { candidate ->
                        candidate.streamUrl.isNotBlank() &&
                                candidate.streamUrl != station.streamUrl &&
                                candidate.streamUrl != failedUrl
                    }
                    if (globalFresh != null) {
                        return@withContext station.copy(streamUrl = globalFresh.streamUrl)
                    }
                }
            }

            // 3. Known reliable network backups
            val lowerName = station.name.lowercase()
            if (lowerName.contains("xone")) {
                val xoneBackup = "https://stream.zeno.fm/dnukwf7q3a0uv"
                if (xoneBackup != failedUrl && xoneBackup != station.streamUrl) {
                    return@withContext station.copy(streamUrl = xoneBackup)
                }
            }

            if ((lowerName.contains("100 greatest") || lowerName.contains("greatest classical")) &&
                (lowerName.contains("classical") || lowerName.contains("classic") || station.genre.contains("Classical", ignoreCase = true))
            ) {
                val classicalBackups = listOf(
                    "https://stream.radioparadise.com/mellow-128.mp3",
                    "https://strm112.1.fm/classical_mobile_mp3",
                    "https://icecast.walmradio.com:8443/classical"
                )
                val activeBackup = classicalBackups.firstOrNull { it != failedUrl && it != station.streamUrl }
                if (activeBackup != null) {
                    Log.i(TAG, "Selected verified classical mirror for '${station.name}': $activeBackup")
                    return@withContext station.copy(streamUrl = activeBackup)
                }
            }

            // 4. Genre fallback: If specific station is down, find a working top station in the same genre
            if (station.genre.isNotBlank() && station.genre != "General") {
                val genreResults = com.easeaudio.data.RadioBrowserService.fetchTopStations(
                    limit = 5,
                    searchQuery = "",
                    genreTag = station.genre,
                    country = ""
                )
                val genreFresh = genreResults.firstOrNull { candidate ->
                    candidate.streamUrl.isNotBlank() &&
                            candidate.streamUrl != station.streamUrl &&
                            candidate.streamUrl != failedUrl
                }
                if (genreFresh != null) {
                    Log.i(TAG, "Selected top genre mirror (${station.genre}) for '${station.name}': ${genreFresh.streamUrl}")
                    return@withContext station.copy(streamUrl = genreFresh.streamUrl)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "attemptStreamHealing failed for ${station.name}: ${e.message}")
        }
        null
    }

    private fun tryAutoHealStream(station: RadioStation, failedUrl: String?) {
        if (station.isPodcast || isHealingAttempt) return
        isHealingAttempt = true
        scope.launch(Dispatchers.IO) {
            try {
                val freshStream = attemptStreamHealing(station, failedUrl)
                if (freshStream != null) {
                    Log.i(TAG, "Stream Auto-Healed! Switched '${station.name}' to fresh mirror: ${freshStream.streamUrl}")
                    withContext(Dispatchers.Main) {
                        val updatedStation = station.copy(streamUrl = freshStream.streamUrl)
                        _currentStation.value = updatedStation
                        _failedStationIds.value = _failedStationIds.value - station.id
                        _playbackError.value = null
                        _isLoading.value = true
                        playStationWithUrl(updatedStation, freshStream.streamUrl, isFallback = true)
                    }
                    return@launch
                }
            } catch (e: Exception) {
                Log.e(TAG, "Auto-healing failed for ${station.name}: ${e.message}")
            } finally {
                isHealingAttempt = false
            }
        }
    }


    private fun observeNetworkChanges() {
        scope.launch {
            networkStatus.collect { status ->
                Log.d(TAG, "Network condition updated: ${status.label}")
                // If currently playing and network recovers or changes, ensure continuity
                if (_isPlaying.value && !status.isConnected) {
                    _playbackError.value = context.getString(R.string.waiting_network_reconnect)
                } else if (_isPlaying.value && status.isConnected && _playbackError.value != null) {
                    _playbackError.value = null
                }
            }
        }
    }

    internal suspend fun resolveDirectStreamUrl(rawUrl: String, station: RadioStation? = null): String = withContext(Dispatchers.IO) {
        if (rawUrl.isBlank()) return@withContext rawUrl
        var currentUrl = rawUrl.trim()
        if (currentUrl.startsWith("file:", ignoreCase = true) || currentUrl.startsWith("content:", ignoreCase = true)) {
            return@withContext currentUrl
        }
        
        // Rewrite old/broken VOV (Voice of Vietnam) stream URLs on audio-lss.vov.vn to their working, live formats
        if (currentUrl.contains("audio-lss.vov.vn", ignoreCase = true)) {
            val vovMatch = Regex("""\b(vov\d+)\b""", RegexOption.IGNORE_CASE).find(currentUrl)
            if (vovMatch != null) {
                val channel = vovMatch.groupValues[1].lowercase()
                currentUrl = "https://audio-lss.vov.vn/live/$channel.m3u8"
                Log.d(TAG, "Rewrote old VOV stream URL to active live URL: $currentUrl")
                return@withContext currentUrl
            }
        }

        // Rewrite dead Zing MP3 (zmdcdn.me / zmp3) stream URLs (e.g. XONE FM, Chạm Radio, Zing Bolero) to active live streams
        if (currentUrl.contains("zmdcdn.me", ignoreCase = true) || currentUrl.contains("zmp3", ignoreCase = true)) {
            if (station?.name?.contains("xone", ignoreCase = true) == true || currentUrl.contains("e75e51f26db784e9dda6")) {
                val activeXoneUrl = "https://stream.zeno.fm/dnukwf7q3a0uv"
                Log.d(TAG, "Rewrote dead Zing MP3 XONE FM URL to active stream: $activeXoneUrl")
                return@withContext activeXoneUrl
            }
        }
        if (station?.name?.contains("xone fm", ignoreCase = true) == true &&
            (currentUrl.isBlank() || currentUrl.contains("zmdcdn.me", ignoreCase = true) || currentUrl.contains("zmp3", ignoreCase = true))
        ) {
            val activeXoneUrl = "https://stream.zeno.fm/dnukwf7q3a0uv"
            Log.d(TAG, "Directed XONE FM to verified active stream: $activeXoneUrl")
            return@withContext activeXoneUrl
        }

        val lower = currentUrl.lowercase()
        // If it's a direct HLS manifest, direct audio stream, or standard stream endpoint, return immediately for ExoPlayer
        val isExplicitPlaylist = (lower.endsWith(".pls") || lower.contains(".pls?") ||
                ((lower.endsWith(".m3u") || lower.contains(".m3u?")) && !lower.endsWith(".m3u8") && !lower.contains(".m3u8?")))
        val isPodcastRss = lower.endsWith(".xml") || lower.endsWith(".rss") || lower.contains("/feed") || lower.contains("/rss")

        if (!isExplicitPlaylist && !isPodcastRss) {
            return@withContext currentUrl
        }

        try {
            var redirectCount = 0
            while (redirectCount < 3) {
                val connection = (java.net.URL(currentUrl).openConnection() as java.net.HttpURLConnection).apply {
                    (this as? javax.net.ssl.HttpsURLConnection)?.apply {
                        sslSocketFactory = com.easeaudio.util.NetworkSecurityHelper.sslSocketFactory
                        hostnameVerifier = com.easeaudio.util.NetworkSecurityHelper.hostnameVerifier
                    }
                    connectTimeout = 4000
                    readTimeout = 4000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
                    setRequestProperty("Accept", "*/*")
                }
                val responseCode = connection.responseCode
                if (responseCode in 300..399) {
                    val location = connection.getHeaderField("Location")
                    connection.disconnect()
                    if (!location.isNullOrBlank()) {
                        currentUrl = location.trim()
                        redirectCount++
                        continue
                    }
                }

                if (responseCode in 200..299) {
                    val contentType = (connection.contentType ?: "").lowercase()
                    if (contentType.contains("audio") || contentType.contains("mpeg") || contentType.contains("ogg") || contentType.contains("aac") || contentType.contains("flac") || contentType.contains("wav")) {
                        connection.disconnect()
                        return@withContext currentUrl
                    }

                    // Safely read up to 128KB of text to resolve playlists/RSS XML without reading large binary audio streams into memory
                    val content = try {
                        val isGzip = connection.contentEncoding?.contains("gzip", ignoreCase = true) == true
                        val inputStream = if (isGzip) java.util.zip.GZIPInputStream(connection.inputStream) else connection.inputStream
                        inputStream.bufferedReader().use { reader ->
                            val charBuffer = CharArray(131072)
                            val readCount = reader.read(charBuffer, 0, charBuffer.size)
                            if (readCount > 0) String(charBuffer, 0, readCount) else ""
                        }
                    } catch (e: Exception) {
                        ""
                    } finally {
                        connection.disconnect()
                    }

                    if (content.isNotBlank()) {
                        // 1. Check for RSS / Podcast enclosure URL (latest episode MP3/AAC)
                        if (content.contains("<rss", ignoreCase = true) || content.contains("<enclosure", ignoreCase = true) || content.contains("<channel", ignoreCase = true)) {
                            val enclosureMatch = Regex("""<enclosure[^>]+url=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(content)
                                ?: Regex("""<media:content[^>]+url=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(content)
                                ?: Regex("""(https?://[^\s"'<>]+\.(?:mp3|m4a|aac|ogg)[^\s"'<>]*)""", RegexOption.IGNORE_CASE).find(content)
                            
                            if (enclosureMatch != null) {
                                val resolvedMediaUrl = enclosureMatch.groupValues[1].trim().replace("&amp;", "&")
                                Log.i(TAG, "Resolved podcast RSS feed $rawUrl to playable audio URL: $resolvedMediaUrl")
                                return@withContext resolvedMediaUrl
                            }
                        }

                        // 2. Check for M3U / PLS playlist
                        if (lower.contains(".pls") || content.contains("[playlist]", ignoreCase = true)) {
                            val match = Regex("""File\d+=(http[s]?://[^\s\r\n]+)""", RegexOption.IGNORE_CASE).find(content)
                            if (match != null) {
                                return@withContext match.groupValues[1].trim()
                            }
                        }
                        val firstHttpLine = content.lines().firstOrNull { line ->
                            val trimmed = line.trim()
                            !trimmed.startsWith("#") && (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true))
                        }
                        if (firstHttpLine != null) {
                            return@withContext firstHttpLine.trim()
                        }
                    }
                    return@withContext currentUrl
                }
                connection.disconnect()
                break
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to resolve playlist URL $rawUrl: ${e.message}")
        }
        return@withContext currentUrl
    }

    private var playbackJob: Job? = null

    fun playStation(station: RadioStation) {
        if (!station.isPodcast) {
            _currentPodcastEpisode.value = null
        }
        if (_failedStationIds.value.contains(station.id)) {
            _currentStation.value = station
            _isLoading.value = true
            _playbackError.value = null
            _streamTitle.value = station.name
            scope.launch(Dispatchers.IO) {
                val healed = attemptStreamHealing(station, station.streamUrl)
                withContext(Dispatchers.Main) {
                    if (healed != null) {
                        Log.i(TAG, "Proactively healed previously failing station '${station.name}' -> ${healed.streamUrl}")
                        _failedStationIds.value = _failedStationIds.value - station.id
                        playStationWithUrl(healed, healed.streamUrl, isFallback = false)
                    } else {
                        playStationWithUrl(station, station.streamUrl, isFallback = false)
                    }
                }
            }
        } else {
            playStationWithUrl(station, station.streamUrl, isFallback = false)
        }
    }

    private var alarmFadeInJob: Job? = null

    fun playStationWithFadeIn(station: RadioStation, fadeInSeconds: Int) {
        alarmFadeInJob?.cancel()
        if (fadeInSeconds <= 0) {
            playStation(station)
            return
        }
        val targetVolume = _volume.value.coerceIn(0.2f, 1.0f)
        playStation(station)
        alarmFadeInJob = scope.launch {
            val steps = (fadeInSeconds * 4).coerceAtLeast(8)
            val stepDelayMs = (fadeInSeconds * 1000L) / steps
            val startVol = (targetVolume * 0.08f).coerceAtLeast(0.05f)
            exoPlayer?.volume = startVol
            for (step in 1..steps) {
                delay(stepDelayMs)
                if (!isActive) return@launch
                val fraction = step.toFloat() / steps.toFloat()
                // Ease-in curve for gentle wake-up
                val eased = fraction * fraction
                val vol = (startVol + (targetVolume - startVol) * eased).coerceIn(0.05f, targetVolume)
                exoPlayer?.volume = vol
            }
            exoPlayer?.volume = targetVolume
        }
    }

    fun playPodcastEpisode(show: RadioStation, episode: com.easeaudio.data.PodcastEpisode) {
        _currentStation.value = show
        _currentPodcastEpisode.value = episode
        _streamTitle.value = episode.title
        // Remove from Up Next queue if this exact episode was already queued
        upNextQueueManager.remove(episode.id)
        val localUri = com.easeaudio.data.PodcastDownloadManager.getInstance(context).getLocalFileUri(episode.id)
        val playbackUrl = localUri ?: episode.audioUrl
        if (localUri != null) {
            Log.i(TAG, "Playing downloaded offline episode '${episode.title}' from $localUri")
        }
        playStationWithUrl(
            station = show.copy(
                imageUrl = episode.artworkUrl.ifBlank { show.imageUrl }
            ),
            targetUrl = playbackUrl,
            isFallback = false,
            initialTitle = episode.title
        )
    }

    fun setPreloadedStation(station: RadioStation) {
        _currentStation.value = station
        _streamTitle.value = station.name
        _playbackError.value = null
        _isLoading.value = false
        _isPlaying.value = false
        _hasActiveSession.value = false
    }

    private fun playStationWithUrl(
        station: RadioStation,
        targetUrl: String,
        isFallback: Boolean,
        forceProgressive: Boolean = false,
        forceHls: Boolean = false,
        initialTitle: String? = null
    ) {
        // Guard: if ExoPlayer was released (e.g. after a release/reinit cycle or rapid config
        // change), the coroutine's exoPlayer?.let{} block below silently does nothing.
        // Reinitialise here on the calling thread so the player is always valid before we launch.
        if (exoPlayer == null) {
            android.util.Log.w(TAG, "ExoPlayer was null when playStation called — reinitialising.")
            setupPlayer()
        }

        // Cancel any pending URL resolution / player prep job to prevent race conditions when switching quickly
        playbackJob?.cancel()
        artworkFetchJob?.cancel()
        
        val displayTitle = initialTitle?.takeIf { it.isNotBlank() } ?: station.name
        _currentStation.value = station
        _failedStationIds.value = _failedStationIds.value - station.id
        _hasActiveSession.value = true
        _playbackError.value = null
        _isLoading.value = true
        _streamTitle.value = displayTitle
        _trackArtworkUrl.value = null
        _currentLyrics.value = null
        isFallbackAttempt = isFallback

        // Stop previous playback so old stream ceases immediately
        exoPlayer?.let { player ->
            try {
                player.stop()
                player.clearMediaItems()
            } catch (e: Exception) {
                Log.w(TAG, "Error stopping previous player: ${e.message}")
            }
        }

        try {
            val intent = Intent(context, RadioPlaybackService::class.java)
            context.startService(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start RadioPlaybackService — playback may still work via ExoPlayer directly", e)
        }

        playbackJob = scope.launch {
            val isLocalFile = targetUrl.startsWith("file://", ignoreCase = true)
            val resolvedUrl = if (isLocalFile) targetUrl else resolveDirectStreamUrl(targetUrl, station)
            exoPlayer?.let { player ->
                val artworkUri = if (station.imageUrl.isNotBlank()) {
                    try { Uri.parse(station.imageUrl) } catch (_: Exception) { null }
                } else null

                val mediaMetadata = MediaMetadata.Builder()
                    .setTitle(displayTitle)
                    .setArtist(if (station.isPodcast) station.name else station.genre)
                    .setSubtitle(if (station.isPodcast) "Podcast" else station.country)
                    .setArtworkUri(artworkUri)
                    .setIsPlayable(true)
                    .build()

                val parsedUri = try { Uri.parse(resolvedUrl) } catch (_: Exception) { null }
                val urlPath = parsedUri?.path ?: ""
                val isHlsDetected = !isLocalFile && (
                        resolvedUrl.contains(".m3u8", ignoreCase = true) ||
                        urlPath.endsWith("/hls", ignoreCase = true) ||
                        urlPath.contains("/hls/", ignoreCase = true) ||
                        urlPath.contains("/zhls/", ignoreCase = true)
                )

                val isHlsStream = if (isLocalFile || forceProgressive) false else if (forceHls) true else isHlsDetected
                isCurrentAttemptHls = isHlsStream
                isCurrentAttemptForcedProgressive = forceProgressive

                val mediaItemBuilder = MediaItem.Builder()
                    .setMediaId(station.id)
                    .setUri(resolvedUrl)
                    .setMediaMetadata(mediaMetadata)

                if (isHlsStream) {
                    mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
                }

                val mediaItem = mediaItemBuilder.build()

                val mediaSource: MediaSource = when {
                    isLocalFile -> ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context.applicationContext)).createMediaSource(mediaItem)
                    isHlsStream -> hlsMediaSourceFactory?.createMediaSource(mediaItem)
                        ?: HlsMediaSource.Factory(DefaultDataSource.Factory(context.applicationContext)).createMediaSource(mediaItem)
                    else -> progressiveMediaSourceFactory?.createMediaSource(mediaItem)
                        ?: ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context.applicationContext)).createMediaSource(mediaItem)
                }

                val sourceTypeStr = when {
                    isLocalFile -> "Local Offline File"
                    isHlsStream -> "HLS (.m3u8)"
                    else -> "Progressive (Sniffed)"
                }

                val logMsg = "Media3 setMediaSource -> Station: '${station.name}' [ID: ${station.id}], SourceType: $sourceTypeStr, Resolved URI: '$resolvedUrl' (IsFallback: $isFallback, ForceProg: $forceProgressive, ForceHls: $forceHls), Target URL: '$targetUrl', MetadataTitle: '${mediaMetadata.title}'"
                Log.i(TAG, logMsg)
                appendToDebugLog(logMsg)

                player.setMediaSource(mediaSource)
                player.prepare()
                if (station.isPodcast) {
                    val progressKey = _currentPodcastEpisode.value?.id?.takeIf { it.isNotBlank() }
                        ?: station.streamUrl.ifBlank { station.id }
                    val progress = com.easeaudio.data.PodcastProgressManager.getProgress(context, progressKey)
                    val isFinished = com.easeaudio.data.PodcastProgressManager.isFinished(context, progressKey)
                    if (!isFinished && progress != null && progress.positionMs > 3000L) {
                        player.seekTo(progress.positionMs)
                        _currentPosition.value = progress.positionMs
                        Log.i(TAG, "Resumed podcast '$displayTitle' at position ${progress.positionMs / 1000}s")
                    }
                }
                player.play()
            }
        }
    }

    fun togglePlayPause() {
        if (exoPlayer == null) {
            setupPlayer()
        }
        exoPlayer?.let { player ->
            if (player.isPlaying) {
                player.pause()
            } else {
                val current = _currentStation.value
                if (current != null && (player.playbackState == Player.STATE_IDLE ||
                            player.playbackState == Player.STATE_ENDED ||
                            player.mediaItemCount == 0 ||
                            player.currentMediaItem == null ||
                            _playbackError.value != null)
                ) {
                    playStation(current)
                } else if (current == null) {
                    val fallback = currentStationList.firstOrNull() ?: knownStations.values.firstOrNull()
                    fallback?.let { playStation(it) }
                } else {
                    try {
                        val intent = Intent(context, RadioPlaybackService::class.java)
                        context.startService(intent)
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to start RadioPlaybackService on resume", e)
                    }
                    player.play()
                }
            }
        }
    }

    fun stopPlayer() {
        exoPlayer?.let { player ->
            try {
                player.stop()
                player.clearMediaItems()
            } catch (e: Exception) {
                Log.w(TAG, "Error stopping ExoPlayer: ${e.message}")
            }
        }
        _isPlaying.value = false
        _isLoading.value = false
    }

    fun retryCurrentStation() {
        _currentStation.value?.let { playStation(it) }
    }

    fun playNextStation(stationList: List<RadioStation> = emptyList()) {
        val list = when {
            stationList.isNotEmpty() -> stationList
            currentStationList.isNotEmpty() -> currentStationList
            knownStations.isNotEmpty() -> knownStations.values.toList()
            else -> CuratedStationsService.getCachedStations()
        }
        if (list.isEmpty()) return
        val current = _currentStation.value ?: return playStation(list.first())
        val currentIndex = list.indexOfFirst { it.id == current.id }
        val nextIndex = if (currentIndex >= 0 && currentIndex < list.size - 1) currentIndex + 1 else 0
        playStation(list[nextIndex])
    }

    fun playPreviousStation(stationList: List<RadioStation> = emptyList()) {
        val list = when {
            stationList.isNotEmpty() -> stationList
            currentStationList.isNotEmpty() -> currentStationList
            knownStations.isNotEmpty() -> knownStations.values.toList()
            else -> CuratedStationsService.getCachedStations()
        }
        if (list.isEmpty()) return
        val current = _currentStation.value ?: return playStation(list.last())
        val currentIndex = list.indexOfFirst { it.id == current.id }
        val prevIndex = if (currentIndex > 0) currentIndex - 1 else list.size - 1
        playStation(list[prevIndex])
    }

    fun seekRelative(offsetMs: Long) {
        exoPlayer?.let { player ->
            val durationMs = player.duration.takeIf { it > 0L } ?: 0L
            val targetPos = com.easeaudio.data.PodcastAudioLogic.computeSeekTarget(
                currentMs = player.currentPosition,
                deltaMs = offsetMs,
                durationMs = durationMs
            )
            player.seekTo(targetPos)
            _currentPosition.value = targetPos
        }
    }

    fun setVolume(newVolume: Float) {
        val comfortManager = com.easeaudio.data.AudioComfortManager.getInstance(context)
        val maxCap = if (comfortManager.isVolumeSafetyEnabled.value) {
            com.easeaudio.data.AudioComfortManager.VOLUME_SAFETY_CAP
        } else {
            1.0f
        }
        _volume.value = newVolume.coerceIn(0.0f, maxCap)
        exoPlayer?.volume = _volume.value
    }

    fun setSleepFadeOutSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 60)
        _sleepFadeOutSeconds.value = clamped
        audioEnginePrefs.edit().putInt("sleep_fade_out_seconds", clamped).apply()
    }

    fun startSleepTimer(minutes: Int) {
        cancelSleepTimer()
        _sleepTimerMinutesRemaining.value = minutes

        sleepTimerJob = scope.launch {
            var remainingSeconds = minutes * 60
            val fadeSeconds = _sleepFadeOutSeconds.value.coerceIn(0, remainingSeconds)
            val preFadeSeconds = (remainingSeconds - fadeSeconds).coerceAtLeast(0)

            while (isActive && remainingSeconds > fadeSeconds) {
                delay(1000L)
                remainingSeconds--
                _sleepTimerMinutesRemaining.value = (remainingSeconds + 59) / 60
            }

            // Gentle gradual fade-out across final N seconds
            val player = exoPlayer
            if (player != null && fadeSeconds > 0 && isActive) {
                val steps = fadeSeconds * 5 // 200ms per step for smooth attenuation
                for (step in steps downTo 0) {
                    if (!isActive) break
                    val ratio = step.toFloat() / steps.toFloat()
                    // Quadratic taper sounds natural to human ears
                    player.volume = (_volume.value * (ratio * ratio)).coerceIn(0f, 1f)
                    if (step % 5 == 0) {
                        val remSec = step / 5
                        _sleepTimerMinutesRemaining.value = if (remSec > 0) 1 else null
                    }
                    delay(200L)
                }
            } else if (preFadeSeconds > 0 && fadeSeconds == 0) {
                // Instant stop when fade-out is disabled
            }

            if (isActive) {
                player?.pause()
                player?.volume = _volume.value
                _sleepTimerMinutesRemaining.value = null
            }
        }
    }

    private var equalizer: android.media.audiofx.Equalizer? = null
    private var currentEqPreset: String = audioEnginePrefs.getString("active_eq_preset", "Balanced") ?: "Balanced"

    fun setEqPreset(presetName: String) {
        currentEqPreset = presetName
        _activeEqPresetState.value = presetName
        parametricEqProcessor.setPreset(presetName)
        val updatedBands = parametricEqProcessor.getBandGains()
        _eqBandGains.value = updatedBands
        saveEqState(presetName, updatedBands)
        applyEqPreset(presetName)
    }

    fun setEqBandGain(bandIndex: Int, gainDb: Float) {
        currentEqPreset = "Custom"
        _activeEqPresetState.value = "Custom"
        parametricEqProcessor.setBandGain(bandIndex, gainDb)
        val updatedBands = parametricEqProcessor.getBandGains()
        _eqBandGains.value = updatedBands
        saveEqState("Custom", updatedBands)
        applyCustomBandsToHardware(updatedBands)
    }

    fun setCustomEqBands(gainsDb: List<Float>) {
        currentEqPreset = "Custom"
        _activeEqPresetState.value = "Custom"
        parametricEqProcessor.setCustomBands(gainsDb)
        val updatedBands = parametricEqProcessor.getBandGains()
        _eqBandGains.value = updatedBands
        saveEqState("Custom", updatedBands)
        applyCustomBandsToHardware(updatedBands)
    }

    fun resetCustomEq() {
        setEqPreset("Balanced")
    }

    private var audioVisualizer: android.media.audiofx.Visualizer? = null
    private var lastVisualizerUpdateTime: Long = 0L
    private var isBatterySaverMode = false

    fun setBatterySaverMode(enabled: Boolean) {
        isBatterySaverMode = enabled
        if (enabled) {
            Log.i(TAG, "Battery Saver Mode enabled: Throttling polling and background updates")
        }
    }

    fun refreshStreamMetadata() {
        try {
            exoPlayer?.mediaMetadata?.let { mediaMetadata ->
                val title = mediaMetadata.title?.toString()
                val artist = mediaMetadata.artist?.toString()
                if (!title.isNullOrBlank() || !artist.isNullOrBlank()) {
                    _streamTitle.value = when {
                        !title.isNullOrBlank() && !artist.isNullOrBlank() -> "$artist - $title"
                        !title.isNullOrBlank() -> title
                        else -> artist ?: ""
                    }
                }
            }
            _currentStation.value?.let { station ->
                if (_streamTitle.value.isNullOrBlank() || _streamTitle.value == context.getString(R.string.live_audio_stream)) {
                    _streamTitle.value = station.name
                }
            }
            Log.d(TAG, "Refreshed current stream metadata: ${_streamTitle.value}")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to refresh stream metadata: ${e.message}")
        }
    }

    fun updateMediaSessionMetadata(stationName: String, trackTitle: String, genre: String = "", artworkUri: Uri? = null) {
        try {
            val displayTitle = if (trackTitle.isNotBlank()) trackTitle else stationName
            val displayArtist = if (trackTitle.isNotBlank()) stationName else genre.ifBlank { "NeoTune Radio" }

            val metadata = MediaMetadata.Builder()
                .setTitle(displayTitle)
                .setArtist(displayArtist)
                .setAlbumTitle(stationName)
                .setDisplayTitle(displayTitle)
                .setSubtitle(displayArtist)
                .setGenre(genre)
                .setArtworkUri(artworkUri)
                .build()

            exoPlayer?.let { player ->
                val currentItem = player.currentMediaItem
                if (currentItem != null) {
                    val newItem = currentItem.buildUpon().setMediaMetadata(metadata).build()
                    player.replaceMediaItem(player.currentMediaItemIndex, newItem)
                }
            }
            Log.d(TAG, "Updated Bluetooth/MediaSession Metadata: $displayTitle ($displayArtist)")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update MediaSession metadata: ${e.message}")
        }
    }

    @OptIn(UnstableApi::class)
    private fun initVisualizer(audioSessionId: Int) {
        try {
            if (audioSessionId == C.AUDIO_SESSION_ID_UNSET) return
            audioVisualizer?.release()
            audioVisualizer = android.media.audiofx.Visualizer(audioSessionId).apply {
                val ranges = android.media.audiofx.Visualizer.getCaptureSizeRange()
                captureSize = 128.coerceIn(ranges[0], ranges[1])
                setDataCaptureListener(
                    object : android.media.audiofx.Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(
                            visualizer: android.media.audiofx.Visualizer?,
                            waveform: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (waveform != null && _isPlaying.value) {
                                processWaveformData(waveform)
                            }
                        }

                        override fun onFftDataCapture(
                            visualizer: android.media.audiofx.Visualizer?,
                            fft: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (fft != null && _isPlaying.value) {
                                processFftData(fft)
                            }
                        }
                    },
                    android.media.audiofx.Visualizer.getMaxCaptureRate() / 2,
                    true,
                    true
                )
                enabled = true
            }
            Log.d(TAG, "Audio Visualizer initialized for audioSessionId=$audioSessionId")
        } catch (e: Exception) {
            Log.w(TAG, "Audio Visualizer not supported or lacking permission: ${e.message}")
            audioVisualizer = null
        }
    }

    private fun processFftData(fft: ByteArray) {
        if (fft.isEmpty() || !_isPlaying.value) return
        val numBands = 16
        val numBins = (fft.size / 2).coerceAtLeast(1)
        val magnitudes = FloatArray(numBins)
        for (k in 1 until numBins) {
            val r = fft[2 * k].toFloat()
            val i = fft[2 * k + 1].toFloat()
            magnitudes[k] = kotlin.math.hypot(r, i)
        }

        val binsPerBand = ((numBins - 1) / numBands).coerceAtLeast(1)
        val volFactor = _volume.value.coerceIn(0.2f, 1.0f)
        val currentAmps = _waveAmplitudes.value

        val newAmplitudes = List(numBands) { band ->
            var sum = 0f
            val startBin = 1 + band * binsPerBand
            val endBin = (startBin + binsPerBand).coerceAtMost(numBins)
            var count = 0
            for (k in startBin until endBin) {
                sum += magnitudes[k]
                count++
            }
            val avgMag = if (count > 0) sum / count else 0f
            val target = ((avgMag / 48f) * volFactor).coerceIn(0.08f, 1.0f)
            val prev = currentAmps.getOrElse(band) { 0.15f }
            val smoothed = if (target > prev) prev + (target - prev) * 0.65f else prev + (target - prev) * 0.3f
            smoothed.coerceIn(0.08f, 1.0f)
        }

        _waveAmplitudes.value = newAmplitudes
        lastVisualizerUpdateTime = System.currentTimeMillis()
    }

    private fun processWaveformData(waveform: ByteArray) {
        if (waveform.isEmpty() || !_isPlaying.value) return
        val numBands = 16
        val chunkSize = (waveform.size / numBands).coerceAtLeast(1)
        val volFactor = _volume.value.coerceIn(0.2f, 1.0f)
        val currentAmps = _waveAmplitudes.value

        val newAmplitudes = List(numBands) { i ->
            var sum = 0f
            val start = i * chunkSize
            val end = (start + chunkSize).coerceAtMost(waveform.size)
            for (j in start until end) {
                val sample = waveform[j].toInt() and 0xFF
                sum += kotlin.math.abs(sample - 128)
            }
            val count = (end - start).coerceAtLeast(1)
            val avg = sum / count
            val target = ((avg / 64f) * volFactor).coerceIn(0.08f, 1.0f)
            val prev = currentAmps.getOrElse(i) { 0.15f }
            val smoothed = if (target > prev) prev + (target - prev) * 0.65f else prev + (target - prev) * 0.3f
            smoothed.coerceIn(0.08f, 1.0f)
        }

        _waveAmplitudes.value = newAmplitudes
        lastVisualizerUpdateTime = System.currentTimeMillis()
    }

    private var loudnessEnhancer: android.media.audiofx.LoudnessEnhancer? = null
    private val _isAudioBoosterEnabled = MutableStateFlow(true)
    val isAudioBoosterEnabled: StateFlow<Boolean> = _isAudioBoosterEnabled.asStateFlow()

    private fun syncLoudnessEnhancer() {
        val voiceBoost = audioComfortManager.isVoiceBoostEnabled.value
        val booster = _isAudioBoosterEnabled.value
        val shouldEnable = booster || voiceBoost
        val targetGainMb = when {
            voiceBoost && booster -> 900 // +9dB combined vocal & loudness lift
            voiceBoost -> 750            // +7.5dB vocal clarity boost
            else -> 600                  // +6dB standard stream normalizer
        }
        try {
            loudnessEnhancer?.apply {
                setTargetGain(targetGainMb)
                enabled = shouldEnable
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error syncing LoudnessEnhancer: ${e.message}")
        }
    }

    @OptIn(UnstableApi::class)
    private fun initLoudnessEnhancer(audioSessionId: Int) {
        try {
            if (audioSessionId == C.AUDIO_SESSION_ID_UNSET) return
            loudnessEnhancer?.release()
            loudnessEnhancer = android.media.audiofx.LoudnessEnhancer(audioSessionId)
            syncLoudnessEnhancer()
            Log.d(TAG, "LoudnessEnhancer initialized for audioSessionId=$audioSessionId, booster=${_isAudioBoosterEnabled.value}, voiceBoost=${audioComfortManager.isVoiceBoostEnabled.value}")
        } catch (e: Exception) {
            Log.w(TAG, "LoudnessEnhancer not supported: ${e.message}")
        }
    }

    fun setAudioBoosterEnabled(enabled: Boolean) {
        _isAudioBoosterEnabled.value = enabled
        syncLoudnessEnhancer()
        Log.d(TAG, "Audio booster set to: $enabled")
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        audioComfortManager.setSkipSilenceEnabled(enabled)
        try {
            exoPlayer?.skipSilenceEnabled = enabled
            Log.d(TAG, "Skip silence set to: $enabled")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update skipSilenceEnabled: ${e.message}")
        }
    }

    fun setVoiceBoostEnabled(enabled: Boolean) {
        audioComfortManager.setVoiceBoostEnabled(enabled)
        parametricEqProcessor.setVoiceBoostEnabled(enabled)
        syncLoudnessEnhancer()
        Log.d(TAG, "Voice boost set to: $enabled")
    }

    fun setSkipBackSeconds(seconds: Int) {
        audioComfortManager.setSkipBackSeconds(seconds)
    }

    fun setSkipForwardSeconds(seconds: Int) {
        audioComfortManager.setSkipForwardSeconds(seconds)
    }

    @OptIn(UnstableApi::class)
    private fun initEqualizer(audioSessionId: Int) {
        try {
            if (audioSessionId == C.AUDIO_SESSION_ID_UNSET) return
            equalizer?.release()
            equalizer = android.media.audiofx.Equalizer(0, audioSessionId).apply {
                enabled = true
            }
            applyEqPreset(currentEqPreset)
            Log.d(TAG, "Equalizer initialized for audioSessionId=$audioSessionId")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Equalizer: ${e.message}")
        }
    }

    private fun applyEqPreset(presetName: String) {
        if (presetName == "Custom") {
            applyCustomBandsToHardware(_eqBandGains.value)
            return
        }
        val eq = equalizer ?: return
        try {
            if (!eq.enabled) eq.enabled = true
            val numBands = eq.numberOfBands
            if (numBands == 0.toShort()) return
            val minLevel = eq.bandLevelRange[0]
            val maxLevel = eq.bandLevelRange[1]
            val midLevel = 0.toShort()

            for (i in 0 until numBands) {
                val freq = eq.getCenterFreq(i.toShort()) / 1000
                val targetDb: Short = when (presetName) {
                    "Rock" -> if (freq < 200 || freq > 4000) (maxLevel * 0.7f).toInt().toShort() else if (freq in 400..1200) (minLevel * 0.3f).toInt().toShort() else midLevel
                    "Jazz" -> if (freq < 300) (maxLevel * 0.5f).toInt().toShort() else if (freq in 600..2500) (maxLevel * 0.3f).toInt().toShort() else (maxLevel * 0.2f).toInt().toShort()
                    "Acoustic" -> if (freq in 1000..8000) (maxLevel * 0.5f).toInt().toShort() else midLevel
                    "Bass Boost" -> if (freq < 300) (maxLevel * 0.7f).toInt().toShort() else if (freq > 3000) (minLevel * 0.2f).toInt().toShort() else midLevel
                    "Chill Lounge" -> if (freq < 250 || freq > 4000) (maxLevel * 0.4f).toInt().toShort() else (minLevel * 0.2f).toInt().toShort()
                    "Vocal Focus", "Speech" -> if (freq in 800..3500) (maxLevel * 0.6f).toInt().toShort() else if (freq < 200) (minLevel * 0.5f).toInt().toShort() else midLevel
                    else -> midLevel
                }
                eq.setBandLevel(i.toShort(), targetDb.coerceIn(minLevel, maxLevel))
            }
            Log.d(TAG, "Applied EQ preset $presetName across $numBands bands")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply EQ preset $presetName: ${e.message}")
        }
    }

    private fun applyCustomBandsToHardware(gainsDb: List<Float>) {
        val eq = equalizer ?: return
        try {
            if (!eq.enabled) eq.enabled = true
            val numBands = eq.numberOfBands
            if (numBands == 0.toShort()) return
            val minLevel = eq.bandLevelRange[0]
            val maxLevel = eq.bandLevelRange[1]
            val centerFreqs = arrayOf(80f, 350f, 1200f, 3800f, 9000f)

            for (i in 0 until numBands) {
                val bandFreqHz = eq.getCenterFreq(i.toShort()) / 1000f
                // Nearest band mapping from 5 parametric bands to device hardware bands
                val nearestIdx = centerFreqs.indices.minByOrNull { idx -> kotlin.math.abs(centerFreqs[idx] - bandFreqHz) } ?: 0
                val normalized = (gainsDb.getOrElse(nearestIdx) { 0f } / 12f).coerceIn(-1f, 1f)
                val targetLevel = if (normalized >= 0f) {
                    (normalized * maxLevel).toInt().toShort()
                } else {
                    (-normalized * minLevel).toInt().toShort()
                }
                eq.setBandLevel(i.toShort(), targetLevel.coerceIn(minLevel, maxLevel))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to apply custom EQ bands: ${e.message}")
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        _sleepTimerMinutesRemaining.value = null
        exoPlayer?.volume = _volume.value
    }

    private fun startWaveAnimation() {
        waveAnimationJob?.cancel()
        waveAnimationJob = scope.launch {
            var time = 0.0f
            while (isActive && _isPlaying.value) {
                val now = System.currentTimeMillis()
                if (audioVisualizer != null && (now - lastVisualizerUpdateTime < 1000L)) {
                    // Actual visualizer is active and providing real data, wait
                    delay(500L)
                    continue
                }
                delay(if (isBatterySaverMode) 500L else 120L)
                time += 0.3f
                val volFactor = _volume.value.coerceIn(0.2f, 1.0f)
                val newAmplitudes = List(16) { index ->
                    // Combination of offset sine waves and slight noise creates organic, fluid audio-reactive behavior
                    val wave1 = kotlin.math.sin(time + index * 0.6f) * 0.35f
                    val wave2 = kotlin.math.sin(time * 0.75f - index * 1.1f) * 0.25f
                    val noise = (Random.nextFloat() - 0.5f) * 0.15f
                    val base = 0.45f + wave1 + wave2 + noise
                    (base * volFactor).coerceIn(0.1f, 1.0f)
                }
                _waveAmplitudes.value = newAmplitudes
            }
        }
    }

    private fun stopWaveAnimation() {
        waveAnimationJob?.cancel()
        _waveAmplitudes.value = List(16) { 0.15f }
    }

    private fun startPositionPolling() {
        positionPollingJob?.cancel()
        positionPollingJob = scope.launch {
            var saveCounter = 0
            while (isActive) {
                delay(if (isBatterySaverMode) 3000L else 1000L)
                exoPlayer?.let { p ->
                    val pos = p.currentPosition.coerceAtLeast(0L)
                    _currentPosition.value = pos
                    val dur = p.duration
                    _totalDuration.value = if (dur > 0L) dur else 0L

                    saveCounter++
                    if (saveCounter % 3 == 0) {
                        val current = _currentStation.value
                        if (current != null && current.isPodcast && pos > 0L) {
                            val activeEp = _currentPodcastEpisode.value
                            val progressKey = activeEp?.id?.takeIf { it.isNotBlank() }
                                ?: current.streamUrl.ifBlank { current.id }
                            com.easeaudio.data.PodcastProgressManager.saveProgress(
                                context = context,
                                stationIdOrUrl = progressKey,
                                positionMs = pos,
                                durationMs = dur.coerceAtLeast(activeEp?.durationMs ?: 0L),
                                episodeTitle = activeEp?.title ?: current.name
                            )
                        }
                    }
                    if (saveCounter % 10 == 0) {
                        // Increment listening stats every 10 seconds of active playback
                        com.easeaudio.data.AudioComfortManager.getInstance(context).addListeningTime(10)
                    }
                }
            }
        }
    }

    private fun stopPositionPolling() {
        positionPollingJob?.cancel()
        positionPollingJob = null
    }

    fun seekTo(positionMs: Long) {
        exoPlayer?.seekTo(positionMs.coerceAtLeast(0L))
        _currentPosition.value = positionMs.coerceAtLeast(0L)
    }

    // startForegroundService() removed (bug #3/#5).
    // MediaSessionService (RadioPlaybackService) starts itself when the MediaSession
    // becomes active and manages its own foreground notification via ExoPlayer's
    // DefaultMediaNotificationProvider. Manually calling startService() here bypassed
    // that, creating a foreground-service-without-notification ANR window on API 26+.

    private fun acquireLocks() {
        try {
            wifiLock?.let { lock ->
                if (!lock.isHeld) {
                    lock.acquire()
                    Log.d(TAG, "WifiLock acquired to prevent WiFi sleep")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to acquire WifiLock", e)
        }
    }

    private fun releaseLocks() {
        try {
            wifiLock?.let { lock ->
                if (lock.isHeld) {
                    lock.release()
                    Log.d(TAG, "WifiLock released")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to release WifiLock", e)
        }
    }

    fun release() {
        releaseLocks()
        stopWaveAnimation()
        stopPositionPolling()
        artworkFetchJob?.cancel()
        sleepTimerJob?.cancel()
        silentCheckJob?.cancel()
        networkQualityManager.unregisterNetworkCallback()
        // BUG-3 fix: null exoPlayer BEFORE cancelling the scope so that any coroutine
        // woken up from a delay() inside the scope sees null and exits gracefully,
        // rather than crashing with a NullPointerException on a released ExoPlayer.
        exoPlayer?.release()
        exoPlayer = null
        scope.cancel()
        loudnessEnhancer?.release()
        loudnessEnhancer = null
        audioVisualizer?.release()
        audioVisualizer = null
        equalizer?.release()
        equalizer = null
        mediaSession?.release()
        mediaSession = null
        sharedMediaSession = null
        wifiLock = null
        synchronized(RadioPlayerManager::class.java) {
            instance = null
        }
    }


    private fun startSilentChecking() {
        silentCheckJob?.cancel()
        silentCheckJob = scope.launch(Dispatchers.Default) {
            val baseIntervalMs = 30_000L // 30 seconds base
            val maxIntervalMs = 15 * 60 * 1000L // 15 minutes max
            val checkIntervalMs = 15_000L // check every 15 seconds
            
            while (isActive) {
                delay(checkIntervalMs)
                
                // 1. Weak/No internet check protection: skip if completely offline
                if (!networkStatus.value.isConnected) {
                    Log.d(TAG, "No internet connection. Skipping silent checking.")
                    continue
                }
                
                val failedIds = _failedStationIds.value
                if (failedIds.isEmpty()) continue
                
                val currentTime = System.currentTimeMillis()
                val idsToVerify = failedIds.filter { id ->
                    currentTime >= (nextCheckTime[id] ?: 0L)
                }
                
                if (idsToVerify.isEmpty()) continue
                
                // 2. Handle many failed stations safely: limit to a maximum batch of 3 per check
                // and stagger with a 1-second delay between checks to avoid congestion.
                val batchToVerify = idsToVerify.take(3)
                
                for (stationId in batchToVerify) {
                    if (!isActive) break
                    
                    val station = currentStationList.find { it.id == stationId } ?: knownStations[stationId] ?: continue
                    
                    Log.d(TAG, "Starting silent connectivity check for station: ${station.name}")
                    val isCurrentFailingStation = (stationId == _currentStation.value?.id && _playbackError.value != null)
                    val isReachable = if (isCurrentFailingStation) false else checkStreamUrlReachable(station.streamUrl)
                    
                    if (isReachable) {
                        Log.i(TAG, "Station ${station.name} is now reachable silently. Removing from failed set.")
                        withContext(Dispatchers.Main) {
                            _failedStationIds.value = _failedStationIds.value - stationId
                            stationFailureCounts.remove(stationId)
                            nextCheckTime.remove(stationId)
                        }
                    } else {
                        val currentFailureCount = (stationFailureCounts[stationId] ?: 0) + 1
                        stationFailureCounts[stationId] = currentFailureCount
                        
                        val multiplier = Math.min(10, 1 shl (currentFailureCount - 1))
                        val interval = Math.min(maxIntervalMs, baseIntervalMs * multiplier)
                        nextCheckTime[stationId] = currentTime + interval
                        Log.d(TAG, "Station ${station.name} still failing (count: $currentFailureCount). Next check in ${interval / 1000}s.")
                    }
                    
                    // Small delay between checks in the batch
                    delay(1000L)
                }
            }
        }
    }

    /**
     * Bug #4: The previous implementation used GET, which causes the server to start
     * streaming the audio body. For radio streams (infinite body), this hangs until the
     * readTimeout fires on every single check — effectively always waiting 3 seconds.
     *
     * Fix: Try HEAD first (no body transferred). Fall back to GET with a tiny readTimeout
     * for servers that reject HEAD (some ICY/Shoutcast servers return 400/405 for HEAD).
     */
    private suspend fun checkStreamUrlReachable(urlStr: String): Boolean = withContext(Dispatchers.IO) {
        fun tryMethod(method: String): Int? {
            var connection: java.net.HttpURLConnection? = null
            return try {
                var currentUrl = urlStr
                var code: Int? = null
                for (hop in 0 until 3) {
                    val url = java.net.URL(currentUrl)
                    connection = (url.openConnection() as java.net.HttpURLConnection).apply {
                        (this as? javax.net.ssl.HttpsURLConnection)?.apply {
                            sslSocketFactory = com.easeaudio.util.NetworkSecurityHelper.sslSocketFactory
                            hostnameVerifier = com.easeaudio.util.NetworkSecurityHelper.hostnameVerifier
                        }
                    }
                    connection.requestMethod = method
                    connection.connectTimeout = 6000
                    connection.readTimeout = if (method == "HEAD") 6000 else 2000
                    connection.instanceFollowRedirects = true
                    connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 NeoTune/1.0")
                    connection.setRequestProperty("Accept", "*/*")
                    
                    val responseCode = connection.responseCode
                    if (responseCode in 300..399) {
                        val location = connection.getHeaderField("Location")
                        connection.disconnect()
                        if (!location.isNullOrBlank()) {
                            currentUrl = location
                            continue
                        }
                    }
                    code = responseCode
                    break
                }
                code
            } catch (e: Exception) {
                Log.d(TAG, "Silent check [$method] failed for $urlStr: ${e.message}")
                null
            } finally {
                connection?.disconnect()
            }
        }

        val headCode = tryMethod("HEAD")
        return@withContext when {
            headCode != null && headCode in 200..399 -> true
            // Server rejected HEAD (400/403/405) — fall back to GET with minimal read
            headCode == null || headCode == 400 || headCode == 403 || headCode == 405 -> {
                val getCode = tryMethod("GET")
                getCode != null && getCode in 200..399
            }
            else -> false
        }
    }
}
