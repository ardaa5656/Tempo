package com.example.service

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.Equalizer
import android.media.audiofx.BassBoost
import android.media.audiofx.Virtualizer
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.session.MediaSessionCompat
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.Song
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

enum class PlayerRepeatMode {
    OFF, ALL, ONE
}

class MusicService : Service(), AudioManager.OnAudioFocusChangeListener {

    companion object {
        private const val NOTIFICATION_ID = 101
        private const val CHANNEL_ID = "tempo_playback_channel"

        // Player Actions
        const val ACTION_PLAY_PAUSE = "com.example.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.example.ACTION_NEXT"
        const val ACTION_PREVIOUS = "com.example.ACTION_PREVIOUS"
        const val ACTION_STOP = "com.example.ACTION_STOP"

        // Global singleton access to playback state for Jetpack Compose UI
        private val _currentSong = MutableStateFlow<Song?>(null)
        val currentSong = _currentSong.asStateFlow()

        private val _isPlaying = MutableStateFlow(false)
        val isPlaying = _isPlaying.asStateFlow()

        private val _playbackProgress = MutableStateFlow(0L)
        val playbackProgress = _playbackProgress.asStateFlow()

        private val _playlist = MutableStateFlow<List<Song>>(emptyList())
        val playlist = _playlist.asStateFlow()

        private val _isShuffle = MutableStateFlow(false)
        val isShuffle = _isShuffle.asStateFlow()

        private val _repeatMode = MutableStateFlow(PlayerRepeatMode.OFF)
        val repeatMode = _repeatMode.asStateFlow()

        private val _eqEnabled = MutableStateFlow(false)
        val eqEnabled = _eqEnabled.asStateFlow()

        private val _eqGains = MutableStateFlow(listOf(0f, 0f, 0f, 0f, 0f)) // 5 bands in dB
        val eqGains = _eqGains.asStateFlow()

        private val _playbackSpeed = MutableStateFlow(1.0f)
        val playbackSpeed = _playbackSpeed.asStateFlow()

        private val _bassBoostStrength = MutableStateFlow(0f)
        val bassBoostStrength = _bassBoostStrength.asStateFlow()

        private val _virtualizerStrength = MutableStateFlow(0f)
        val virtualizerStrength = _virtualizerStrength.asStateFlow()

        private val _fadeEnabled = MutableStateFlow(true)
        val fadeEnabled = _fadeEnabled.asStateFlow()

        @Volatile
        private var instance: MusicService? = null

        fun updateCurrentSong(song: Song) {
            _currentSong.value = song
            val updatedList = _playlist.value.map {
                if (it.id == song.id) song else it
            }
            _playlist.value = updatedList
        }

        fun start(context: Context) {
            val intent = Intent(context, MusicService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private var mediaPlayer: MediaPlayer? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var mediaSession: MediaSessionCompat? = null
    private var androidEqualizer: Equalizer? = null
    private var androidBassBoost: BassBoost? = null
    private var androidVirtualizer: Virtualizer? = null

    private var originalList: List<Song> = emptyList()
    private var currentIndex = -1

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)
    private var progressTrackerJob: Job? = null

    // Receives media button click notifications from service notification
    private val mediaReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.action?.let { action ->
                when (action) {
                    ACTION_PLAY_PAUSE -> togglePlayPause()
                    ACTION_NEXT -> playNext()
                    ACTION_PREVIOUS -> playPrevious()
                    ACTION_STOP -> stopPlayback()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        mediaSession = MediaSessionCompat(this, "TempoAudioSession").apply {
            isActive = true
        }

        // Register action receiver (use appropriate flag for export)
        val intentFilter = IntentFilter().apply {
            addAction(ACTION_PLAY_PAUSE)
            addAction(ACTION_NEXT)
            addAction(ACTION_PREVIOUS)
            addAction(ACTION_STOP)
        }
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            mediaReceiver,
            intentFilter,
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )

        createNotificationChannel()
        initMediaPlayer()
    }

    private fun initMediaPlayer() {
        mediaPlayer = MediaPlayer().apply {
            setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            setOnCompletionListener {
                handleSongCompletion()
            }
            setOnPreparedListener {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    try {
                        val params = it.playbackParams
                        params.speed = _playbackSpeed.value
                        it.playbackParams = params
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
                it.start()
                _isPlaying.value = true
                restartProgressTracker()
                updateNotification()
            }
            setOnErrorListener { _, _, _ ->
                _isPlaying.value = false
                false
            }
        }
    }

    private fun tryInitEqualizer() {
        try {
            androidEqualizer?.release()
            androidBassBoost?.release()
            androidVirtualizer?.release()
            val mediaSessionId = mediaPlayer?.audioSessionId ?: 0
            if (mediaSessionId != 0) {
                androidEqualizer = Equalizer(0, mediaSessionId).apply {
                    enabled = _eqEnabled.value
                    // Apply saved gains
                    val gains = _eqGains.value
                    val numBands = numberOfBands.toInt().coerceAtMost(gains.size)
                    for (i in 0 until numBands) {
                        val levelRange = bandLevelRange
                        val minLevel = levelRange[0]
                        val maxLevel = levelRange[1]
                        val targetLevel = (gains[i] * 100).toInt().coerceIn(minLevel.toInt(), maxLevel.toInt())
                        setBandLevel(i.toShort(), targetLevel.toShort())
                    }
                }
                androidBassBoost = BassBoost(0, mediaSessionId).apply {
                    enabled = _bassBoostStrength.value > 0
                    setStrength((_bassBoostStrength.value * 10).toInt().toShort())
                }
                androidVirtualizer = Virtualizer(0, mediaSessionId).apply {
                    enabled = _virtualizerStrength.value > 0
                    setStrength((_virtualizerStrength.value * 10).toInt().toShort())
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.action?.let { action ->
            when (action) {
                ACTION_PLAY_PAUSE -> togglePlayPause()
                ACTION_NEXT -> playNext()
                ACTION_PREVIOUS -> playPrevious()
                ACTION_STOP -> stopPlayback()
            }
        }
        
        // Show initial notification
        updateNotification()
        return START_STICKY
    }

    private fun requestAudioFocus(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val playbackAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(playbackAttributes)
                .setAcceptsDelayedFocusGain(true)
                .setOnAudioFocusChangeListener(this)
                .build()
            return audioManager?.requestAudioFocus(focusRequest!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            return audioManager?.requestAudioFocus(
                this,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager?.abandonAudioFocus(this)
        }
    }

    override fun onAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (_isPlaying.value) {
                    mediaPlayer?.start()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (_isPlaying.value) {
                    pause()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                mediaPlayer?.setVolume(0.2f, 0.2f)
            }
        }
    }

    // Playback logic
    fun setTrackList(songs: List<Song>, startIndex: Int) {
        originalList = songs
        currentIndex = startIndex
        
        var listToPlay = songs
        if (_isShuffle.value) {
            val currentSongObj = if (startIndex in songs.indices) songs[startIndex] else null
            val shuffled = songs.shuffled()
            listToPlay = if (currentSongObj != null) {
                listOf(currentSongObj) + (shuffled - currentSongObj)
            } else {
                shuffled
            }
            currentIndex = 0
        }
        
        _playlist.value = listToPlay
        playSongAtIndex(currentIndex)
    }

    private fun playSongAtIndex(index: Int) {
        val tracks = _playlist.value
        if (tracks.isEmpty() || index !in tracks.indices) return

        currentIndex = index
        val song = tracks[index]
        _currentSong.value = song

        if (requestAudioFocus()) {
            try {
                mediaPlayer?.reset()
                mediaPlayer?.setDataSource(song.path)
                mediaPlayer?.prepareAsync()
                tryInitEqualizer()
            } catch (e: IOException) {
                e.printStackTrace()
                playNext() // Skip broken file
            }
        }
    }

    private fun fadeVolumeAndAction(onFaded: () -> Unit) {
        if (!_fadeEnabled.value) {
            onFaded()
            return
        }
        serviceScope.launch {
            try {
                val player = mediaPlayer
                if (player != null && player.isPlaying) {
                    val steps = 8
                    val stepDelay = 35L
                    for (i in steps downTo 0) {
                        val vol = i.toFloat() / steps
                        player.setVolume(vol, vol)
                        delay(stepDelay)
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            onFaded()
            try {
                mediaPlayer?.setVolume(1f, 1f)
            } catch (e: Exception) {}
        }
    }

    fun togglePlayPause() {
        val isPl = _isPlaying.value
        if (isPl) {
            pause()
        } else {
            resume()
        }
    }

    private fun resume() {
        if (requestAudioFocus()) {
            mediaPlayer?.let { player ->
                if (_fadeEnabled.value) {
                    player.setVolume(0f, 0f)
                    player.start()
                    _isPlaying.value = true
                    restartProgressTracker()
                    updateNotification()
                    serviceScope.launch {
                        try {
                            val steps = 8
                            val stepDelay = 35L
                            for (i in 0..steps) {
                                val vol = i.toFloat() / steps
                                player.setVolume(vol, vol)
                                delay(stepDelay)
                            }
                        } catch (e: Exception) {}
                    }
                } else {
                    player.start()
                    _isPlaying.value = true
                    restartProgressTracker()
                    updateNotification()
                }
            }
        }
    }

    private fun pause() {
        fadeVolumeAndAction {
            mediaPlayer?.pause()
            _isPlaying.value = false
            stopProgressTracker()
            updateNotification()
        }
    }

    fun playNext() {
        fadeVolumeAndAction {
            val tracks = _playlist.value
            if (tracks.isEmpty()) return@fadeVolumeAndAction

            when (_repeatMode.value) {
                PlayerRepeatMode.ONE -> {
                    playSongAtIndex(currentIndex)
                }
                else -> {
                    val nextIndex = currentIndex + 1
                    if (nextIndex in tracks.indices) {
                        playSongAtIndex(nextIndex)
                    } else if (_repeatMode.value == PlayerRepeatMode.ALL) {
                        playSongAtIndex(0)
                    } else {
                        pause()
                    }
                }
            }
        }
    }

    fun playPrevious() {
        fadeVolumeAndAction {
            val tracks = _playlist.value
            if (tracks.isEmpty()) return@fadeVolumeAndAction

            if ((mediaPlayer?.currentPosition ?: 0) > 3000) {
                seekTo(0)
            } else {
                val prevIndex = currentIndex - 1
                if (prevIndex in tracks.indices) {
                    playSongAtIndex(prevIndex)
                } else if (_repeatMode.value == PlayerRepeatMode.ALL) {
                    playSongAtIndex(tracks.size - 1)
                } else {
                    seekTo(0)
                }
            }
        }
    }

    fun seekTo(positionMs: Long) {
        mediaPlayer?.seekTo(positionMs.toInt())
        _playbackProgress.value = positionMs
    }

    fun toggleShuffle() {
        val enabled = !_isShuffle.value
        _isShuffle.value = enabled
        
        val song = _currentSong.value
        if (enabled && song != null) {
            val shuffled = originalList.shuffled()
            val newList = listOf(song) + (shuffled - song)
            _playlist.value = newList
            currentIndex = 0
        } else {
            _playlist.value = originalList
            currentIndex = originalList.indexOf(song)
        }
        updateNotification()
    }

    fun toggleRepeatMode() {
        _repeatMode.value = when (_repeatMode.value) {
            PlayerRepeatMode.OFF -> PlayerRepeatMode.ALL
            PlayerRepeatMode.ALL -> PlayerRepeatMode.ONE
            PlayerRepeatMode.ONE -> PlayerRepeatMode.OFF
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        _playbackSpeed.value = speed
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                mediaPlayer?.let { player ->
                    val params = player.playbackParams
                    params.speed = speed
                    player.playbackParams = params
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        _eqEnabled.value = enabled
        androidEqualizer?.enabled = enabled
    }

    fun updateEqualizerBand(bandIndex: Int, progressValue: Float) {
        // progressValue goes from -15 to +15 dB
        val list = _eqGains.value.toMutableList()
        if (bandIndex in list.indices) {
            list[bandIndex] = progressValue
            _eqGains.value = list
            
            try {
                androidEqualizer?.let { eq ->
                    if (bandIndex < eq.numberOfBands) {
                        val levelRange = eq.bandLevelRange
                        val minLevel = levelRange[0]
                        val maxLevel = levelRange[1]
                        val targetLevel = (progressValue * 100).toInt().coerceIn(minLevel.toInt(), maxLevel.toInt())
                        eq.setBandLevel(bandIndex.toShort(), targetLevel.toShort())
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun setBassBoostStrength(strength: Float) {
        _bassBoostStrength.value = strength
        try {
            androidBassBoost?.let { bb ->
                bb.enabled = strength > 0
                bb.setStrength((strength * 10).toInt().toShort())
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun setVirtualizerStrength(strength: Float) {
        _virtualizerStrength.value = strength
        try {
            androidVirtualizer?.let { virt ->
                virt.enabled = strength > 0
                virt.setStrength((strength * 10).toInt().toShort())
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun setFadeEnabled(enabled: Boolean) {
        _fadeEnabled.value = enabled
    }

    private fun handleSongCompletion() {
        playNext()
    }

    private fun restartProgressTracker() {
        stopProgressTracker()
        progressTrackerJob = serviceScope.launch {
            while (isActive) {
                mediaPlayer?.let {
                    if (it.isPlaying) {
                        _playbackProgress.value = it.currentPosition.toLong()
                    }
                }
                delay(500)
            }
        }
    }

    private fun stopProgressTracker() {
        progressTrackerJob?.cancel()
        progressTrackerJob = null
    }

    private fun stopPlayback() {
        stopProgressTracker()
        mediaPlayer?.stop()
        _isPlaying.value = false
        abandonAudioFocus()
        stopForeground(true)
        stopSelf()
    }

    // Notifications Core
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "Playback Notification"
            val descriptionText = "Displays lockscren and notification controls for music streaming"
            val importance = NotificationManager.IMPORTANCE_LOW
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
                setShowBadge(false)
            }
            val notificationManager: NotificationManager =
                getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun updateNotification() {
        val song = _currentSong.value
        val playIntent = PendingIntent.getBroadcast(this, 1, Intent(ACTION_PLAY_PAUSE), PendingIntent.FLAG_IMMUTABLE)
        val nextIntent = PendingIntent.getBroadcast(this, 2, Intent(ACTION_NEXT), PendingIntent.FLAG_IMMUTABLE)
        val prevIntent = PendingIntent.getBroadcast(this, 3, Intent(ACTION_PREVIOUS), PendingIntent.FLAG_IMMUTABLE)
        val stopIntent = PendingIntent.getBroadcast(this, 4, Intent(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)

        val openActivityIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE
        )

        val title = song?.title ?: "Tempo Player"
        val artist = song?.artist ?: "Offline Library"

        val playIconRes = if (_isPlaying.value) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(artist)
            .setContentIntent(openActivityIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_previous, "Previous", prevIntent)
            .addAction(playIconRes, "Play/Pause", playIntent)
            .addAction(android.R.drawable.ic_media_next, "Next", nextIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setShowActionsInCompactView(0, 1, 2)
                    .setMediaSession(mediaSession?.sessionToken)
            )
            .build()

        startForeground(NOTIFICATION_ID, notification)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onCreate()
        instance = null
        stopProgressTracker()
        serviceJob.cancel()
        
        try {
            unregisterReceiver(mediaReceiver)
        } catch (e: Exception) {
            // Ignore if already unregistered
        }
        
        mediaPlayer?.release()
        mediaPlayer = null
        androidEqualizer?.release()
        androidEqualizer = null
        mediaSession?.release()
        mediaSession = null
        abandonAudioFocus()
    }
}
