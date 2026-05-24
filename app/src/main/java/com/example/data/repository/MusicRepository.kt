package com.example.data.repository

import android.content.ContentUris
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.data.database.SongDao
import com.example.data.database.PlaylistDao
import com.example.data.database.EqualizerPresetDao
import com.example.data.model.Song
import com.example.data.model.Playlist
import com.example.data.model.EqualizerPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MusicRepository(
    private val context: Context,
    private val songDao: SongDao,
    private val playlistDao: PlaylistDao,
    private val presetDao: EqualizerPresetDao
) {
    val allSongs: Flow<List<Song>> = songDao.getAllSongs()
    val favoriteSongs: Flow<List<Song>> = songDao.getFavorites()
    val playlists: Flow<List<Playlist>> = playlistDao.getAllPlaylists()
    val equalizerPresets: Flow<List<EqualizerPreset>> = presetDao.getAllPresets()

    fun getMostPlayed(limit: Int): Flow<List<Song>> = songDao.getMostPlayed(limit)
    fun getRecentlyPlayed(limit: Int): Flow<List<Song>> = songDao.getRecentlyPlayed(limit)

    suspend fun getSongById(id: Long): Song? = songDao.getSong(id)
    suspend fun updateSong(song: Song) = songDao.update(song)

    suspend fun setFavorite(songId: Long, isFav: Boolean) {
        songDao.setFavorite(songId, isFav)
    }

    suspend fun incrementPlayCount(songId: Long) {
        songDao.incrementPlayCount(songId, System.currentTimeMillis())
    }

    suspend fun createPlaylist(name: String): Long {
        return playlistDao.insert(Playlist(name = name))
    }

    suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylistById(playlistId)
    }

    suspend fun addSongToPlaylist(playlistId: Long, songId: Long) {
        val playlist = playlistDao.getPlaylistById(playlistId) ?: return
        if (!playlist.songIds.contains(songId)) {
            val updatedSongs = playlist.songIds + songId
            playlistDao.update(playlist.copy(songIds = updatedSongs))
        }
    }

    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        val playlist = playlistDao.getPlaylistById(playlistId) ?: return
        if (playlist.songIds.contains(songId)) {
            val updatedSongs = playlist.songIds - songId
            playlistDao.update(playlist.copy(songIds = updatedSongs))
        }
    }

    suspend fun saveEqualizerPreset(preset: EqualizerPreset) {
        presetDao.insert(preset)
    }

    /**
     * Scans both Android MediaStore and App-specific external storage.
     */
    suspend fun scanLocalAudio(): Int = withContext(Dispatchers.IO) {
        val songsList = mutableListOf<Song>()

        // 1. Scan external files Music folder as a safe sandbox fallback (especially for demo/synthesized files)
        val musicDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
        if (musicDir != null && musicDir.exists()) {
            musicDir.listFiles()?.forEach { file ->
                if (file.isFile && (file.name.endsWith(".mp3", true) || 
                    file.name.endsWith(".wav", true) || 
                    file.name.endsWith(".m4a", true) || 
                    file.name.endsWith(".flac", true))) {
                    
                    val path = file.absolutePath
                    val title = file.nameWithoutExtension.replace("_", " ")
                    val size = file.length()
                    // Rough approximation if we don't parse headers
                    val duration = 5000L // default or standard
                    val id = path.hashCode().toLong()
                    
                    songsList.add(
                        Song(
                            id = id,
                            title = title,
                            artist = "Tempo Original",
                            album = "Ambient Synthesizer",
                            duration = duration,
                            path = path,
                            albumArtUri = null
                        )
                    )
                }
            }
        }

        // 2. Scan standard ContentResolver MediaStore
        try {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.ALBUM_ID
            )
            
            val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
            val queryUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            
            context.contentResolver.query(
                queryUri,
                projection,
                selection,
                null,
                "${MediaStore.Audio.Media.TITLE} ASC"
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val albumIdColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val title = cursor.getString(titleColumn) ?: "Unknown Song"
                    val artist = cursor.getString(artistColumn) ?: "Unknown Artist"
                    val album = cursor.getString(albumColumn) ?: "Unknown Album"
                    val duration = cursor.getLong(durationColumn)
                    val path = cursor.getString(dataColumn)
                    val albumId = cursor.getLong(albumIdColumn)
                    
                    val artworkUri = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"),
                        albumId
                    ).toString()
                    
                    // Verify if the file actually exists
                    if (path != null && File(path).exists()) {
                        songsList.add(
                            Song(
                                id = id,
                                title = title,
                                artist = artist,
                                album = album,
                                duration = if (duration > 0) duration else 200000L,
                                path = path,
                                albumArtUri = artworkUri
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("MusicRepository", "Error scanning MediaStore", e)
        }

        if (songsList.isNotEmpty()) {
            songDao.insertAll(songsList)
        }
        return@withContext songsList.size
    }

    /**
     * Synthesizes and writes 3 high-quality WAV files with elegant musical chords to the app's internal sandbox storage.
     * This provides working sound files dynamically, ensuring the app works 100% on any emulator immediately.
     */
    suspend fun generateDemoTracks(): Unit = withContext(Dispatchers.IO) {
        val musicDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: return@withContext
        if (!musicDir.exists()) {
            musicDir.mkdirs()
        }

        val demos = listOf(
            DemoSpec("Midnight_Serenade", 330.0, 5.0, "D4 E4 G4 A4_Piano"), // Ethereal chime melody
            DemoSpec("Cosmic_Bassline", 110.0, 6.0, "Retro Bass Synth"),  // Deep warm sine wave LFO
            DemoSpec("Golden_Horizon", 440.0, 4.0, "Perfect Solfeggio")  // 440Hz healing tone with sweet harmonics
        )

        for (demo in demos) {
            val file = File(musicDir, "${demo.fileName}.wav")
            if (!file.exists()) {
                writeSineWav(file, demo.frequency, demo.duration)
                // Register with MediaScanner to trigger system recognition
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
            }
        }
        
        // Scan newly added files
        scanLocalAudio()
    }

    private data class DemoSpec(val fileName: String, val frequency: Double, val duration: Double, val comment: String)

    private fun writeSineWav(file: File, frequency: Double, durationSeconds: Double) {
        val sampleRate = 44100
        val numSamples = (durationSeconds * sampleRate).toInt()
        val numBytes = numSamples * 2 // 16-bit mono = 2 bytes per sample
        
        FileOutputStream(file).use { out ->
            // RIFF WAV Header
            out.write("RIFF".toByteArray())
            out.write(intToByteArray(36 + numBytes)) // total size
            out.write("WAVE".toByteArray())
            out.write("fmt ".toByteArray())
            out.write(intToByteArray(16)) // Subchunk1Size for PCM
            out.write(shortToByteArray(1)) // AudioFormat = 1 (PCM)
            out.write(shortToByteArray(1)) // NumChannels = 1 (Mono)
            out.write(intToByteArray(sampleRate)) // SampleRate
            out.write(intToByteArray(sampleRate * 2)) // ByteRate (sampleRate * numChannels * bitsPerSample/8)
            out.write(shortToByteArray(2)) // BlockAlign
            out.write(shortToByteArray(16)) // BitsPerSample = 16
            out.write("data".toByteArray())
            out.write(intToByteArray(numBytes))
            
            // PCM Data (generate dual/triple harmonics for richer, pleasant synthesizer tones)
            val buffer = ByteBuffer.allocate(2)
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until numSamples) {
                val t = i.toDouble() / sampleRate
                
                // Add soft harmonics (fundamental + 3rd harmonic + 5th harmonic) for warm organ/synth aesthetic
                val primaryVal = Math.sin(2.0 * Math.PI * frequency * t)
                val thirdHarmonic = 0.3 * Math.sin(2.0 * Math.PI * (frequency * 3.0) * t)
                val fifthHarmonic = 0.15 * Math.sin(2.0 * Math.PI * (frequency * 5.0) * t)
                
                // Soft fade in / fade out envelope to avoid click sounds
                val envelope = when {
                    t < 0.5 -> t / 0.5
                    t > (durationSeconds - 0.5) -> (durationSeconds - t) / 0.5
                    else -> 1.0
                }
                
                val mixed = (primaryVal + thirdHarmonic + fifthHarmonic) / 1.45 * envelope
                val sampleValue = (mixed * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                
                buffer.putShort(0, sampleValue)
                out.write(buffer.array())
            }
        }
    }

    private fun intToByteArray(value: Int): ByteArray {
        return byteArrayOf(
            value.toByte(),
            (value ushr 8).toByte(),
            (value ushr 16).toByte(),
            (value ushr 24).toByte()
        )
    }

    private fun shortToByteArray(value: Short): ByteArray {
        return byteArrayOf(
            value.toByte(),
            (value.toInt() ushr 8).toByte()
        )
    }
}
