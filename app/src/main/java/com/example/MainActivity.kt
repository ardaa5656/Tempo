package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.model.EqualizerPreset
import com.example.data.model.Playlist
import com.example.data.model.Song
import androidx.compose.foundation.BorderStroke
import com.example.service.PlayerRepeatMode
import com.example.ui.MainViewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                MainScreen(viewModel = viewModel)
            }
        }
    }
}

@Composable
fun MainScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    // Nav State
    var currentTab by remember { mutableStateOf(0) } // 0: Library, 1: Playlists, 2: Now Playing, 3: EQ / Settings
    var activeLibrarySubTab by remember { mutableStateOf(0) } // 0: All Songs, 1: Artists, 2: Albums

    // Current playlist being viewed in a modal/expandable dialog
    var selectedPlaylistForDetail by remember { mutableStateOf<Playlist?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var playlistNameInput by remember { mutableStateOf("") }
    var showAddToPlaylistDialogForSong by remember { mutableStateOf<Song?>(null) }
    var songToEditMetadata by remember { mutableStateOf<Song?>(null) }

    // Sliding Full Player Overlay State (if user is on another tab but taps/swipes up the mini-player)
    var isFullPlayerExpanded by remember { mutableStateOf(false) }

    // Observe flows from ViewModel
    val songs by viewModel.allSongs.collectAsState()
    val favoriteSongs by viewModel.favoriteSongs.collectAsState()
    val playlistsList by viewModel.playlists.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val scanResultCount by viewModel.scanResultCount.collectAsState()

    val currentSong by viewModel.currentSong.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val playbackProgress by viewModel.playbackProgress.collectAsState()
    val currentTrackList by viewModel.currentTrackList.collectAsState()
    val isShuffle by viewModel.isShuffle.collectAsState()
    val repeatMode by viewModel.repeatMode.collectAsState()
    val eqEnabled by viewModel.eqEnabled.collectAsState()
    val eqGains by viewModel.eqGains.collectAsState()
    val selectedPresetName by viewModel.selectedPresetName.collectAsState()
    val sleepTimerMinutesLeft by viewModel.sleepTimerMinutesLeft.collectAsState()
    val playbackSpeed by viewModel.playbackSpeed.collectAsState()
    val bassBoostStrength by viewModel.bassBoostStrength.collectAsState()
    val virtualizerStrength by viewModel.virtualizerStrength.collectAsState()
    val fadeEnabled by viewModel.fadeEnabled.collectAsState()

    // Permissions Request
    val permissionsToRequest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val audioGranted = permissions[Manifest.permission.READ_MEDIA_AUDIO] == true ||
                           permissions[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        if (audioGranted) {
            viewModel.scanSongs()
            Toast.makeText(context, "Storage scanner initiated", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Permission denied. Try adding offline demo tracks instead!", Toast.LENGTH_LONG).show()
        }
    }

    // Trigger scan on startup if has files or permissions
    LaunchedEffect(Unit) {
        val hasPermission = permissionsToRequest.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (hasPermission) {
            viewModel.scanSongs()
        } else {
            // Auto generate demo files so user has instant beautiful music output immediately in the browser
            viewModel.generateDemoTracks()
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .testTag("main_scaffold"),
        bottomBar = {
            Column {
                // Persistent Mini Player if a song is loaded (even when not playing, showing progress)
                if (currentSong != null && !isFullPlayerExpanded) {
                    MiniPlayer(
                        song = currentSong!!,
                        isPlaying = isPlaying,
                        progress = playbackProgress,
                        onPlayPauseToggle = { viewModel.togglePlayPause() },
                        onExpandPlayer = { isFullPlayerExpanded = true }
                    )
                }
                
                // M3 bottom navigation bar with glow style
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.background,
                    tonalElevation = 8.dp,
                    modifier = Modifier.border(1.dp, Brush.horizontalGradient(
                        listOf(Color.Transparent, MaterialTheme.colorScheme.primary.copy(alpha = 0.15f), Color.Transparent)
                    ), RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                ) {
                    val tabs = listOf(
                        NavigationItem("Kütüphane", Icons.Default.QueueMusic),
                        NavigationItem("Çalma Listeleri", Icons.Default.PlaylistPlay),
                        NavigationItem("Şimdi Çalan", Icons.Default.Album),
                        NavigationItem("Ses Efektleri", Icons.Default.Equalizer)
                    )
                    
                    tabs.forEachIndexed { index, item ->
                        NavigationBarItem(
                            selected = currentTab == index,
                            onClick = {
                                currentTab = index
                                if (index == 2) {
                                    isFullPlayerExpanded = true
                                } else {
                                    isFullPlayerExpanded = false
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                unselectedIconColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                unselectedTextColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.background,
                            Color(0xFF030712)
                        )
                    )
                )
                .padding(innerPadding)
        ) {
            // Main Content Area Depending on Selected Tab
            when (currentTab) {
                0 -> {
                    LibraryScreen(
                        songs = songs,
                        isScanning = isScanning,
                        activeLibrarySubTab = activeLibrarySubTab,
                        onSubTabChanged = { activeLibrarySubTab = it },
                        onSongPlay = { song -> viewModel.playSong(song, songs) },
                        onGenerateSamples = { viewModel.generateDemoTracks() },
                        onRequestPermissions = {
                            permissionLauncher.launch(permissionsToRequest)
                        },
                        currentSongId = currentSong?.id,
                        onAddToPlaylist = { showAddToPlaylistDialogForSong = it },
                        onEditSong = { songToEditMetadata = it }
                    )
                }
                1 -> {
                    PlaylistsScreen(
                        playlists = playlistsList,
                        songs = songs,
                        favoriteSongs = favoriteSongs,
                        recentlyPlayed = songs.sortedByDescending { it.lastPlayed }.filter { it.lastPlayed > 0 },
                        mostPlayed = songs.sortedByDescending { it.playCount }.filter { it.playCount > 0 },
                        onCreatePlaylistClick = { showCreatePlaylistDialog = true },
                        onDeletePlaylist = { viewModel.deletePlaylist(it.id) },
                        onPlaylistClick = { selectedPlaylistForDetail = it },
                        onSongPlay = { song, list -> viewModel.playSong(song, list) }
                    )
                }
                2 -> {
                    // Falls through or displays a nice indicator when expanding
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "Tap Mini Player, or swipe up to view the full screen player controls.",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(32.dp)
                        )
                    }
                    LaunchedEffect(Unit) { isFullPlayerExpanded = true }
                }
                3 -> {
                    EqualizerAndSettingsScreen(
                        eqEnabled = eqEnabled,
                        eqGains = eqGains,
                        selectedPresetName = selectedPresetName,
                        presets = viewModel.presetList,
                        sleepTimerMinutesLeft = sleepTimerMinutesLeft,
                        bassBoostStrength = bassBoostStrength,
                        virtualizerStrength = virtualizerStrength,
                        fadeEnabled = fadeEnabled,
                        onEqToggle = { viewModel.setEqEnabled(it) },
                        onBandLevelChange = { band, valDb -> viewModel.updateBandGain(band, valDb) },
                        onApplyPreset = { viewModel.applyPreset(it) },
                        onSetSleepTimer = { viewModel.setSleepTimer(it) },
                        onCancelSleepTimer = { viewModel.cancelSleepTimer() },
                        onBassBoostChange = { viewModel.setBassBoostStrength(it) },
                        onVirtualizerChange = { viewModel.setVirtualizerStrength(it) },
                        onFadeEnabledToggle = { viewModel.setFadeEnabled(it) }
                    )
                }
            }

            // Playlist Detail Panel (Expanded Sheet overlay style)
            if (selectedPlaylistForDetail != null) {
                PlaylistDetailSheet(
                    playlist = selectedPlaylistForDetail!!,
                    allSongs = songs,
                    onDismiss = { selectedPlaylistForDetail = null },
                    onPlaySongInPlaylist = { song, plist -> viewModel.playSong(song, plist) },
                    onRemoveSong = { playlistId, songId -> viewModel.removeSongFromPlaylist(playlistId, songId) }
                )
            }

            // Sliding Full Player (Now Playing) Overlay Screen covering the whole viewport
            AnimatedVisibility(
                visible = isFullPlayerExpanded && currentSong != null,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
            ) {
                currentSong?.let { song ->
                    FullPlayerScreen(
                        song = song,
                        isPlaying = isPlaying,
                        progress = playbackProgress,
                        isShuffle = isShuffle,
                        repeatMode = repeatMode,
                        playbackSpeed = playbackSpeed,
                        onSpeedChange = { viewModel.setPlaybackSpeed(it) },
                        onLyricsSave = { viewModel.updateSongLyrics(song.id, it) },
                        onPlayPauseToggle = { viewModel.togglePlayPause() },
                        onNext = { viewModel.playNext() },
                        onPrevious = { viewModel.playPrevious() },
                        onSeek = { viewModel.seekTo(it) },
                        onShuffleToggle = { viewModel.toggleShuffle() },
                        onRepeatToggle = { viewModel.toggleRepeatMode() },
                        onFavoriteToggle = { viewModel.toggleFavorite(song) },
                        onClose = {
                            isFullPlayerExpanded = false
                            if (currentTab == 2) {
                                currentTab = 0 // return to Library
                            }
                        }
                    )
                }
            }

            // Edit Song Metadata Dialog
            if (songToEditMetadata != null) {
                EditSongMetadataDialog(
                    song = songToEditMetadata!!,
                    onSave = { title, artist, album ->
                        viewModel.updateSongMetadata(songToEditMetadata!!.id, title, artist, album)
                        songToEditMetadata = null
                        Toast.makeText(context, "Şarkı bilgileri güncellendi", Toast.LENGTH_SHORT).show()
                    },
                    onDismiss = { songToEditMetadata = null }
                )
            }

            // Add To Playlist Dialog
            if (showAddToPlaylistDialogForSong != null) {
                AlertDialog(
                    onDismissRequest = { showAddToPlaylistDialogForSong = null },
                    title = { Text("Çalma Listesine Ekle", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
                    text = {
                        Column {
                            if (playlistsList.isEmpty()) {
                                Text("Henüz çalma listesi oluşturulmadı. Yeni bir tane oluşturmak için Çalma Listeleri sekmesine gidin.")
                            } else {
                                LazyColumn(modifier = Modifier.heightIn(max = 240.dp)) {
                                    items(playlistsList) { playlist ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    viewModel.addSongToPlaylist(playlist.id, showAddToPlaylistDialogForSong!!.id)
                                                    showAddToPlaylistDialogForSong = null
                                                    Toast.makeText(context, "${playlist.name} listesine eklendi", Toast.LENGTH_SHORT).show()
                                                }
                                                .padding(vertical = 12.dp, horizontal = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Text(playlist.name, fontSize = 16.sp, color = MaterialTheme.colorScheme.onBackground)
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showAddToPlaylistDialogForSong = null }) {
                            Text("Kapat", color = MaterialTheme.colorScheme.primary)
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.surface
                )
            }

            // New Playlist Creation Dialog
            if (showCreatePlaylistDialog) {
                AlertDialog(
                    onDismissRequest = { showCreatePlaylistDialog = false },
                    title = { Text("Yeni Çalma Listesi", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
                    text = {
                        OutlinedTextField(
                            value = playlistNameInput,
                            onValueChange = { playlistNameInput = it },
                            label = { Text("Çalma Listesi Adı") },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedTextColor = MaterialTheme.colorScheme.onBackground,
                                unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("playlist_name_field")
                        )
                    },
                    confirmButton = {
                        Button(
                            modifier = Modifier.testTag("submit_button"),
                            onClick = {
                                if (playlistNameInput.isNotEmpty()) {
                                    viewModel.createPlaylist(playlistNameInput)
                                    playlistNameInput = ""
                                    showCreatePlaylistDialog = false
                                    Toast.makeText(context, "Çalma listesi oluşturuldu", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Text("Oluştur")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showCreatePlaylistDialog = false }) {
                            Text("İptal", color = MaterialTheme.colorScheme.primary)
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.surface
                )
            }
        }
    }
}

data class NavigationItem(val label: String, val icon: ImageVector)

// --- LIBRARY / DASHBOARD TAB ---
@Composable
fun LibraryScreen(
    songs: List<Song>,
    isScanning: Boolean,
    activeLibrarySubTab: Int,
    onSubTabChanged: (Int) -> Unit,
    onSongPlay: (Song) -> Unit,
    onGenerateSamples: () -> Unit,
    onRequestPermissions: () -> Unit,
    currentSongId: Long?,
    onAddToPlaylist: (Song) -> Unit,
    onEditSong: (Song) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // App Premium Header with search and scan button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "TEMPO",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 4.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "HI-FI ÇEVRİMDIŞI SİSTEM",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                )
            }
            
            // Neon Refresh / Scan Button
            IconButton(
                onClick = { onRequestPermissions() },
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f), CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f), CircleShape)
            ) {
                if (isScanning) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = "Dosyaları Tara", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // Sub-tabs headers Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .background(Color(0x33FFFFFF), RoundedCornerShape(12.dp))
                .padding(4.dp)
        ) {
            val subTabs = listOf("Şarkılar", "Sanatçılar", "Albümler")
            subTabs.forEachIndexed { i, title ->
                val isSel = activeLibrarySubTab == i
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSel) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent)
                        .clickable { onSubTabChanged(i) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = title,
                        fontSize = 13.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                    )
                }
            }
        }

        // Main Library Body
        if (songs.isEmpty() && !isScanning) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Ses dosyası bulunamadı",
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Yerel cihazınızdaki müzikleri taratmak için izin verebilir veya anında müzik kalitesini test etmek için hazır sentezleyici demo parçaları yükleyebilirsiniz!",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(32.dp))
                
                Button(
                    onClick = { onRequestPermissions() },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Depolamayı İzin Ver & Tara", color = Color.Black, fontWeight = FontWeight.Bold)
                }
                
                Spacer(modifier = Modifier.height(12.dp))
                
                OutlinedButton(
                    onClick = { onGenerateSamples() },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(100.dp))
                ) {
                    Text("Hazır Çevrimdışı Demo Şarkıları Yükle")
                }
            }
        } else {
            Box(modifier = Modifier.weight(1f)) {
                when (activeLibrarySubTab) {
                    0 -> { // All Songs
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            items(songs) { song ->
                                SongItemRow(
                                    song = song,
                                    isPlayingThis = currentSongId == song.id,
                                    onClick = { onSongPlay(song) },
                                    onAddClick = { onAddToPlaylist(song) },
                                    onEditClick = { onEditSong(song) }
                                )
                            }
                        }
                    }
                    1 -> { // Artists
                        val artistGroups = songs.groupBy { it.artist }
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            items(artistGroups.keys.toList()) { artist ->
                                val artistSongs = artistGroups[artist] ?: emptyList()
                                CategoryItemRow(
                                    title = artist,
                                    subtext = "${artistSongs.size} tracks",
                                    icon = Icons.Default.Person,
                                    onClick = {
                                        // Play first song of artist
                                        if (artistSongs.isNotEmpty()) {
                                            onSongPlay(artistSongs.first())
                                        }
                                    }
                                )
                            }
                        }
                    }
                    2 -> { // Albums
                        val albumGroups = songs.groupBy { it.album }
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            items(albumGroups.keys.toList()) { album ->
                                val albumSongs = albumGroups[album] ?: emptyList()
                                val artistName = albumSongs.firstOrNull()?.artist ?: "Various Artists"
                                CategoryItemRow(
                                    title = album,
                                    subtext = "$artistName • ${albumSongs.size} tracks",
                                    icon = Icons.Default.Album,
                                    onClick = {
                                        if (albumSongs.isNotEmpty()) {
                                            onSongPlay(albumSongs.first())
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
            // Ad banner removed for premium build
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
fun SongItemRow(
    song: Song,
    isPlayingThis: Boolean,
    onClick: () -> Unit,
    onAddClick: () -> Unit,
    onEditClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable { onClick() }
            .testTag("song_item_card"),
        colors = CardDefaults.cardColors(
            containerColor = if (isPlayingThis) MaterialTheme.colorScheme.primary.copy(alpha = 0.07f) else MaterialTheme.colorScheme.surface.copy(alpha = 0.2f)
        ),
        shape = RoundedCornerShape(12.dp),
        border = if (isPlayingThis) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Neon cover placeholder
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        Brush.radialGradient(
                            listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.3f), Color.Transparent)
                        )
                    )
                    .border(
                        1.dp,
                        if (isPlayingThis) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.1f),
                        RoundedCornerShape(8.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isPlayingThis) {
                    val transition = rememberInfiniteTransition()
                    val pulse by transition.animateFloat(
                        initialValue = 0.6f, targetValue = 1.3f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(800, easing = LinearEasing),
                            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                        )
                    )
                    Icon(
                        Icons.Default.Equalizer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.scale(pulse)
                    )
                } else {
                    Icon(
                        Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                    )
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isPlayingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${song.artist} • ${song.album}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = song.durationText,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            IconButton(onClick = { onEditClick() }) {
                Icon(
                    Icons.Default.Edit,
                    contentDescription = "Düzenle",
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                    modifier = Modifier.size(18.dp)
                )
            }

            IconButton(onClick = { onAddClick() }) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "Add to playlist",
                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun CategoryItemRow(
    title: String,
    subtext: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable { onClick() },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.2f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.05f), CircleShape)
                    .padding(8.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(2.dp))
                Text(subtext, fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f))
            }
        }
    }
}


// --- PLAYLISTS TAB SCREEN ---
@Composable
fun PlaylistsScreen(
    playlists: List<Playlist>,
    songs: List<Song>,
    favoriteSongs: List<Song>,
    recentlyPlayed: List<Song>,
    mostPlayed: List<Song>,
    onCreatePlaylistClick: () -> Unit,
    onDeletePlaylist: (Playlist) -> Unit,
    onPlaylistClick: (Playlist) -> Unit,
    onSongPlay: (Song, List<Song>) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp)
    ) {
        item {
            Text("ÇALMA LİSTELERİ", fontSize = 20.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary, letterSpacing = 2.sp)
            Spacer(modifier = Modifier.height(16.dp))
        }

        // Horizontal Row of Smart/Dynamic Playlists: Favorites, Recently Played, Most Played
        item {
            Text("HAZIR SİSTEM LİSTELERİ", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f), letterSpacing = 1.sp)
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Favorites
                Box(modifier = Modifier.weight(1f)) {
                    SmartPlaylistCard(
                        title = "Favoriler",
                        count = favoriteSongs.size,
                        gradient = Brush.verticalGradient(listOf(Color(0xFFFF3366), Color(0xFFFF80A0))),
                        icon = Icons.Default.Favorite,
                        onClick = {
                            if (favoriteSongs.isNotEmpty()) {
                                onPlaylistClick(Playlist(id = -99, name = "Favoriler", songIds = favoriteSongs.map { it.id }))
                            } else {
                                onPlaylistClick(Playlist(id = -99, name = "Favoriler", songIds = emptyList()))
                            }
                        }
                    )
                }

                // Recent
                Box(modifier = Modifier.weight(1f)) {
                    SmartPlaylistCard(
                        title = "Son Dinlenenler",
                        count = recentlyPlayed.size,
                        gradient = Brush.verticalGradient(listOf(Color(0xFF3366FF), Color(0xFF80A0FF))),
                        icon = Icons.Default.Timer,
                        onClick = {
                            onPlaylistClick(Playlist(id = -98, name = "Son Dinlenenler", songIds = recentlyPlayed.map { it.id }))
                        }
                    )
                }

                // Most Played
                Box(modifier = Modifier.weight(1f)) {
                    SmartPlaylistCard(
                        title = "En Çok Çalınanlar",
                        count = mostPlayed.size,
                        gradient = Brush.verticalGradient(listOf(Color(0xFF33FF99), Color(0xFF80FFA0))),
                        icon = Icons.Default.Equalizer,
                        onClick = {
                            onPlaylistClick(Playlist(id = -97, name = "En Çok Çalınanlar", songIds = mostPlayed.map { it.id }))
                        }
                    )
                }
            }
        }

        // Custom User Playlists
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "ÇALMA LİSTELERİNİZ",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                    letterSpacing = 1.sp
                )
                TextButton(
                    onClick = onCreatePlaylistClick,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Ekle", fontWeight = FontWeight.Bold)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (playlists.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.1f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Henüz çalma listesi oluşturulmadı", fontSize = 14.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f))
                    }
                }
            }
        } else {
            items(playlists) { playlist ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                        .clickable { onPlaylistClick(playlist) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.QueueMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(36.dp)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                                .padding(8.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column {
                            Text(playlist.name, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text("${playlist.songIds.size} Parça", fontSize = 12.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f))
                        }
                    }

                    IconButton(onClick = { onDeletePlaylist(playlist) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete Playlist", tint = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f))
                    }
                }
            }
        }
    }
}

@Composable
fun SmartPlaylistCard(
    title: String,
    count: Int,
    gradient: Brush,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(110.dp)
            .clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(gradient)
                .padding(12.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .background(Color.White.copy(alpha = 0.2f), CircleShape)
                        .padding(6.dp)
                ) {
                    Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }

                Column {
                    Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black)
                    Text("$count Parça", color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}


// --- ACTIVE PLAYLIST DETAIL OVERLAY ---
@Composable
fun PlaylistDetailSheet(
    playlist: Playlist,
    allSongs: List<Song>,
    onDismiss: () -> Unit,
    onPlaySongInPlaylist: (Song, List<Song>) -> Unit,
    onRemoveSong: (Long, Long) -> Unit
) {
    // Map playlist songIds to actual Song domain object
    val playlistSongs = remember(playlist, allSongs) {
        playlist.songIds.mapNotNull { id -> allSongs.find { it.id == id } }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.8f))
            .clickable { onDismiss() } // dismiss touch outside
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .align(Alignment.BottomCenter)
                .clickable(enabled = false) {} , // avoid dismissing click on sheet
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header of playlist
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(playlist.name, fontSize = 22.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
                        Text("${playlistSongs.size} tracks total", fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f))
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Close Detail", modifier = Modifier.scale(1.4f))
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))

                if (playlistSongs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("No songs in this playlist currently.", color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f))
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(16.dp)
                    ) {
                        items(playlistSongs) { song ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                                    .clickable { onPlaySongInPlaylist(song, playlistSongs) }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(song.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(song.artist, fontSize = 11.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f))
                                    }
                                }
                                
                                // Delete / Remove from Playlist button (only for user playlists, not smart ones like Favorites)
                                if (playlist.id >= 0) {
                                    IconButton(onClick = { onRemoveSong(playlist.id, song.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Remove", tint = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


// --- PERSISTENT MINI PLAYER VIEW ---
@Composable
fun MiniPlayer(
    song: Song,
    isPlaying: Boolean,
    progress: Long,
    onPlayPauseToggle: () -> Unit,
    onExpandPlayer: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
            .clickable { onExpandPlayer() }
            .testTag("mini_player_surface"),
        colors = CardDefaults.cardColors(containerColor = Color(0xCC1E293B)), // Glass acrylic blend
        shape = RoundedCornerShape(16.dp)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Circular artwork with rotative animation if playing
                val infiniteTransition = rememberInfiniteTransition()
                val rotationAngle by infiniteTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(12000, easing = LinearEasing),
                        repeatMode = androidx.compose.animation.core.RepeatMode.Restart
                    )
                )
                
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .rotate(if (isPlaying) rotationAngle else 0f)
                        .clip(CircleShape)
                        .background(Brush.radialGradient(listOf(Color(0xFFFF255E), Color(0xFF00FFCC))))
                        .padding(1.dp)
                        .clip(CircleShape)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Album, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = song.artist,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onPlayPauseToggle,
                    modifier = Modifier.testTag("play_pause_button")
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Play or Pause",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.scale(1.2f)
                    )
                }
            }

            // Glowing Mini horizontal progress bar representing exact track position
            val pctFraction = if (song.duration > 0) progress.toFloat() / song.duration else 0f
            LinearProgressIndicator(
                progress = { pctFraction.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.White.copy(alpha = 0.1f)
            )
        }
    }
}


// --- FULL SCREEN NOW PLAYING CONTROLLER ---
@Composable
fun FullPlayerScreen(
    song: Song,
    isPlaying: Boolean,
    progress: Long,
    isShuffle: Boolean,
    repeatMode: PlayerRepeatMode,
    playbackSpeed: Float,
    onSpeedChange: (Float) -> Unit,
    onLyricsSave: (String) -> Unit,
    onPlayPauseToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onShuffleToggle: () -> Unit,
    onRepeatToggle: () -> Unit,
    onFavoriteToggle: () -> Unit,
    onClose: () -> Unit
) {
    var showLyricsSheet by remember { mutableStateOf(false) }
    val durationText = song.durationText
    
    // Calculation of seek minutes
    val progressSec = progress / 1000
    val progressMinText = String.format("%02d:%02d", progressSec / 60, progressSec % 60)

    // CD rotation animation
    val infiniteTransition = rememberInfiniteTransition()
    val rotationAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(14000, easing = LinearEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Restart
        )
    )

    val primaryColor = MaterialTheme.colorScheme.primary

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // App controls top row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Minimize Player", modifier = Modifier.scale(1.4f))
            }

            Text(
                "ŞİMDİ ÇALAN",
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
                color = MaterialTheme.colorScheme.primary
            )

            IconButton(onClick = onFavoriteToggle) {
                Icon(
                    if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Favorilere Ekle",
                    tint = if (song.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                )
            }
        }

        // Circular album disk body with glow and rotating animation
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            // Dynamic premium neon glowing halo visualizer (pulsing circles & spectrogram bars)
            val bassPulse by infiniteTransition.animateFloat(
                initialValue = 0.95f,
                targetValue = 1.35f,
                animationSpec = infiniteRepeatable(
                    animation = tween(700, easing = FastOutSlowInEasing),
                    repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                )
            )
            val midPulse by infiniteTransition.animateFloat(
                initialValue = 0.98f,
                targetValue = 1.25f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1100, easing = LinearEasing),
                    repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                )
            )
            val rotationSlow by infiniteTransition.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(22000, easing = LinearEasing),
                    repeatMode = androidx.compose.animation.core.RepeatMode.Restart
                )
            )

            Canvas(modifier = Modifier.size(320.dp).rotate(rotationSlow)) {
                val centerPt = center
                val baseRadius = size.width / 2.3f
                
                if (isPlaying) {
                    drawCircle(
                        color = primaryColor.copy(alpha = 0.04f * bassPulse),
                        radius = baseRadius * bassPulse,
                        style = Stroke(width = 30f)
                    )
                    val barCount = 48
                    val rawFrequencies = listOf(1.1f, 1.25f, 1.05f, 1.3f, 1.15f, 1.2f, 1.35f, 1.1f)
                    for (i in 0 until barCount) {
                        val angle = (i * (360f / barCount)) * (Math.PI / 180f)
                        val freqIndex = i % rawFrequencies.size
                        val targetFreq = rawFrequencies[freqIndex]
                        
                        val factor = if (isPlaying) (1f + (targetFreq - 1f) * (midPulse - 0.98f) * 4f) else 1f
                        val startRad = baseRadius - 10f
                        val endRad = baseRadius + (12f * factor)
                        
                        val startX = (centerPt.x + Math.cos(angle) * startRad).toFloat()
                        val startY = (centerPt.y + Math.sin(angle) * startRad).toFloat()
                        val endX = (centerPt.x + Math.cos(angle) * endRad).toFloat()
                        val endY = (centerPt.y + Math.sin(angle) * endRad).toFloat()
                        
                        drawLine(
                            color = primaryColor.copy(alpha = 0.4f * factor.coerceAtMost(1.5f)),
                            start = androidx.compose.ui.geometry.Offset(startX, startY),
                            end = androidx.compose.ui.geometry.Offset(endX, endY),
                            strokeWidth = 3f,
                            pathEffect = androidx.compose.ui.graphics.PathEffect.cornerPathEffect(4f)
                        )
                    }
                } else {
                    drawCircle(
                        color = primaryColor.copy(alpha = 0.15f),
                        radius = baseRadius,
                        style = Stroke(width = 2f)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(280.dp)
                    .rotate(if (isPlaying) rotationAngle else 0f)
                    .clip(CircleShape)
                    .background(
                        Brush.sweepGradient(
                            listOf(
                                Color(0xFF0F172A),
                                Color(0xFFFF255E),
                                Color(0xFF1E293B),
                                Color(0xFF00FFCC),
                                Color(0xFF0F172A)
                            )
                        )
                    )
                    .border(2.dp, Color.White.copy(alpha = 0.1f), CircleShape)
                    .padding(12.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF030712)),
                contentAlignment = Alignment.Center
            ) {
                // Inner vinyl ridges Lines
                Canvas(modifier = Modifier.fillMaxSize()) {
                    for (r in 40..100 step 15) {
                        drawCircle(
                            color = Color.White.copy(alpha = 0.03f),
                            radius = r.dp.toPx(),
                            style = Stroke(width = 1f)
                        )
                    }
                }

                // Vinyl center core
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color.Black)
                        .border(4.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Album,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }

        // Track Artist & Title Text Block
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = song.title,
                fontSize = 22.sp,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = song.artist,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = song.album,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Seeking Bar & Progress Block
        Column(modifier = Modifier.fillMaxWidth()) {
            val progressVal = if (song.duration > 0) progress.toFloat() else 0f
            Slider(
                value = progressVal,
                onValueChange = { onSeek(it.toLong()) },
                valueRange = 0f..song.duration.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = Color.White.copy(alpha = 0.15f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("song_seek_slider")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(progressMinText, fontSize = 11.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f))
                Text(durationText, fontSize = 11.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f))
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Action Core Controls row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Shuffle
            IconButton(onClick = onShuffleToggle) {
                Icon(
                    Icons.Default.Shuffle,
                    contentDescription = "Karıştır Modu",
                    tint = if (isShuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                    modifier = Modifier.scale(1.1f)
                )
            }

            // Skip Prev
            IconButton(
                onClick = onPrevious,
                modifier = Modifier.testTag("prev_button")
            ) {
                Icon(
                    Icons.Default.SkipPrevious,
                    contentDescription = "Önceki Şarkı",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.scale(1.5f)
                )
            }

            // Central Play Pause Neon Pill Circle
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                            )
                        )
                    )
                    .clickable { onPlayPauseToggle() }
                    .testTag("play_pause_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Oynat / Duraklat",
                    tint = Color.Black,
                    modifier = Modifier.scale(1.8f)
                )
            }

            // Skip Next
            IconButton(
                onClick = onNext,
                modifier = Modifier.testTag("next_button")
            ) {
                Icon(
                    Icons.Default.SkipNext,
                    contentDescription = "Sonraki Şarkı",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.scale(1.5f)
                )
            }

            // Repeat Modes Toggle
            IconButton(onClick = onRepeatToggle) {
                val repeatIcon = when (repeatMode) {
                    PlayerRepeatMode.ONE -> Icons.Default.RepeatOne
                    else -> Icons.Default.Repeat
                }
                val tintColor = when (repeatMode) {
                    PlayerRepeatMode.OFF -> MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f)
                    else -> MaterialTheme.colorScheme.primary
                }
                Icon(
                    repeatIcon,
                    contentDescription = "Tekrar Modu",
                    tint = tintColor,
                    modifier = Modifier.scale(1.1f)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Playback Speed Slider & Display Row
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Speed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Oynatma Hızı: ${String.format("%.2f", playbackSpeed)}x",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(MaterialTheme.colorScheme.primary, Color(0xFFEA580C))
                            )
                        )
                        .clickable { showLyricsSheet = true }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "Şarkı Sözleri",
                        color = Color.Black,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Slider(
                value = playbackSpeed,
                onValueChange = onSpeedChange,
                valueRange = 0.5f..2.0f,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = Color.White.copy(alpha = 0.12f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
    }

    if (showLyricsSheet) {
        LyricsSheet(
            song = song,
            onSaveLyrics = onLyricsSave,
            onDismiss = { showLyricsSheet = false }
        )
    }
}


// --- EQUALIZER & SETTINGS TAB SCREEN ---
@Composable
fun EqualizerAndSettingsScreen(
    eqEnabled: Boolean,
    eqGains: List<Float>,
    selectedPresetName: String,
    presets: List<EqualizerPreset>,
    sleepTimerMinutesLeft: Int?,
    bassBoostStrength: Float,
    virtualizerStrength: Float,
    fadeEnabled: Boolean,
    onEqToggle: (Boolean) -> Unit,
    onBandLevelChange: (Int, Float) -> Unit,
    onApplyPreset: (EqualizerPreset) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onCancelSleepTimer: () -> Unit,
    onBassBoostChange: (Float) -> Unit,
    onVirtualizerChange: (Float) -> Unit,
    onFadeEnabledToggle: (Boolean) -> Unit
) {
    var timerSliderMins by remember { mutableFloatStateOf(0f) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp)
    ) {
        // Premium EQ panel header
        item {
            Spacer(modifier = Modifier.height(8.dp))
        }

        item {
            Text("SES AYARLARI & PROSES", fontSize = 20.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary, letterSpacing = 2.sp)
            Spacer(modifier = Modifier.height(16.dp))
        }

        // Equalizer Toggle Switch Row
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("5-Bant Grafik Ekolayzır", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("Ses frekans bantlarını manuel ayarlayın", fontSize = 12.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f))
                }
                Switch(
                    checked = eqEnabled,
                    onCheckedChange = { onEqToggle(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.primary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                    )
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        // Horizontal Preset selection chips
        if (eqEnabled) {
            item {
                Text("HAZIR SES MODLARI", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f), letterSpacing = 1.sp)
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(presets) { preset ->
                        val isSelected = selectedPresetName == preset.name
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.2f))
                                .border(1.dp, if (isSelected) Color.Transparent else MaterialTheme.colorScheme.primary.copy(alpha = 0.2f), RoundedCornerShape(100.dp))
                                .clickable { onApplyPreset(preset) }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                preset.name,
                                color = if (isSelected) Color.Black else MaterialTheme.colorScheme.onBackground,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            // 5 frequency decibel bands (60Hz, 230Hz, 910Hz, 4kHz, 14kHz)
            item {
                Text("FREKANS KONTROLLERİ", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f), letterSpacing = 1.sp)
                Spacer(modifier = Modifier.height(8.dp))
            }

            val bands = listOf("60 Hz\n(Bass)", "230 Hz\n(Sub-Mid)", "910 Hz\n(Mids)", "4 kHz\n(Treble)", "14 kHz\n(Highs)")
            items(5) { index ->
                val gain = eqGains.getOrElse(index) { 0.0f }
                val label = bands[index]
                
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.1f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                            modifier = Modifier.width(72.dp),
                            lineHeight = 14.sp
                        )
                        
                        Slider(
                            value = gain,
                            onValueChange = { onBandLevelChange(index, it) },
                            valueRange = -15f..15f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Color.White.copy(alpha = 0.1f)
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        
                        Text(
                            text = String.format("%+.1fdB", gain),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(62.dp),
                            textAlign = TextAlign.End
                        )
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(24.dp)) }
        }

        // Premium Studio Pro DSP effects (Bass Boost, Virtualizer, Smart DJ Crossfade controllers)
        item {
            Text("PREMIUM STUDIO PRO SES KONTROLLERİ (DSP)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, letterSpacing = 1.sp)
            Spacer(modifier = Modifier.height(10.dp))
            
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                // Feature 1: Bass Boost Controller
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Mega Bass Booster", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                        Text("Düşük frekans bas seslerini analog amplifikatör gibi güçlendirir", fontSize = 11.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f))
                    }
                    Text(
                        text = "${bassBoostStrength.toInt()}%",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = bassBoostStrength,
                    onValueChange = onBassBoostChange,
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = Color.White.copy(alpha = 0.1f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                
                Spacer(modifier = Modifier.height(16.dp))

                // Feature 2: Spatial Virtualizer Controller
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("3D Spasyal Sanallaştırıcı", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                        Text("Geniş sahne oda efektiyle ses dünyasını sanallaştırır", fontSize = 11.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f))
                    }
                    Text(
                        text = "${virtualizerStrength.toInt()}%",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = virtualizerStrength,
                    onValueChange = onVirtualizerChange,
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = Color.White.copy(alpha = 0.1f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Feature 3: Smart DJ Crossfade Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Smart DJ Crossfade", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                        Text("Parçalar arası yumuşak ses geçiş efekti sağlar", fontSize = 11.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f))
                    }
                    Switch(
                        checked = fadeEnabled,
                        onCheckedChange = onFadeEnabledToggle,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.primary,
                            checkedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                        )
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }

        // Sleep Timer Block
        item {
            Text("UYKU ZAMANLAYICISI", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f), letterSpacing = 1.sp)
            Spacer(modifier = Modifier.height(12.dp))
            
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                if (sleepTimerMinutesLeft != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Zamanlayıcı Aktif: $sleepTimerMinutesLeft dk kaldı",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        
                        Button(
                            onClick = onCancelSleepTimer,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f), contentColor = MaterialTheme.colorScheme.tertiary)
                        ) {
                            Text("Durdur")
                        }
                    }
                } else {
                    Text(
                        text = "Belirtilen süre sonunda oynatmayı otomatik olarak kapatır.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Slider(
                        value = timerSliderMins,
                        onValueChange = { timerSliderMins = it },
                        valueRange = 0f..120f,
                        steps = 23, // increments of 5 minutes up to 120
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.1f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (timerSliderMins.toInt() == 0) "Devre Dışı" else "${timerSliderMins.toInt()} dakika",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        
                        Button(
                            onClick = {
                                if (timerSliderMins.toInt() > 0) {
                                    onSetSleepTimer(timerSliderMins.toInt())
                                }
                            },
                            enabled = timerSliderMins.toInt() > 0,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = Color.Black)
                        ) {
                            Text("Zamanlayıcıyı Kur", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(30.dp))
        }
    }
}

// --- METADATA EDITOR DIALOG (Feature 3) ---
@Composable
fun EditSongMetadataDialog(
    song: Song,
    onSave: (title: String, artist: String, album: String) -> Unit,
    onDismiss: () -> Unit
) {
    var titleInput by remember { mutableStateOf(song.title) }
    var artistInput by remember { mutableStateOf(song.artist) }
    var albumInput by remember { mutableStateOf(song.album) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Şarkı Bilgilerini Düzenle",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Bu şarkının yerel başlık, sanatçı ve albüm etiketlerini düzenleyin.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                )

                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    label = { Text("Şarkı Adı") },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onBackground,
                        unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("edit_title_field")
                )

                OutlinedTextField(
                    value = artistInput,
                    onValueChange = { artistInput = it },
                    label = { Text("Sanatçı") },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onBackground,
                        unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("edit_artist_field")
                )

                OutlinedTextField(
                    value = albumInput,
                    onValueChange = { albumInput = it },
                    label = { Text("Albüm") },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onBackground,
                        unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("edit_album_field")
                )
            }
        },
        confirmButton = {
            Button(
                modifier = Modifier.testTag("metadata_save_btn"),
                onClick = {
                    onSave(titleInput, artistInput, albumInput)
                }
            ) {
                Text("Kaydet", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("İptal", color = MaterialTheme.colorScheme.primary)
            }
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

// --- LYRICS SHEET VIEW & EDIT (Feature 1) ---
@Composable
fun LyricsSheet(
    song: Song,
    onSaveLyrics: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var isEditMode by remember { mutableStateOf(false) }
    var lyricsInput by remember { mutableStateOf(song.lyrics ?: "") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.8f))
            .clickable { onDismiss() }
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .align(Alignment.BottomCenter)
                .clickable(enabled = false) { }, // block click-through
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp)
            ) {
                // Drag handle
                Box(
                    modifier = Modifier
                        .size(width = 40.dp, height = 4.dp)
                        .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(2.dp))
                        .align(Alignment.CenterHorizontally)
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Title row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = song.title,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Şarkı Sözleri Editörü",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconButton(
                            onClick = {
                                if (isEditMode) {
                                    onSaveLyrics(lyricsInput)
                                    isEditMode = false
                                } else {
                                    isEditMode = true
                                }
                            },
                            modifier = Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f), CircleShape)
                        ) {
                            Icon(
                                imageVector = if (isEditMode) Icons.Default.Check else Icons.Default.Edit,
                                contentDescription = if (isEditMode) "Kaydet" else "Düzenle",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.background(Color.White.copy(alpha = 0.05f), CircleShape)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Kapat", tint = MaterialTheme.colorScheme.onBackground)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                if (isEditMode) {
                    OutlinedTextField(
                        value = lyricsInput,
                        onValueChange = { lyricsInput = it },
                        placeholder = { Text("Buraya şarkı sözlerini ekleyin veya düzenleyin...", color = Color.Gray) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("lyrics_input_field"),
                        colors = TextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onBackground,
                            unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                            focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.1f),
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.1f),
                            focusedIndicatorColor = MaterialTheme.colorScheme.primary
                        )
                    )
                    
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Button(
                        onClick = {
                            onSaveLyrics(lyricsInput)
                            isEditMode = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Sözleri Kaydet ve Kapat", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .background(Color.White.copy(alpha = 0.02f), RoundedCornerShape(12.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(12.dp))
                            .padding(16.dp)
                    ) {
                        if (lyricsInput.trim().isEmpty()) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    Icons.Default.MusicNote,
                                    contentDescription = null,
                                    modifier = Modifier.size(48.dp),
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Bu şarkı için henüz söz eklenmemiş.",
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                TextButton(onClick = { isEditMode = true }) {
                                    Text("Şimdi Söz Ekle", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                }
                            }
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                item {
                                    Text(
                                        text = lyricsInput,
                                        fontSize = 16.sp,
                                        lineHeight = 24.sp,
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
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
