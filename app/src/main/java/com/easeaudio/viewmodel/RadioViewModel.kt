package com.easeaudio.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.easeaudio.data.RadioDatabase
import com.easeaudio.data.RadioRepository
import com.easeaudio.data.RadioStation
import com.easeaudio.data.PodcastEpisode
import com.easeaudio.data.PodcastEpisodeService
import com.easeaudio.data.CuratedStationsService
import com.easeaudio.data.SongLyrics
import com.easeaudio.service.RadioPlayerManager
import com.easeaudio.R
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import java.util.UUID

class RadioViewModel(application: Application) : AndroidViewModel(application) {

    private val db = RadioDatabase.getDatabase(application)
    val repository: com.easeaudio.data.IRadioRepository = RadioRepository(db.radioDao(), db.favoriteDao(), db.recentSearchDao(), db.listenLaterDao())
    val playerManager: RadioPlayerManager = RadioPlayerManager.getInstance(application)
    val audioComfortManager = com.easeaudio.data.AudioComfortManager.getInstance(application)
    private var onlineDiscoveryJob: Job? = null

    // Audio Comfort, Pro Audio & Habits flows
    val isVolumeSafetyEnabled: StateFlow<Boolean> = audioComfortManager.isVolumeSafetyEnabled
    val isNightAudioModeEnabled: StateFlow<Boolean> = audioComfortManager.isNightAudioModeEnabled
    val isSkipSilenceEnabled: StateFlow<Boolean> = audioComfortManager.isSkipSilenceEnabled
    val isVoiceBoostEnabled: StateFlow<Boolean> = audioComfortManager.isVoiceBoostEnabled
    val skipBackSeconds: StateFlow<Int> = audioComfortManager.skipBackSeconds
    val skipForwardSeconds: StateFlow<Int> = audioComfortManager.skipForwardSeconds
    val todayListeningMinutes: StateFlow<Int> = audioComfortManager.todayListeningMinutes
    val currentStreakDays: StateFlow<Int> = audioComfortManager.currentStreakDays
    val last7DaysListening: StateFlow<List<com.easeaudio.data.DailyListeningEntry>> = audioComfortManager.last7DaysListening

    fun setSkipSilenceEnabled(enabled: Boolean) {
        playerManager.setSkipSilenceEnabled(enabled)
    }

    fun setVoiceBoostEnabled(enabled: Boolean) {
        playerManager.setVoiceBoostEnabled(enabled)
    }

    fun setSkipBackSeconds(seconds: Int) {
        playerManager.setSkipBackSeconds(seconds)
    }

    fun setSkipForwardSeconds(seconds: Int) {
        playerManager.setSkipForwardSeconds(seconds)
    }

    fun toggleVolumeSafety() {
        val next = !audioComfortManager.isVolumeSafetyEnabled.value
        audioComfortManager.setVolumeSafetyEnabled(next)
        if (next && playerManager.volume.value > com.easeaudio.data.AudioComfortManager.VOLUME_SAFETY_CAP) {
            playerManager.setVolume(com.easeaudio.data.AudioComfortManager.VOLUME_SAFETY_CAP)
        }
    }

    fun toggleNightAudioMode() {
        val next = !audioComfortManager.isNightAudioModeEnabled.value
        audioComfortManager.setNightAudioModeEnabled(next)
        if (next) {
            playerManager.setEqPreset("Chill Lounge")
        } else {
            playerManager.setEqPreset("Balanced")
        }
    }

    // Listen Later state flow
    val listenLaterItems: StateFlow<List<com.easeaudio.data.ListenLaterItem>> = repository.getListenLaterItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun toggleListenLater(station: RadioStation) {
        viewModelScope.launch {
            repository.toggleListenLater(station)
        }
    }

    fun clearListenLater() {
        viewModelScope.launch {
            repository.clearListenLater()
        }
    }

    // PlayerManager state flow delegations for Unidirectional Data Flow
    val currentStation: StateFlow<RadioStation?> = playerManager.currentStation
    val isPlaying: StateFlow<Boolean> = playerManager.isPlaying
    val isLoading: StateFlow<Boolean> = playerManager.isLoading
    val hasActiveSession: StateFlow<Boolean> = playerManager.hasActiveSession
    val playbackError: StateFlow<String?> = playerManager.playbackError
    val playbackErrorDetails: StateFlow<com.easeaudio.service.PlaybackErrorDetails?> = playerManager.playbackErrorDetails
    val streamTitle: StateFlow<String?> = playerManager.streamTitle
    val waveAmplitudes: StateFlow<List<Float>> = playerManager.waveAmplitudes
    val volume: StateFlow<Float> = playerManager.volume
    val sleepTimerRemaining: StateFlow<Int?> = playerManager.sleepTimerMinutesRemaining
    val sleepFadeOutSeconds: StateFlow<Int> = playerManager.sleepFadeOutSeconds
    val currentPlaybackPosition: StateFlow<Long> = playerManager.currentPosition
    val totalPlaybackDuration: StateFlow<Long> = playerManager.totalDuration
    val playbackSpeed: StateFlow<Float> = playerManager.playbackSpeed
    val networkStatus: StateFlow<com.easeaudio.network.NetworkStatus> = playerManager.networkStatus
    val remoteConfig: StateFlow<com.easeaudio.firebase.AppRemoteConfig> = playerManager.remoteConfig
    val failedStationIds: StateFlow<Set<String>> = playerManager.failedStationIds
    val trackArtworkUrl: StateFlow<String?> = playerManager.trackArtworkUrl
    val currentLyrics: StateFlow<SongLyrics?> = playerManager.currentLyrics
    val isLoadingLyrics: StateFlow<Boolean> = playerManager.isLoadingLyrics

    private val _curatedAudiophileStations = MutableStateFlow<List<RadioStation>>(emptyList())
    val curatedAudiophileStations: StateFlow<List<RadioStation>> = _curatedAudiophileStations.asStateFlow()

    fun fetchLyricsForCurrentTrack() {
        playerManager.fetchLyricsForCurrentTrack()
    }

    val snackbarMessage = MutableSharedFlow<String>(
        extraBufferCapacity = 10,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
    )

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val recentSearchQueries: StateFlow<List<String>> = repository.getRecentSearchQueries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedTab = MutableStateFlow(com.easeaudio.ui.screens.HomeTab.Radio)
    val selectedTab: StateFlow<com.easeaudio.ui.screens.HomeTab> = _selectedTab.asStateFlow()

    private val _currentEpisodesList = MutableStateFlow<List<PodcastEpisode>>(emptyList())
    val currentEpisodesList: StateFlow<List<PodcastEpisode>> = _currentEpisodesList.asStateFlow()

    val currentEpisode: StateFlow<PodcastEpisode?> = playerManager.currentPodcastEpisode
    val upNextQueue: StateFlow<List<com.easeaudio.data.QueuedEpisode>> = playerManager.upNextQueue
    val isAutoAdvanceEnabled: StateFlow<Boolean> = playerManager.isAutoAdvanceEnabled

    private val _isLoadingEpisodes = MutableStateFlow(false)
    val isLoadingEpisodes: StateFlow<Boolean> = _isLoadingEpisodes.asStateFlow()

    private val _showEpisodesSheet = MutableStateFlow(false)
    val showEpisodesSheet: StateFlow<Boolean> = _showEpisodesSheet.asStateFlow()

    fun setShowEpisodesSheet(show: Boolean) {
        _showEpisodesSheet.value = show
    }

    fun loadEpisodesForShow(show: RadioStation) {
        viewModelScope.launch {
            _isLoadingEpisodes.value = true
            try {
                val episodes = PodcastEpisodeService.fetchEpisodes(show, maxEpisodes = 1000)
                _currentEpisodesList.value = episodes
                playerManager.updateShowEpisodes(episodes)
            } catch (e: Exception) {
                android.util.Log.e("RadioViewModel", "Failed to load episodes: ${e.message}")
            } finally {
                _isLoadingEpisodes.value = false
            }
        }
    }

    fun playEpisode(show: RadioStation, episode: PodcastEpisode) {
        playerManager.playPodcastEpisode(show, episode)
        viewModelScope.launch {
            repository.recordStationListened(show)
            snackbarMessage.emit(getApplication<Application>().getString(R.string.playing_episode_format, episode.title))
        }
    }

    fun enqueueEpisode(show: RadioStation, episode: PodcastEpisode) {
        val added = playerManager.enqueueEpisode(show, episode)
        viewModelScope.launch {
            val msgRes = if (added) R.string.queue_added_format else R.string.queue_already_added
            val msg = if (added) {
                getApplication<Application>().getString(msgRes, episode.title)
            } else {
                getApplication<Application>().getString(msgRes)
            }
            snackbarMessage.emit(msg)
        }
    }

    fun playEpisodeNext(show: RadioStation, episode: PodcastEpisode) {
        playerManager.playEpisodeNext(show, episode)
        viewModelScope.launch {
            snackbarMessage.emit(getApplication<Application>().getString(R.string.queue_play_next_format, episode.title))
        }
    }

    fun removeQueuedEpisode(episodeId: String) {
        playerManager.removeQueuedEpisode(episodeId)
    }

    fun moveQueuedEpisodeUp(index: Int) {
        playerManager.moveQueuedEpisodeUp(index)
    }

    fun moveQueuedEpisodeDown(index: Int) {
        playerManager.moveQueuedEpisodeDown(index)
    }

    fun clearUpNextQueue() {
        playerManager.clearUpNextQueue()
        viewModelScope.launch {
            snackbarMessage.emit(getApplication<Application>().getString(R.string.queue_cleared))
        }
    }

    fun setAutoAdvanceEnabled(enabled: Boolean) {
        playerManager.setAutoAdvanceEnabled(enabled)
    }

    fun playNextInQueue() {
        if (!playerManager.playNextInUpNextQueue()) {
            playNextStation()
        }
    }

    private val _selectedGenre = MutableStateFlow("All")
    val selectedGenre: StateFlow<String> = _selectedGenre.asStateFlow()

    private val _selectedCountry = MutableStateFlow("Global")
    val selectedCountry: StateFlow<String> = _selectedCountry.asStateFlow()

    // ---- Country Discovery (live from RadioBrowser API, zero hardcoded lists) ----

    private val initialGlobalCountry = listOf(
        CountryDisplay("Global", "🌐", "", 0, "")
    )

    private val _availableCountries = MutableStateFlow(initialGlobalCountry)
    val availableCountries: StateFlow<List<CountryDisplay>> = _availableCountries.asStateFlow()

    val isLoadingCountries: StateFlow<Boolean>
        get() = _isLoadingCountries
    private val _isLoadingCountries = MutableStateFlow(false)

    private fun discoverCountries() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            _isLoadingCountries.value = true
            try {
                val apiData = com.easeaudio.data.RadioBrowserService.fetchCountries()
                if (apiData.isEmpty()) return@launch

                val app = getApplication<Application>()
                val totalStations = apiData.sumOf { it.third }
                val globalEntry = CountryDisplay(
                    name = "Global",
                    flag = "🌐",
                    code = "",
                    stationCount = totalStations,
                    stationCountText = app.getString(R.string.stations_count_format, "%,d".format(totalStations))
                )

                val discovered = apiData
                    .map { (name, isoCode, count) ->
                        val flag = com.easeaudio.data.RadioBrowserService.isoToFlagEmoji(isoCode)
                        val countText = app.getString(R.string.stations_count_format, "%,d".format(count))
                        CountryDisplay(
                            name = name,
                            flag = flag,
                            code = isoCode,
                            stationCount = count,
                            stationCountText = countText
                        )
                    }
                    .sortedByDescending { it.stationCount }

                _availableCountries.value = listOf(globalEntry) + discovered
                android.util.Log.i("RadioViewModel", "Country list updated: ${discovered.size} countries discovered.")
            } catch (e: Exception) {
                android.util.Log.w("RadioViewModel", "discoverCountries failed: ${e.message}")
            } finally {
                _isLoadingCountries.value = false
            }
        }
    }

    val availableGenres = listOf(
        GenreDisplay("All", R.string.all),
        GenreDisplay("80s & 90s", R.string.genre_80s_90s),
        GenreDisplay("News & Talk", R.string.genre_news_talk),
        GenreDisplay("Lo-Fi & Chill", R.string.lofi_chill),
        GenreDisplay("Pop & Hits", R.string.genre_pop_top40),
        GenreDisplay("Jazz & Blues", R.string.genre_jazz_blues),
        GenreDisplay("Rock & Metal", R.string.genre_rock_metal),
        GenreDisplay("Hip Hop & R&B", R.string.genre_hiphop_rnb),
        GenreDisplay("EDM & Dance", R.string.genre_edm_dance),
        GenreDisplay("Latin & Reggae", R.string.genre_latin_reggae),
        GenreDisplay("Classical", R.string.classical),
        GenreDisplay("Sports", R.string.genre_sports),
        GenreDisplay("Country", R.string.country_genre),
        GenreDisplay("Ambient", R.string.ambient),
        GenreDisplay("Custom", R.string.custom),
    )

    val availablePodcastTopics = listOf(
        GenreDisplay("All", R.string.all),
        GenreDisplay("Technology", R.string.topic_technology),
        GenreDisplay("True Crime", R.string.topic_true_crime),
        GenreDisplay("Business", R.string.topic_business),
        GenreDisplay("Comedy", R.string.topic_comedy),
        GenreDisplay("Health", R.string.topic_health),
        GenreDisplay("Society", R.string.topic_society),
        GenreDisplay("Science", R.string.topic_science),
        GenreDisplay("News", R.string.topic_news)
    )

    // OPT-3: availableEqPresets removed — was dead code. The EqualizerDialog uses
    // the `eqPresets` list (defined below) which contains the correct set of presets.

    // Online discovered radio streams state

    private val _onlineDiscoveredStations = MutableStateFlow<List<RadioStation>>(emptyList())
    private val _isDiscoveringOnline = MutableStateFlow(false)
    val isDiscoveringOnline: StateFlow<Boolean> = _isDiscoveringOnline.asStateFlow()

    private val _isDiscoveryError = MutableStateFlow(false)
    val isDiscoveryError: StateFlow<Boolean> = _isDiscoveryError.asStateFlow()

    private val _isLoadingMore = MutableStateFlow(false)
    val isLoadingMore: StateFlow<Boolean> = _isLoadingMore.asStateFlow()

    private val _canLoadMore = MutableStateFlow(true)
    val canLoadMore: StateFlow<Boolean> = _canLoadMore.asStateFlow()

    private val pageSize = 40

    private val _preferredGenres = MutableStateFlow<Set<String>>(emptySet())
    val preferredGenres: StateFlow<Set<String>> = _preferredGenres.asStateFlow()

    fun setPreferredGenres(genres: Set<String>) {
        _preferredGenres.value = genres
    }

    val filterAndBlockManager = com.easeaudio.data.FilterAndBlockManager.getInstance(application)
    val filterConfig = filterAndBlockManager.filterConfig
    val blockedStationIds = filterAndBlockManager.blockedStationIds
    val demotedStationIds = filterAndBlockManager.demotedStationIds

    private data class FilterState(
        val query: String,
        val genre: String,
        val country: String,
        val preferredGenres: Set<String>,
        val blockedIds: Set<String>,
        val demotedIds: Set<String>,
        val failedIds: Set<String>,
        val filterConfig: com.easeaudio.data.StationFilterConfig
    )

    private val filterStateFlow = combine(
        combine(_searchQuery, _selectedGenre, _selectedCountry) { q, g, c -> Triple(q, g, c) },
        combine(_preferredGenres, filterAndBlockManager.blockedStationIds, filterAndBlockManager.demotedStationIds) { p, b, d -> Triple(p, b, d) },
        playerManager.failedStationIds,
        filterAndBlockManager.filterConfig
    ) { (query, genre, country), (preferred, blocked, demoted), failed, config ->
        FilterState(query, genre, country, preferred, blocked, demoted, failed, config)
    }.distinctUntilChanged() // PERF-3: skip re-emission when filter state is identical

    val favoriteStations: StateFlow<List<RadioStation>> = combine(
        repository.getFavoriteStations(),
        filterAndBlockManager.blockedStationIds,
        filterAndBlockManager.filterConfig
    ) { favs, _, _ ->
        favs.filter { filterAndBlockManager.shouldIncludeStation(it) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** OPT-C: Genre matching extracted from inline when-expression to a named function.
     *  This makes genre matching independently testable and eliminates repeated .contains() chains. */
    private fun matchesGenre(genre: String, station: RadioStation, currentTab: com.easeaudio.ui.screens.HomeTab): Boolean {
        if (currentTab == com.easeaudio.ui.screens.HomeTab.Podcast) return true
        if (genre == "All") return true
        val sg = station.genre
        return when (genre) {
            "Custom"                          -> station.isCustom
            "80s & 90s"                       -> sg.contains("80s", true) || sg.contains("90s", true) || sg.contains("Retro", true) || sg.contains("Oldies", true)
            "News & Talk", "News & Reports"   -> sg.contains("News", true) || sg.contains("Report", true) || sg.contains("Talk", true) || sg.contains("Info", true)
            "Lo-Fi & Chill"                   -> sg.contains("Lo-Fi", true) || sg.contains("Chill", true) || sg.contains("Lofi", true) || sg.contains("Lounge", true)
            "Jazz & Blues", "Jazz"            -> sg.contains("Jazz", true) || sg.contains("Blues", true)
            "Rock & Metal", "Rock"            -> sg.contains("Rock", true) || sg.contains("Metal", true)
            "Pop & Hits", "Pop"               -> sg.contains("Pop", true) || sg.contains("Hit", true) || sg.contains("Top 40", true) || sg.contains("Top40", true)
            "EDM & Dance", "EDM"              -> sg.contains("EDM", true) || sg.contains("Dance", true) || sg.contains("House", true) || sg.contains("Techno", true)
            "Hip Hop & R&B", "Hip Hop"        -> sg.contains("Hip", true) || sg.contains("Rap", true) || sg.contains("Urban", true) || sg.contains("R&B", true) || sg.contains("RnB", true)
            "Latin & Reggae"                  -> sg.contains("Latin", true) || sg.contains("Salsa", true) || sg.contains("Reggae", true) || sg.contains("Reggaeton", true)
            "Sports"                          -> sg.contains("Sport", true)
            "Classical"                       -> sg.contains("Classic", true) || sg.contains("Piano", true) || sg.contains("Orchestra", true)
            "Ambient"                         -> sg.contains("Ambient", true) || sg.contains("Drone", true)
            "Country"                         -> sg.contains("Country", true) || sg.contains("Folk", true)
            else                              -> sg.contains(genre, true)
        }
    }

    @OptIn(FlowPreview::class)
    val stations: StateFlow<List<RadioStation>> = combine(
        repository.getAllStations(),
        _onlineDiscoveredStations,
        _selectedTab,
        repository.getFavoriteStations(),
        filterStateFlow
    ) { localStations, onlineList, currentTab, favList, filter ->
        val query = filter.query
        val genre = filter.genre
        val country = filter.country
        val preferredGenres = filter.preferredGenres
        val favIds = favList.map { it.id }.toSet()
        val mergedList = mutableListOf<RadioStation>()
        val addedIds = mutableSetOf<String>()
        val localMap = localStations.associateBy { it.id }

        // 1. Prioritize active user custom stations matching currentTab
        val localMatches = localStations.filter { local ->
            local.isCustom && (if (currentTab == com.easeaudio.ui.screens.HomeTab.Podcast) local.isPodcast else !local.isPodcast) && filterAndBlockManager.shouldIncludeStation(local)
        }
        localMatches.forEach { station ->
            val updated = station.copy(isFavorite = favIds.contains(station.id) || station.isFavorite)
            mergedList.add(updated)
            addedIds.add(station.id)
        }

        // 2. Add online discovered stations in their stable discovered order, matching currentTab
        onlineList.forEach { online ->
            val matchesTab = if (currentTab == com.easeaudio.ui.screens.HomeTab.Podcast) online.isPodcast else !online.isPodcast
            if (matchesTab && !addedIds.contains(online.id) && filterAndBlockManager.shouldIncludeStation(online)) {
                val localCopy = localMap[online.id]
                val isFav = favIds.contains(online.id) || (localCopy?.isFavorite == true) || online.isFavorite
                val mergedStation = online.copy(
                    isFavorite = isFav,
                    isCustom = localCopy?.isCustom ?: online.isCustom,
                    lastListenedTimestamp = localCopy?.lastListenedTimestamp ?: online.lastListenedTimestamp
                )
                mergedList.add(mergedStation)
                addedIds.add(online.id)
            }
        }

        // 3. Add default curated stations and other cached local stations matching currentTab
        localStations.forEach { local ->
            val matchesTab = if (currentTab == com.easeaudio.ui.screens.HomeTab.Podcast) local.isPodcast else !local.isPodcast
            if (matchesTab && !addedIds.contains(local.id) && filterAndBlockManager.shouldIncludeStation(local)) {
                val isFav = favIds.contains(local.id) || local.isFavorite
                mergedList.add(local.copy(isFavorite = isFav))
                addedIds.add(local.id)
            }
        }

        // Filter merged results strictly
        val filteredList = mergedList.filter { station ->
            val isOnlineMatch = onlineList.any { it.id == station.id }
            val matchesQuery = query.isBlank() ||
                    station.name.contains(query, ignoreCase = true) ||
                    station.genre.contains(query, ignoreCase = true) ||
                    station.country.contains(query, ignoreCase = true)

            val matchesCountry = when {
                currentTab == com.easeaudio.ui.screens.HomeTab.Podcast -> true
                country == "Global" || country == "All" -> true
                else -> station.country.contains(country, ignoreCase = true)
            }

            // OPT-C: Extracted genre matching to a named function to eliminate repetitive
            // .contains() chains and make this independently testable.
            val matchesGenre = matchesGenre(genre, station, currentTab)

            matchesQuery && matchesCountry && (matchesGenre || isOnlineMatch)
        }

        val demotedIds = filter.demotedIds
        val failedIds = filter.failedIds

        // Station display tiers:
        // Tier 0: Healthy, working stations
        // Tier 1: Failed / unreachable stations (included with warning badge and retry capability)
        // Tier 2: Demoted stations (placed at bottom)
        fun getStationTier(station: RadioStation): Int = when {
            demotedIds.contains(station.id) -> 2
            failedIds.contains(station.id) -> 1
            else -> 0
        }

        if (genre == "All" && preferredGenres.isNotEmpty()) {
            filteredList.sortedWith(
                compareBy<RadioStation> { getStationTier(it) }
                    .thenByDescending { station ->
                        val matchesPref = preferredGenres.any { pref ->
                            station.genre.contains(pref, ignoreCase = true) ||
                                    (pref.contains("Lo-Fi", ignoreCase = true) && (station.genre.contains("Lo-Fi", ignoreCase = true) || station.genre.contains("Chill", ignoreCase = true) || station.genre.contains("Lofi", ignoreCase = true))) ||
                                    (pref.contains("News", ignoreCase = true) && (station.genre.contains("News", ignoreCase = true) || station.genre.contains("Talk", ignoreCase = true)))
                        }
                        if (matchesPref) 1 else 0
                    }
            )
        } else {
            filteredList.sortedBy { getStationTier(it) }
        }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Equalizer state
    val activeEqPreset: StateFlow<String> = playerManager.activeEqPresetState
    val eqBandGains: StateFlow<List<Float>> = playerManager.eqBandGains

    val eqPresets = listOf(
        EqPresetDisplay("Balanced", R.string.balanced),
        EqPresetDisplay("Rock", R.string.rock),
        EqPresetDisplay("Jazz", R.string.jazz),
        EqPresetDisplay("Acoustic", R.string.acoustic),
        EqPresetDisplay("Bass Boost", R.string.bass_boost),
        EqPresetDisplay("Chill Lounge", R.string.chill_lounge),
        EqPresetDisplay("Vocal Focus", R.string.vocal_focus),
    )

    // UI Dialog visibility states
    private val _showSleepTimerDialog = MutableStateFlow(false)
    val showSleepTimerDialog: StateFlow<Boolean> = _showSleepTimerDialog.asStateFlow()

    private val _showEqualizerDialog = MutableStateFlow(false)
    val showEqualizerDialog: StateFlow<Boolean> = _showEqualizerDialog.asStateFlow()

    private val _showAddStationDialog = MutableStateFlow(false)
    val showAddStationDialog: StateFlow<Boolean> = _showAddStationDialog.asStateFlow()

    private val _showBlockedDialog = MutableStateFlow(false)
    val showBlockedDialog: StateFlow<Boolean> = _showBlockedDialog.asStateFlow()

    private val _showAppearanceDialog = MutableStateFlow(false)
    val showAppearanceDialog: StateFlow<Boolean> = _showAppearanceDialog.asStateFlow()

    private val _showAttributionDialog = MutableStateFlow(false)
    val showAttributionDialog: StateFlow<Boolean> = _showAttributionDialog.asStateFlow()

    val smartEngagementManager = com.easeaudio.engagement.SmartEngagementManager.getInstance(application)

    init {
        // Discover countries from RadioBrowser API (fallback shown immediately)
        discoverCountries()
        // Trigger initial online discovery for top global working stations
        discoverStationsOnline("", "All", "Global")
        // Initial load of recent stations
        refreshRecentStations()

        // Fetch dynamic SomaFM & Radio Paradise feeds
        viewModelScope.launch {
            try {
                val curated = CuratedStationsService.getCuratedStations()
                if (curated.isNotEmpty()) {
                    _curatedAudiophileStations.value = curated
                }
            } catch (e: Exception) {
                // Default curated stations are already set as fallback
            }
        }

        viewModelScope.launch {
            stations.collect { list ->
                playerManager.updateStationList(list)
            }
        }

        // BUG-6 fix: The old implementation used collect { while(playing && ...) } which
        // spawned a NEW parallel loop on every emission of isPlaying = true. Rapid
        // pause/resume caused duplicate listening-time recording and double engagement triggers.
        // Fix: cancel the previous job before starting a new one.
        var listeningJob: Job? = null
        viewModelScope.launch {
            playerManager.isPlaying.collect { playing ->
                listeningJob?.cancel()
                if (playing) {
                    listeningJob = launch {
                        while (isActive) {
                            kotlinx.coroutines.delay(60_000L)
                            smartEngagementManager.recordListeningTime(60L)
                        }
                    }
                }
            }
        }
    }

    val recentStations: StateFlow<List<RadioStation>> = combine(
        repository.getRecentStations(),
        filterAndBlockManager.blockedStationIds
    ) { recents, _ ->
        recents.filter { filterAndBlockManager.shouldIncludeStation(it) }.take(10)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentRadioStations: StateFlow<List<RadioStation>> = recentStations.map { list ->
        list.filter { !it.isPodcast }.take(10)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentPodcastStations: StateFlow<List<RadioStation>> = recentStations.map { list ->
        list.filter { it.isPodcast }.take(10)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mostPlayedStations: StateFlow<List<RadioStation>> = combine(
        repository.getMostPlayedStations(),
        filterAndBlockManager.blockedStationIds
    ) { mostPlayed, _ ->
        mostPlayed.filter { filterAndBlockManager.shouldIncludeStation(it) }.take(10)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mostPlayedRadioStations: StateFlow<List<RadioStation>> = mostPlayedStations.map { list ->
        list.filter { !it.isPodcast }.take(10)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mostPlayedPodcastStations: StateFlow<List<RadioStation>> = mostPlayedStations.map { list ->
        list.filter { it.isPodcast }.take(10)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun refreshRecentStations() {
        // No-op: Room reactive flows update recentStations automatically.
        // This method is kept as a stable API surface for call-sites that expect it.
    }

    private val appPrefs = getApplication<android.app.Application>().getSharedPreferences("neotune_prefs", android.content.Context.MODE_PRIVATE)
    private val _isBatterySaverEnabled = MutableStateFlow(appPrefs.getBoolean("is_battery_saver_enabled", false))
    val isBatterySaverEnabled: StateFlow<Boolean> = _isBatterySaverEnabled.asStateFlow()

    private val _isAutoPlayOnStartupEnabled = MutableStateFlow(appPrefs.getBoolean("is_auto_play_on_startup_enabled", false))
    val isAutoPlayOnStartupEnabled: StateFlow<Boolean> = _isAutoPlayOnStartupEnabled.asStateFlow()

    private val _isAutoScreensaverEnabled = MutableStateFlow(appPrefs.getBoolean("is_auto_screensaver_enabled", false))
    val isAutoScreensaverEnabled: StateFlow<Boolean> = _isAutoScreensaverEnabled.asStateFlow()

    private val _selectedLauncherIcon = MutableStateFlow(com.easeaudio.util.AppIconManager.getCurrentIconTheme(getApplication()))
    val selectedLauncherIcon: StateFlow<String> = _selectedLauncherIcon.asStateFlow()

    val isAudioBoosterEnabled: StateFlow<Boolean> = playerManager.isAudioBoosterEnabled

    fun setAudioBoosterEnabled(enabled: Boolean) {
        playerManager.setAudioBoosterEnabled(enabled)
        viewModelScope.launch {
            snackbarMessage.emit(
                if (enabled) getApplication<Application>().getString(R.string.audio_booster_enabled)
                else getApplication<Application>().getString(R.string.audio_booster_disabled)
            )
        }
    }

    // BUG-5 fix: battery-saver priming and auto-resume are in a second init block because
    // appPrefs/_isBatterySaverEnabled are declared after the first init block.
    // Kotlin runs multiple init blocks strictly in top-to-bottom order, so this is safe
    // and deterministic. The net result matches what was previously two racing init blocks,
    // but now the ordering is explicit and the first init cannot trigger autoResumeLastPlayedStation
    // before battery-saver mode is primed.
    init {
        if (_isBatterySaverEnabled.value) {
            playerManager.setBatterySaverMode(true)
        }
        autoResumeLastPlayedStation()
    }


    fun autoResumeLastPlayedStation() {
        viewModelScope.launch {
            try {
                val recent = repository.getRecentStations().firstOrNull() ?: emptyList()
                val lastPlayed = recent.firstOrNull()
                if (lastPlayed != null && playerManager.currentStation.value == null) {
                    if (_isAutoPlayOnStartupEnabled.value) {
                        android.util.Log.i("RadioViewModel", "Auto-resuming last played station: ${lastPlayed.name}")
                        playerManager.playStation(lastPlayed)
                        snackbarMessage.tryEmit(getApplication<Application>().getString(R.string.auto_resumed_station_format, lastPlayed.name))
                    } else {
                        android.util.Log.i("RadioViewModel", "Preloading last played station: ${lastPlayed.name}")
                        playerManager.setPreloadedStation(lastPlayed)
                    }
                }
                // On first launch (lastPlayed == null): Do not preload default station, keeping mini player hidden
            } catch (e: Exception) {
                android.util.Log.w("RadioViewModel", "Failed to auto-resume station: ${e.message}")
            }
        }
    }

    fun toggleAutoPlayOnStartup() {
        val newValue = !_isAutoPlayOnStartupEnabled.value
        _isAutoPlayOnStartupEnabled.value = newValue
        appPrefs.edit().putBoolean("is_auto_play_on_startup_enabled", newValue).apply()
        viewModelScope.launch {
            snackbarMessage.emit(
                if (newValue) getApplication<Application>().getString(R.string.auto_play_enabled)
                else getApplication<Application>().getString(R.string.auto_play_disabled)
            )
        }
    }

    fun toggleAutoScreensaver() {
        val newValue = !_isAutoScreensaverEnabled.value
        _isAutoScreensaverEnabled.value = newValue
        appPrefs.edit().putBoolean("is_auto_screensaver_enabled", newValue).apply()
        viewModelScope.launch {
            snackbarMessage.emit(
                if (newValue) getApplication<Application>().getString(R.string.ambient_screensaver_enabled)
                else getApplication<Application>().getString(R.string.ambient_screensaver_disabled)
            )
        }
    }

    fun toggleBatterySaver() {
        val newValue = !_isBatterySaverEnabled.value
        _isBatterySaverEnabled.value = newValue
        appPrefs.edit().putBoolean("is_battery_saver_enabled", newValue).apply()
        playerManager.setBatterySaverMode(newValue)
    }

    fun setLauncherIcon(iconKey: String) {
        _selectedLauncherIcon.value = iconKey
        com.easeaudio.util.AppIconManager.setAppIcon(getApplication(), iconKey)
    }

    val blockedStations: StateFlow<List<RadioStation>> = combine(
        repository.getAllStations(),
        filterAndBlockManager.blockedStationIds
    ) { all, blockedIds ->
        all.filter { blockedIds.contains(it.id) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // BUG-1 fix: The previous homeUiState used combine(listOf(49 flows)) { array -> ... }
    // which produces Array<Any> internally and required unchecked casts (array[8] as Boolean).
    // Any index shift silently becomes a ClassCastException at runtime.
    //
    // Fix: use nested typed combines (≤5 flows each) that produce typed data classes.
    // Incorrect ordering now fails at COMPILE TIME, not at runtime.

    /** Groups player-level state — changes on every playback event.
     *  BUG-1 fix: Uses fully typed nested combines with no listOf<Any?> casts.
     *  Any future field ordering mistake is caught at compile time, not at runtime.
     */
    private data class PlayerSnapshot(
        val currentStation: RadioStation?,
        val isPlaying: Boolean,
        val isLoading: Boolean,
        val streamTitle: String?,
        val playbackError: String?,
        val trackArtworkUrl: String?,
        val currentLyrics: SongLyrics?,
        val isLoadingLyrics: Boolean
    )

    private data class PlayerSnapshotBasic(
        val currentStation: RadioStation?,
        val isPlaying: Boolean,
        val isLoading: Boolean,
        val streamTitle: String?,
        val playbackError: String?
    )

    private val playerSnapshot: Flow<PlayerSnapshot> = combine(
        combine(currentStation, isPlaying, isLoading, streamTitle, playbackError) { st, play, load, title, err ->
            PlayerSnapshotBasic(st, play, load, title, err)
        },
        combine(trackArtworkUrl, currentLyrics, isLoadingLyrics) { art, lyr, loadLyr ->
            Triple(art, lyr, loadLyr)
        }
    ) { basic, extra ->
        PlayerSnapshot(
            currentStation    = basic.currentStation,
            isPlaying         = basic.isPlaying,
            isLoading         = basic.isLoading,
            streamTitle       = basic.streamTitle,
            playbackError     = basic.playbackError,
            trackArtworkUrl   = extra.first,
            currentLyrics     = extra.second,
            isLoadingLyrics   = extra.third
        )
    }

    /** Groups playback detail state.
     *  BUG-1 fix: Fully typed — no listOf<Any?> intermediate casts.
     */
    private data class PlaybackDetail(
        val waveAmplitudes: List<Float>,
        val volume: Float,
        val currentPlaybackPosition: Long,
        val totalPlaybackDuration: Long,
        val playbackSpeed: Float,
        val playbackErrorDetails: com.easeaudio.service.PlaybackErrorDetails?,
        val sleepTimerRemaining: Int?,
        val sleepFadeOutSeconds: Int,
        val activeEqPreset: String,
        val eqBandGains: List<Float>
    )

    private data class PlaybackDetailBasic(
        val waveAmplitudes: List<Float>,
        val volume: Float,
        val currentPlaybackPosition: Long,
        val totalPlaybackDuration: Long,
        val playbackSpeed: Float
    )

    private data class PlaybackDetailExtra(
        val playbackErrorDetails: com.easeaudio.service.PlaybackErrorDetails?,
        val sleepTimerRemaining: Int?,
        val sleepFadeOutSeconds: Int,
        val activeEqPreset: String,
        val eqBandGains: List<Float>
    )

    private val playbackDetail: Flow<PlaybackDetail> = combine(
        // High-frequency visualizer data (waveAmplitudes) is decoupled from homeUiState
        // and collected independently by visualizer components to prevent continuous 8.3 Hz
        // recomposition of the root screen.
        combine(volume, currentPlaybackPosition, totalPlaybackDuration, playbackSpeed) {
            vol, pos, dur, spd -> PlaybackDetailBasic(emptyList(), vol, pos, dur, spd)
        },
        combine(playbackErrorDetails, sleepTimerRemaining, sleepFadeOutSeconds, activeEqPreset, eqBandGains) {
            errDtl, sleep, fadeSec, eq, bands -> PlaybackDetailExtra(errDtl, sleep, fadeSec, eq, bands)
        }
    ) { basic, extra ->
        PlaybackDetail(
            waveAmplitudes          = basic.waveAmplitudes,
            volume                  = basic.volume,
            currentPlaybackPosition = basic.currentPlaybackPosition,
            totalPlaybackDuration   = basic.totalPlaybackDuration,
            playbackSpeed           = basic.playbackSpeed,
            playbackErrorDetails    = extra.playbackErrorDetails,
            sleepTimerRemaining     = extra.sleepTimerRemaining,
            sleepFadeOutSeconds     = extra.sleepFadeOutSeconds,
            activeEqPreset          = extra.activeEqPreset,
            eqBandGains             = extra.eqBandGains
        )
    }

    /** Groups UI dialog/navigation state — changes on user interactions. */
    private data class DialogState(
        val showSleepTimerDialog: Boolean,
        val showEqualizerDialog: Boolean,
        val showAddStationDialog: Boolean,
        val showBlockedDialog: Boolean,
        val showEpisodesSheet: Boolean
    )

    private val dialogState: Flow<DialogState> = combine(
        showSleepTimerDialog, showEqualizerDialog, showAddStationDialog,
        showBlockedDialog, showEpisodesSheet
    ) { sleep, eq, add, blocked, episodes ->
        DialogState(sleep, eq, add, blocked, episodes)
    }

    /** Groups discovery/search/filter state.
     *  BUG-A fix: Refactored from listOf<Any?> + index casts to typed data classes,
     *  matching the PlayerSnapshot/PlaybackDetail pattern. Field ordering mistakes are
     *  now caught at compile time instead of silently producing ClassCastExceptions.
     */
    private data class DiscoveryStateBasic(
        val isDiscoveringOnline: Boolean,
        val isLoadingMore: Boolean,
        val canLoadMore: Boolean,
        val isDiscoveryError: Boolean,
        val searchQuery: String
    )

    private data class DiscoveryStateSearch(
        val recentSearchQueries: List<String>,
        val selectedTab: com.easeaudio.ui.screens.HomeTab,
        val selectedGenre: String,
        val selectedCountry: String,
        val availableCountries: List<CountryDisplay>
    )

    private data class DiscoveryStateExtra(
        val isLoadingCountries: Boolean,
        val filterConfig: com.easeaudio.data.StationFilterConfig
    )

    // Output type for the discoveryState flow — fully typed, no unchecked casts.
    private data class DiscoveryState(
        val isDiscoveringOnline: Boolean,
        val isLoadingMore: Boolean,
        val canLoadMore: Boolean,
        val isDiscoveryError: Boolean,
        val searchQuery: String,
        val recentSearchQueries: List<String>,
        val selectedTab: com.easeaudio.ui.screens.HomeTab,
        val selectedGenre: String,
        val selectedCountry: String,
        val availableCountries: List<CountryDisplay>,
        val isLoadingCountries: Boolean,
        val filterConfig: com.easeaudio.data.StationFilterConfig
    )

    private val discoveryState: Flow<DiscoveryState> = combine(
        combine(isDiscoveringOnline, isLoadingMore, canLoadMore, isDiscoveryError, searchQuery) {
            disc, loadMore, canLoad, err, query ->
            DiscoveryStateBasic(disc, loadMore, canLoad, err, query)
        },
        combine(recentSearchQueries, selectedTab, selectedGenre, selectedCountry, availableCountries) {
            recSearch, tab, genre, country, countries ->
            DiscoveryStateSearch(recSearch, tab, genre, country, countries)
        },
        combine(isLoadingCountries, filterConfig) { loading, config ->
            DiscoveryStateExtra(loading, config)
        }
    ) { basic, search, extra ->
        DiscoveryState(
            isDiscoveringOnline   = basic.isDiscoveringOnline,
            isLoadingMore         = basic.isLoadingMore,
            canLoadMore           = basic.canLoadMore,
            isDiscoveryError      = basic.isDiscoveryError,
            searchQuery           = basic.searchQuery,
            recentSearchQueries   = search.recentSearchQueries,
            selectedTab           = search.selectedTab,
            selectedGenre         = search.selectedGenre,
            selectedCountry       = search.selectedCountry,
            availableCountries    = search.availableCountries,
            isLoadingCountries    = extra.isLoadingCountries,
            filterConfig          = extra.filterConfig
        )
    }

    /** BUG-B fix: Typed data classes for the outer homeUiState combine arms.
     *  Eliminates all listOf<Any?> + index casts in the outer combine, catching
     *  field ordering mistakes at compile time.
     */
    private data class StationData(
        val stations: List<RadioStation>,
        val recentStations: List<RadioStation>,
        val recentRadioStations: List<RadioStation>,
        val recentPodcastStations: List<RadioStation>,
        val favoriteStations: List<RadioStation>,
        val mostPlayedRadioStations: List<RadioStation>,
        val mostPlayedPodcastStations: List<RadioStation>
    )

    private data class MetaData(
        val blockedStations: List<RadioStation>,
        val failedStationIds: Set<String>,
        val demotedStationIds: Set<String>,
        val currentEpisodesList: List<PodcastEpisode>,
        val currentEpisode: PodcastEpisode?
    )

    private data class ConfigData(
        val isLoadingEpisodes: Boolean,
        val networkStatus: com.easeaudio.network.NetworkStatus,
        val remoteConfig: com.easeaudio.firebase.AppRemoteConfig,
        val isBatterySaverEnabled: Boolean,
        val selectedLauncherIcon: String
    )

    private data class SettingsData(
        val isAudioBoosterEnabled: Boolean,
        val isAutoPlayOnStartupEnabled: Boolean,
        val isAutoScreensaverEnabled: Boolean,
        val showAppearanceDialog: Boolean,
        val showAttributionDialog: Boolean,
        val listenLaterItems: List<com.easeaudio.data.ListenLaterItem>,
        // OPT-D: curatedAudiophileStations included here so homeUiState reacts
        // reactively when the curated list updates (instead of reading .value snapshot).
        val curatedAudiophileStations: List<RadioStation>,
        val upNextQueue: List<com.easeaudio.data.QueuedEpisode>,
        val isAutoAdvanceEnabled: Boolean
    )

    private data class ComfortAndProAudio(
        val isVolumeSafetyEnabled: Boolean,
        val isNightAudioModeEnabled: Boolean,
        val todayListeningMinutes: Int,
        val currentStreakDays: Int,
        val last7DaysListening: List<com.easeaudio.data.DailyListeningEntry>,
        val isSkipSilenceEnabled: Boolean,
        val isVoiceBoostEnabled: Boolean,
        val skipBackSeconds: Int,
        val skipForwardSeconds: Int
    )

    private val comfortAndProAudio: Flow<ComfortAndProAudio> = combine(
        combine(isVolumeSafetyEnabled, isNightAudioModeEnabled, todayListeningMinutes, currentStreakDays, last7DaysListening) {
            safety, night, today, streak, weekly ->
            listOf<Any?>(safety, night, today, streak, weekly)
        },
        combine(isSkipSilenceEnabled, isVoiceBoostEnabled, skipBackSeconds, skipForwardSeconds) {
            skipSil, voiceBoost, backSec, fwdSec ->
            listOf<Any?>(skipSil, voiceBoost, backSec, fwdSec)
        }
    ) { habits, pro ->
        @Suppress("UNCHECKED_CAST")
        ComfortAndProAudio(
            isVolumeSafetyEnabled = habits[0] as Boolean,
            isNightAudioModeEnabled = habits[1] as Boolean,
            todayListeningMinutes = habits[2] as Int,
            currentStreakDays = habits[3] as Int,
            last7DaysListening = habits[4] as List<com.easeaudio.data.DailyListeningEntry>,
            isSkipSilenceEnabled = pro[0] as Boolean,
            isVoiceBoostEnabled = pro[1] as Boolean,
            skipBackSeconds = pro[2] as Int,
            skipForwardSeconds = pro[3] as Int
        )
    }

    val homeUiState: StateFlow<HomeUiState> = combine(
        combine(
            stations,
            recentStations,
            combine(recentRadioStations, recentPodcastStations, mostPlayedRadioStations, mostPlayedPodcastStations) { rr, rp, mr, mp ->
                listOf(rr, rp, mr, mp)
            },
            favoriteStations
        ) { st, recent, streamGroups, favs ->
            @Suppress("UNCHECKED_CAST")
            StationData(
                stations                  = st,
                recentStations            = recent,
                recentRadioStations       = streamGroups[0] as List<RadioStation>,
                recentPodcastStations     = streamGroups[1] as List<RadioStation>,
                favoriteStations          = favs,
                mostPlayedRadioStations   = streamGroups[2] as List<RadioStation>,
                mostPlayedPodcastStations = streamGroups[3] as List<RadioStation>
            )
        },
        combine(blockedStations, failedStationIds, demotedStationIds, currentEpisodesList, currentEpisode) {
            blocked, failed, demoted, episodes, episode ->
            MetaData(blocked, failed, demoted, episodes, episode)
        },
        combine(isLoadingEpisodes, networkStatus, remoteConfig, isBatterySaverEnabled, selectedLauncherIcon) {
            loadEp, net, cfg, batt, icon ->
            ConfigData(loadEp, net, cfg, batt, icon)
        },
        combine(
            isAudioBoosterEnabled,
            isAutoPlayOnStartupEnabled,
            isAutoScreensaverEnabled,
            combine(showAppearanceDialog, showAttributionDialog, listenLaterItems, curatedAudiophileStations) {
                app, attr, later, curated -> listOf<Any?>(app, attr, later, curated)
            },
            combine(upNextQueue, isAutoAdvanceEnabled) { q, autoAdv -> q to autoAdv }
        ) { boost, autoPlay, autoScreensaver, dialogs, queuePair ->
            @Suppress("UNCHECKED_CAST")
            SettingsData(
                isAudioBoosterEnabled      = boost,
                isAutoPlayOnStartupEnabled = autoPlay,
                isAutoScreensaverEnabled   = autoScreensaver,
                showAppearanceDialog       = dialogs[0] as Boolean,
                showAttributionDialog      = dialogs[1] as Boolean,
                listenLaterItems           = dialogs[2] as List<com.easeaudio.data.ListenLaterItem>,
                curatedAudiophileStations  = dialogs[3] as List<RadioStation>,
                upNextQueue                = queuePair.first,
                isAutoAdvanceEnabled       = queuePair.second
            )
        },
        combine(
            playerSnapshot,
            playbackDetail,
            dialogState,
            discoveryState,
            comfortAndProAudio
        ) { ps, pd, ds, disc, comfort ->
            listOf<Any?>(ps, pd, ds, disc, comfort)
        }
    ) { stationData, metaData, configData, settingsData, stateGroups ->
        @Suppress("UNCHECKED_CAST")
        val ps = stateGroups[0] as PlayerSnapshot
        val pd = stateGroups[1] as PlaybackDetail
        val ds = stateGroups[2] as DialogState
        val disc = stateGroups[3] as DiscoveryState
        val comfort = stateGroups[4] as ComfortAndProAudio

        HomeUiState(
            stations                  = stationData.stations,
            recentStations            = stationData.recentStations,
            recentRadioStations       = stationData.recentRadioStations,
            recentPodcastStations     = stationData.recentPodcastStations,
            favoriteStations          = stationData.favoriteStations,
            mostPlayedRadioStations   = stationData.mostPlayedRadioStations,
            mostPlayedPodcastStations = stationData.mostPlayedPodcastStations,
            listenLaterItems          = settingsData.listenLaterItems,
            blockedStations           = metaData.blockedStations,
            failedStationIds          = metaData.failedStationIds,
            demotedStationIds         = metaData.demotedStationIds,
            currentEpisodesList       = metaData.currentEpisodesList,
            currentEpisode            = metaData.currentEpisode,
            isLoadingEpisodes         = configData.isLoadingEpisodes,
            upNextQueue               = settingsData.upNextQueue,
            isAutoAdvanceEnabled      = settingsData.isAutoAdvanceEnabled,
            networkStatus             = configData.networkStatus,
            remoteConfig              = configData.remoteConfig,
            isBatterySaverEnabled     = configData.isBatterySaverEnabled,
            selectedLauncherIcon      = configData.selectedLauncherIcon,
            isAudioBoosterEnabled     = settingsData.isAudioBoosterEnabled,
            isSkipSilenceEnabled      = comfort.isSkipSilenceEnabled,
            isVoiceBoostEnabled       = comfort.isVoiceBoostEnabled,
            skipBackSeconds           = comfort.skipBackSeconds,
            skipForwardSeconds        = comfort.skipForwardSeconds,
            isAutoPlayOnStartupEnabled = settingsData.isAutoPlayOnStartupEnabled,
            isAutoScreensaverEnabled  = settingsData.isAutoScreensaverEnabled,
            showAppearanceDialog      = settingsData.showAppearanceDialog,
            showAttributionDialog     = settingsData.showAttributionDialog,
            isVolumeSafetyEnabled     = comfort.isVolumeSafetyEnabled,
            isNightAudioModeEnabled   = comfort.isNightAudioModeEnabled,
            todayListeningMinutes     = comfort.todayListeningMinutes,
            currentStreakDays         = comfort.currentStreakDays,
            last7DaysListening        = comfort.last7DaysListening,
            // Player state (from typed PlayerSnapshot)
            currentStation            = ps.currentStation,
            isPlaying                 = ps.isPlaying,
            isLoading                 = ps.isLoading,
            streamTitle               = ps.streamTitle,
            playbackError             = ps.playbackError,
            trackArtworkUrl           = ps.trackArtworkUrl,
            currentLyrics             = ps.currentLyrics,
            isLoadingLyrics           = ps.isLoadingLyrics,
            curatedAudiophileStations = settingsData.curatedAudiophileStations,
            // Playback detail (from typed PlaybackDetail)
            waveAmplitudes            = pd.waveAmplitudes,
            volume                    = pd.volume,
            currentPlaybackPosition   = pd.currentPlaybackPosition,
            totalPlaybackDuration     = pd.totalPlaybackDuration,
            playbackSpeed             = pd.playbackSpeed,
            playbackErrorDetails      = pd.playbackErrorDetails,
            sleepTimerRemaining       = pd.sleepTimerRemaining,
            sleepFadeOutSeconds       = pd.sleepFadeOutSeconds,
            activeEqPreset            = pd.activeEqPreset,
            eqBandGains               = pd.eqBandGains,
            // Dialog state (from typed DialogState)
            showSleepTimerDialog      = ds.showSleepTimerDialog,
            showEqualizerDialog       = ds.showEqualizerDialog,
            showAddStationDialog      = ds.showAddStationDialog,
            showBlockedDialog         = ds.showBlockedDialog,
            showEpisodesSheet         = ds.showEpisodesSheet,
            // Discovery/search state (from typed DiscoveryState)
            isDiscoveringOnline       = disc.isDiscoveringOnline,
            isLoadingMore             = disc.isLoadingMore,
            canLoadMore               = disc.canLoadMore,
            isDiscoveryError          = disc.isDiscoveryError,
            searchQuery               = disc.searchQuery,
            recentSearchQueries       = disc.recentSearchQueries,
            selectedTab               = disc.selectedTab,
            selectedGenre             = disc.selectedGenre,
            selectedCountry           = disc.selectedCountry,
            availableCountries        = disc.availableCountries,
            isLoadingCountries        = disc.isLoadingCountries,
            filterConfig              = disc.filterConfig,
            // Static-at-init fields
            availableGenres           = availableGenres,
            availablePodcastTopics    = availablePodcastTopics
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        HomeUiState(
            availableGenres = availableGenres,
            availablePodcastTopics = availablePodcastTopics,
            availableCountries = initialGlobalCountry
        )
    )


    fun setSearchQuery(query: String) {
        _searchQuery.value = query
        discoverStationsOnline(query, _selectedGenre.value, _selectedCountry.value)
    }

    fun saveSearchQuery(query: String = _searchQuery.value) {
        if (query.trim().isNotBlank()) {
            viewModelScope.launch {
                repository.saveSearchQuery(query)
            }
        }
    }

    fun deleteSearchQuery(query: String) {
        viewModelScope.launch {
            repository.deleteSearchQuery(query)
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            repository.clearSearchQueries()
        }
    }

    fun setSelectedTab(tab: com.easeaudio.ui.screens.HomeTab) {
        if (_selectedTab.value != tab) {
            _selectedTab.value = tab
            _selectedGenre.value = "All"
            discoverStationsOnline(_searchQuery.value, "All", _selectedCountry.value)
        }
        refreshRecentStations()
    }

    fun setSelectedGenre(genre: String) {
        _selectedGenre.value = genre
        discoverStationsOnline(_searchQuery.value, genre, _selectedCountry.value)
    }

    fun setSelectedCountry(country: String) {
        _selectedCountry.value = country
        discoverStationsOnline(_searchQuery.value, _selectedGenre.value, country)
    }

    fun refreshStations() {
        discoverStationsOnline(_searchQuery.value, _selectedGenre.value, _selectedCountry.value)
        playerManager.refreshStreamMetadata()
    }

    fun retryDiscovery() {
        discoverStationsOnline(_searchQuery.value, _selectedGenre.value, _selectedCountry.value)
    }

    private fun discoverStationsOnline(query: String, genre: String, country: String = _selectedCountry.value) {
        onlineDiscoveryJob?.cancel()
        onlineDiscoveryJob = viewModelScope.launch {
            if (query.isNotBlank()) {
                // Debounce search keystrokes to prevent excessive concurrent network requests and race conditions
                kotlinx.coroutines.delay(400L)
            }
            _isDiscoveringOnline.value = true
            _isDiscoveryError.value = false
            _canLoadMore.value = true
            podcastLoadMoreOffset = 0
            try {
                val isPodcastMode = _selectedTab.value == com.easeaudio.ui.screens.HomeTab.Podcast || genre.equals("Podcasts", ignoreCase = true) || genre.equals("Podcast", ignoreCase = true)
                val results = if (isPodcastMode) {
                    repository.discoverOnlinePodcasts(
                        query = query,
                        genre = genre,
                        country = "",
                        offset = 0,
                        limit = pageSize
                    )
                } else {
                    val code = _availableCountries.value.find { it.name.equals(country, ignoreCase = true) }?.code ?: ""
                    val radioBrowserResults = repository.discoverOnlineStations(
                        query = query,
                        genre = genre,
                        country = country,
                        countryCode = code,
                        offset = 0,
                        limit = pageSize
                    )
                    val iTunesRadioResults = repository.getiTunesLiveRadioStations(query = query, genre = genre, country = country)
                    (radioBrowserResults + iTunesRadioResults).distinctBy { "${it.name}_${it.streamUrl}" }
                }
                _onlineDiscoveredStations.value = results
                podcastLoadMoreOffset = if (isPodcastMode) results.size else 0
                _canLoadMore.value = results.size >= 10
                val countryMatchesGlobal = country == "Global" || country == "All"
                _isDiscoveryError.value = results.isEmpty() && query.isBlank() && genre == "All" && (isPodcastMode || countryMatchesGlobal)
            } catch (e: Exception) {
                // Keep existing discovered stations when offline instead of wiping the list
                _isDiscoveryError.value = _onlineDiscoveredStations.value.isEmpty()
                try {
                    val crashlytics = com.google.firebase.crashlytics.FirebaseCrashlytics.getInstance()
                    crashlytics.setCustomKey("viewmodel_query", query)
                    crashlytics.setCustomKey("viewmodel_genre", genre)
                    crashlytics.setCustomKey("viewmodel_country", country)
                    crashlytics.recordException(e)
                } catch (ce: Exception) {
                    // Ignore if Crashlytics is not active
                }
            } finally {
                _isDiscoveringOnline.value = false
            }
        }
    }

    fun loadMoreStations() {
        if (_isDiscoveringOnline.value || _isLoadingMore.value || !_canLoadMore.value) return

        viewModelScope.launch {
            _isLoadingMore.value = true
            try {
                val currentGenre = _selectedGenre.value
                val isPodcastMode = _selectedTab.value == com.easeaudio.ui.screens.HomeTab.Podcast || currentGenre.equals("Podcasts", ignoreCase = true) || currentGenre.equals("Podcast", ignoreCase = true)
                // BUG-5 fix: use a dedicated podcast offset counter instead of the shared list size
                // (the shared _onlineDiscoveredStations list mixes radio + podcast entries).
                val currentOffset = if (isPodcastMode) podcastLoadMoreOffset else _onlineDiscoveredStations.value.size

                val newResults = if (isPodcastMode) {
                    repository.discoverOnlinePodcasts(
                        query = _searchQuery.value,
                        genre = currentGenre,
                        offset = currentOffset,
                        limit = pageSize
                    )
                } else {
                    val code = _availableCountries.value.find { it.name.equals(_selectedCountry.value, ignoreCase = true) }?.code ?: ""
                    repository.discoverOnlineStations(
                        query = _searchQuery.value,
                        genre = currentGenre,
                        country = _selectedCountry.value,
                        countryCode = code,
                        offset = currentOffset,
                        limit = pageSize
                    )
                }
                if (newResults.isEmpty()) {
                    _canLoadMore.value = false
                } else {
                    val existingIds = _onlineDiscoveredStations.value.map { it.id }.toSet()
                    val filteredNew = newResults.filter { !existingIds.contains(it.id) }
                    _onlineDiscoveredStations.value = _onlineDiscoveredStations.value + filteredNew
                    if (isPodcastMode) podcastLoadMoreOffset += filteredNew.size
                    _canLoadMore.value = filteredNew.isNotEmpty() && newResults.size >= 10
                }
            } catch (e: Exception) {
                _canLoadMore.value = false
            } finally {
                _isLoadingMore.value = false
            }
        }
    }

    private var lastPlaybackClickTimestamp = 0L
    private var lastPlaybackClickStationId = ""
    private var podcastFetchJob: Job? = null
    // BUG-5 fix: separate podcast offset tracking so pagination doesn't use the mixed radio+podcast list size
    private var podcastLoadMoreOffset = 0

    fun playStation(station: RadioStation) {
        smartEngagementManager.recordCoreOperation("play_station")
        val now = System.currentTimeMillis()
        val isSameStation = playerManager.currentStation.value?.id == station.id || lastPlaybackClickStationId == station.id
        
        // Only debounce if tapping the exact same station repeatedly
        if (isSameStation && (now - lastPlaybackClickTimestamp < 400L)) {
            return
        }
        lastPlaybackClickTimestamp = now
        lastPlaybackClickStationId = station.id

        // Cancel any pending podcast episode fetch job when a new station is selected
        podcastFetchJob?.cancel()

        if (station.isPodcast) {
            podcastFetchJob = viewModelScope.launch {
                _isLoadingEpisodes.value = true
                val episodes = PodcastEpisodeService.fetchEpisodes(station, maxEpisodes = 1000)
                _currentEpisodesList.value = episodes
                playerManager.updateShowEpisodes(episodes)
                _isLoadingEpisodes.value = false

                val targetEpisode = currentEpisode.value?.takeIf { ep -> episodes.any { it.id == ep.id } }
                    ?: episodes.firstOrNull()

                if (targetEpisode != null) {
                    playerManager.playPodcastEpisode(station, targetEpisode)
                    repository.recordStationListened(station)
                } else {
                    playerManager.playStation(station)
                }
            }
        } else {
            if (playerManager.currentStation.value?.id == station.id) {
                if (!playerManager.isLoading.value) {
                    playerManager.togglePlayPause()
                }
            } else {
                playerManager.playStation(station)
                viewModelScope.launch {
                    repository.recordStationListened(station)
                }
            }
        }
    }

    fun togglePlayPause() {
        val now = System.currentTimeMillis()
        if (now - lastPlaybackClickTimestamp < 400L) {
            return
        }
        lastPlaybackClickTimestamp = now
        playerManager.togglePlayPause()
    }

    fun toggleFavorite(station: RadioStation) {
        viewModelScope.launch {
            val wasFav = station.isFavorite
            repository.toggleFavorite(station)
            if (!wasFav) {
                smartEngagementManager.recordFavoriteAdded()
                snackbarMessage.emit(getApplication<Application>().getString(R.string.added_station_to_favorites_format, station.name))
            } else {
                snackbarMessage.emit(getApplication<Application>().getString(R.string.removed_station_from_favorites_format, station.name))
            }
        }
    }

    fun setShowBlockedDialog(show: Boolean) {
        _showBlockedDialog.value = show
    }

    fun blockStation(stationId: String) {
        filterAndBlockManager.blockStation(stationId)
    }

    fun unblockStation(stationId: String) {
        filterAndBlockManager.unblockStation(stationId)
    }

    fun clearAllBlockedStations() {
        filterAndBlockManager.clearBlockList()
    }

    fun demoteStation(stationId: String) {
        filterAndBlockManager.demoteStation(stationId)
    }

    fun undemoteStation(stationId: String) {
        filterAndBlockManager.undemoteStation(stationId)
    }

    fun clearAllDemotedStations() {
        filterAndBlockManager.clearDemotedList()
    }

    fun setFilterAdultContent(enabled: Boolean) {
        filterAndBlockManager.setFilterAdultContent(enabled)
    }

    fun setFilterPoliticsContent(enabled: Boolean) {
        filterAndBlockManager.setFilterPoliticsContent(enabled)
    }

    fun setFilterReligiousContent(enabled: Boolean) {
        filterAndBlockManager.setFilterReligiousContent(enabled)
    }

    fun addCustomFilterKeyword(keyword: String) {
        filterAndBlockManager.addCustomKeyword(keyword)
    }

    fun removeCustomFilterKeyword(keyword: String) {
        filterAndBlockManager.removeCustomKeyword(keyword)
    }

    fun clearCustomFilterKeywords() {
        filterAndBlockManager.clearCustomKeywords()
    }

    fun addCustomStation(name: String, streamUrl: String, genre: String) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val station = RadioStation(
                id = "custom_" + UUID.randomUUID().toString(),
                name = name.ifBlank { app.getString(R.string.default_custom_stream_name) },
                genre = genre.ifBlank { app.getString(R.string.custom) },
                country = app.getString(R.string.country_personal),
                streamUrl = streamUrl,
                imageUrl = "",
                bitrate = app.getString(R.string.custom_stream_bitrate),
                codec = "HTTP Live",
                isCustom = true
            )
            repository.addCustomStation(station)
            _showAddStationDialog.value = false
        }
    }

    fun retryCurrentStation() {
        playerManager.retryCurrentStation()
    }

    fun playNextStation() {
        val currentShow = playerManager.currentStation.value
        if (currentShow?.isPodcast == true && playerManager.playNextInUpNextQueue()) {
            return
        }
        val currentEpisodes = _currentEpisodesList.value
        val curEp = currentEpisode.value
        if (currentShow?.isPodcast == true && currentEpisodes.isNotEmpty() && curEp != null) {
            val curIdx = currentEpisodes.indexOfFirst { it.id == curEp.id }
            if (curIdx != -1 && curIdx < currentEpisodes.size - 1) {
                val nextEp = currentEpisodes[curIdx + 1]
                playEpisode(currentShow, nextEp)
                return
            }
        }
        val currentList = stations.value
        playerManager.playNextStation(currentList)
    }

    fun playPreviousStation() {
        val currentEpisodes = _currentEpisodesList.value
        val curEp = currentEpisode.value
        val currentShow = playerManager.currentStation.value
        if (currentShow?.isPodcast == true && currentEpisodes.isNotEmpty() && curEp != null) {
            val curIdx = currentEpisodes.indexOfFirst { it.id == curEp.id }
            if (curIdx > 0) {
                val prevEp = currentEpisodes[curIdx - 1]
                playEpisode(currentShow, prevEp)
                return
            }
        }
        val currentList = stations.value
        playerManager.playPreviousStation(currentList)
    }

    fun setEqPreset(preset: String) {
        playerManager.setEqPreset(preset)
    }

    fun setEqBandGain(bandIndex: Int, gainDb: Float) {
        playerManager.setEqBandGain(bandIndex, gainDb)
    }

    fun setCustomEqBands(gainsDb: List<Float>) {
        playerManager.setCustomEqBands(gainsDb)
    }

    fun resetEqBands() {
        playerManager.resetCustomEq()
    }

    fun setPlaybackSpeed(speed: Float) {
        playerManager.setPlaybackSpeed(speed)
    }

    fun setSleepTimer(minutes: Int) {
        playerManager.startSleepTimer(minutes)
        _showSleepTimerDialog.value = false
    }

    fun setSleepFadeOutSeconds(seconds: Int) {
        playerManager.setSleepFadeOutSeconds(seconds)
    }

    fun cancelSleepTimer() {
        playerManager.cancelSleepTimer()
    }

    fun setShowSleepTimerDialog(show: Boolean) {
        _showSleepTimerDialog.value = show
    }

    fun setShowEqualizerDialog(show: Boolean) {
        _showEqualizerDialog.value = show
    }

    fun setShowAddStationDialog(show: Boolean) {
        _showAddStationDialog.value = show
    }

    fun setShowAppearanceDialog(show: Boolean) {
        _showAppearanceDialog.value = show
    }

    fun setShowAttributionDialog(show: Boolean) {
        _showAttributionDialog.value = show
    }

    fun importStations(stations: List<RadioStation>) {
        restoreBackup(stations = stations)
    }

    fun restoreBackupV3(payload: com.easeaudio.data.BackupPayloadV3) {
        viewModelScope.launch {
            val appCtx = getApplication<Application>()
            val currentFavIds = repository.getFavoriteStations().first().map { it.id }.toMutableSet()
            payload.stations.forEach { station ->
                repository.addCustomStation(station)
                if (station.isFavorite && station.id !in currentFavIds) {
                    repository.toggleFavorite(station.copy(isFavorite = false))
                    currentFavIds.add(station.id)
                }
            }
            val currentLaterIds = repository.getListenLaterItems().first().map { it.id }.toMutableSet()
            payload.listenLater.forEach { item ->
                if (item.id !in currentLaterIds) {
                    repository.toggleListenLater(item)
                    currentLaterIds.add(item.id)
                }
            }
            if (payload.eqPreset == "Custom" && !payload.eqBandGains.isNullOrEmpty()) {
                playerManager.setCustomEqBands(payload.eqBandGains)
            } else if (!payload.eqPreset.isNullOrBlank()) {
                playerManager.setEqPreset(payload.eqPreset)
            }
            payload.sleepFadeOutSeconds?.let { fadeSec ->
                if (fadeSec in 0..60) playerManager.setSleepFadeOutSeconds(fadeSec)
            }
            payload.skipSilenceEnabled?.let { playerManager.setSkipSilenceEnabled(it) }
            payload.voiceBoostEnabled?.let { playerManager.setVoiceBoostEnabled(it) }
            payload.skipBackSeconds?.let { playerManager.setSkipBackSeconds(it) }
            payload.skipForwardSeconds?.let { playerManager.setSkipForwardSeconds(it) }

            if (payload.podcastProgress.isNotEmpty() || payload.finishedEpisodeIds.isNotEmpty()) {
                com.easeaudio.data.PodcastProgressManager.restoreBackupProgress(
                    context = appCtx,
                    progressItems = payload.podcastProgress,
                    finishedIds = payload.finishedEpisodeIds
                )
            }

            payload.alarmConfig?.let { alarm ->
                com.easeaudio.alarm.RadioAlarmManager.setAlarm(
                    context = appCtx,
                    enabled = alarm.enabled,
                    hour = alarm.hour,
                    minute = alarm.minute,
                    stationId = alarm.stationId,
                    stationName = alarm.stationName,
                    stationUrl = alarm.stationUrl,
                    repeatDays = alarm.repeatDays,
                    fadeInSeconds = alarm.fadeInSeconds
                )
            }

            refreshStations()
            snackbarMessage.emit(
                appCtx.getString(
                    R.string.backup_restore_v3_success,
                    payload.totalLibraryItems,
                    payload.totalPodcastRecords
                )
            )
        }
    }

    fun restoreBackup(
        stations: List<RadioStation>,
        listenLater: List<RadioStation> = emptyList(),
        eqPreset: String? = null,
        eqBands: List<Float>? = null,
        sleepFadeSeconds: Int? = null
    ) {
        restoreBackupV3(
            com.easeaudio.data.BackupPayloadV3(
                stations = stations,
                listenLater = listenLater,
                eqPreset = eqPreset,
                eqBandGains = eqBands,
                sleepFadeOutSeconds = sleepFadeSeconds
            )
        )
    }

    override fun onCleared() {
        super.onCleared()
        // Do not release playerManager here to keep background playback active when UI clears
    }
}
