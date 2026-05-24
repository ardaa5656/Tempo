package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.database.AppDatabase
import com.example.data.model.Song
import com.example.data.model.Playlist
import com.example.data.model.EqualizerPreset
import com.example.data.repository.MusicRepository
import com.example.service.MusicService
import com.example.service.PlayerRepeatMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: MusicRepository
    
    // Media & Scanner states
    val allSongs: StateFlow<List<Song>>
    val favoriteSongs: StateFlow<List<Song>>
    val playlists: StateFlow<List<Playlist>>

    private val _isScanning = MutableStateFlow(false)
    val isScanning = _isScanning.asStateFlow()

    private val _scanResultCount = MutableStateFlow<Int?>(null)
    val scanResultCount = _scanResultCount.asStateFlow()

    // Observable States from the MusicService Singleton
    val currentSong = MusicService.currentSong
    val isPlaying = MusicService.isPlaying
    val playbackProgress = MusicService.playbackProgress
    val currentTrackList = MusicService.playlist
    val isShuffle = MusicService.isShuffle
    val repeatMode = MusicService.repeatMode
    val eqEnabled = MusicService.eqEnabled
    val eqGains = MusicService.eqGains
    val playbackSpeed = MusicService.playbackSpeed
    val bassBoostStrength = MusicService.bassBoostStrength
    val virtualizerStrength = MusicService.virtualizerStrength
    val fadeEnabled = MusicService.fadeEnabled

    // Sleep Timer states
    private val _sleepTimerMinutesLeft = MutableStateFlow<Int?>(null)
    val sleepTimerMinutesLeft = _sleepTimerMinutesLeft.asStateFlow()
    private var sleepTimerJob: Job? = null

    // Predefined Equalizer Presets
    val presetList = listOf(
        EqualizerPreset("Classical", listOf(3.0f, 2.0f, 0.0f, 2.0f, 3.0f)),
        EqualizerPreset("Pop", listOf(2.0f, 1.0f, -1.0f, -2.0f, -1.0f)),
        EqualizerPreset("Rock", listOf(4.0f, 2.0f, -1.0f, 2.0f, 5.0f)),
        EqualizerPreset("Jazz", listOf(3.0f, 1.0f, 2.0f, -1.0f, 2.0f)),
        EqualizerPreset("Bass Booster", listOf(7.0f, 4.0f, 0.0f, 0.0f, 0.0f)),
        EqualizerPreset("Flat", listOf(0.0f, 0.0f, 0.0f, 0.0f, 0.0f))
    )

    private val _selectedPresetName = MutableStateFlow("Flat")
    val selectedPresetName = _selectedPresetName.asStateFlow()

    init {
        val database = AppDatabase.getDatabase(application)
        repository = MusicRepository(
            context = application,
            songDao = database.songDao(),
            playlistDao = database.playlistDao(),
            presetDao = database.equalizerPresetDao()
        )

        allSongs = repository.allSongs.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            emptyList()
        )

        favoriteSongs = repository.favoriteSongs.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            emptyList()
        )

        playlists = repository.playlists.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            emptyList()
        )

        // Prepopulate default presets in database if empty
        viewModelScope.launch {
            presetList.forEach { repository.saveEqualizerPreset(it) }
        }
    }

    fun scanSongs() {
        viewModelScope.launch {
            _isScanning.value = true
            _scanResultCount.value = null
            val count = repository.scanLocalAudio()
            _scanResultCount.value = count
            _isScanning.value = false
        }
    }

    fun generateDemoTracks() {
        viewModelScope.launch {
            _isScanning.value = true
            _scanResultCount.value = null
            repository.generateDemoTracks()
            _isScanning.value = false
        }
    }

    fun playSong(song: Song, list: List<Song>) {
        if (list.isEmpty()) return
        
        // Ensure background playback service is started
        MusicService.start(getApplication())
        
        val index = list.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
        
        // Push list & update plays
        viewModelScope.launch {
            repository.incrementPlayCount(song.id)
        }
        
        val service = getMusicServiceInstance()
        if (service != null) {
            service.setTrackList(list, index)
        } else {
            // Delay slightly to wait for service start if first launch
            viewModelScope.launch {
                var retries = 5
                while (getMusicServiceInstance() == null && retries > 0) {
                    delay(150)
                    retries--
                }
                getMusicServiceInstance()?.setTrackList(list, index)
            }
        }
    }

    fun togglePlayPause() {
        getMusicServiceInstance()?.togglePlayPause()
    }

    fun playNext() {
        getMusicServiceInstance()?.playNext()
    }

    fun playPrevious() {
        getMusicServiceInstance()?.playPrevious()
    }

    fun seekTo(positionMs: Long) {
        getMusicServiceInstance()?.seekTo(positionMs)
    }

    fun toggleShuffle() {
        getMusicServiceInstance()?.toggleShuffle()
    }

    fun toggleRepeatMode() {
        getMusicServiceInstance()?.toggleRepeatMode()
    }

    fun toggleFavorite(song: Song) {
        viewModelScope.launch {
            repository.setFavorite(song.id, !song.isFavorite)
        }
    }

    fun createPlaylist(name: String) {
        viewModelScope.launch {
            if (name.isNotEmpty()) {
                repository.createPlaylist(name)
            }
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            repository.deletePlaylist(playlistId)
        }
    }

    fun addSongToPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch {
            repository.addSongToPlaylist(playlistId, songId)
        }
    }

    fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch {
            repository.removeSongFromPlaylist(playlistId, songId)
        }
    }

    // Equalizer controls
    fun setEqEnabled(enabled: Boolean) {
        getMusicServiceInstance()?.setEqualizerEnabled(enabled)
    }

    fun updateBandGain(bandIndex: Int, value: Float) {
        _selectedPresetName.value = "Custom"
        getMusicServiceInstance()?.updateEqualizerBand(bandIndex, value)
    }

    fun applyPreset(preset: EqualizerPreset) {
        _selectedPresetName.value = preset.name
        val service = getMusicServiceInstance() ?: return
        
        preset.bandGains.forEachIndexed { index, gain ->
            service.updateEqualizerBand(index, gain)
        }
    }

    // Sleep Timer
    fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _sleepTimerMinutesLeft.value = null
            return
        }
        
        _sleepTimerMinutesLeft.value = minutes
        sleepTimerJob = viewModelScope.launch {
            var timeLeft = minutes
            while (timeLeft > 0) {
                delay(60000) // 1 minute
                timeLeft--
                _sleepTimerMinutesLeft.value = timeLeft
            }
            // Timer expired, pause playback!
            getMusicServiceInstance()?.togglePlayPause().also {
                // If isPlaying is true, trigger pause, else ignore
                if (isPlaying.value) {
                    getMusicServiceInstance()?.togglePlayPause()
                }
            }
            _sleepTimerMinutesLeft.value = null
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        _sleepTimerMinutesLeft.value = null
    }

    fun setPlaybackSpeed(speed: Float) {
        getMusicServiceInstance()?.setPlaybackSpeed(speed)
    }

    fun setBassBoostStrength(strength: Float) {
        getMusicServiceInstance()?.setBassBoostStrength(strength)
    }

    fun setVirtualizerStrength(strength: Float) {
        getMusicServiceInstance()?.setVirtualizerStrength(strength)
    }

    fun setFadeEnabled(enabled: Boolean) {
        getMusicServiceInstance()?.setFadeEnabled(enabled)
    }

    fun updateSongLyrics(songId: Long, lyrics: String) {
        viewModelScope.launch {
            repository.getSongById(songId)?.let { song ->
                val updatedSong = song.copy(lyrics = lyrics)
                repository.updateSong(updatedSong)
                if (MusicService.currentSong.value?.id == songId) {
                    MusicService.updateCurrentSong(updatedSong)
                }
            }
        }
    }

    fun updateSongMetadata(songId: Long, title: String, artist: String, album: String) {
        viewModelScope.launch {
            repository.getSongById(songId)?.let { song ->
                val updatedSong = song.copy(title = title, artist = artist, album = album)
                repository.updateSong(updatedSong)
                if (MusicService.currentSong.value?.id == songId) {
                    MusicService.updateCurrentSong(updatedSong)
                }
            }
        }
    }

    private fun getMusicServiceInstance(): MusicService? {
        // Reflection-free static lookup
        return try {
            val field = MusicService::class.java.getDeclaredField("instance")
            field.isAccessible = true
            field.get(null) as? MusicService
        } catch (e: Exception) {
            null
        }
    }
}
