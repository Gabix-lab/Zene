package me.Gabix.zene

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.Gabix.zene.ui.theme.ZeneTheme

class MainActivity : ComponentActivity() {

    private var mediaControllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var songsState by mutableStateOf<List<AudioItem>>(emptyList())
    private var repeatModeState by mutableIntStateOf(Player.REPEAT_MODE_OFF)
    private var isShuffleModeState by mutableStateOf(false)
    private var isPlayingState by mutableStateOf(false)
    private var currentMediaIdState by mutableStateOf<String?>(null)
    private var loadJob: Job? = null
    private var observerRegistered = false
    private var pendingDelete: AudioItem? = null

    private val deleteRequestLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) {
        pendingDelete?.let { song ->
            if (currentMediaIdState == song.id.toString()) {
                mediaController?.stop()
                mediaController?.clearMediaItems()
            }
        }
        pendingDelete = null
        loadAudioFiles()
    }

    private val sharedPreferences by lazy {
        getSharedPreferences("zene_settings", MODE_PRIVATE)
    }
    private var playbackPositionState by mutableStateOf(0L)
    private var playbackDurationState by mutableStateOf(0L)
    private var appVolumeState by mutableStateOf(1f)

    private val mediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            loadJob?.cancel()
            loadJob = lifecycleScope.launch {
                delay(500)
                loadAudioFiles()
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val audioGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions[Manifest.permission.READ_MEDIA_AUDIO] == true
        } else {
            permissions[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        }

        if (audioGranted) {
            loadAudioFiles()
            registerMediaObserver()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        appVolumeState = sharedPreferences.getFloat("app_volume", 1f)

        setContent {
            LaunchedEffect(isPlayingState, currentMediaIdState) {
                // Csak lejátszás közben kérdezzük a pozíciót; álló helyzetben
                // egyetlen frissítés után leáll a ciklus (nincs fölösleges ébresztés).
                while (true) {
                    mediaController?.let { controller ->
                        playbackPositionState = controller.currentPosition
                        val d = controller.duration
                        playbackDurationState = if (d > 0) d else 0L
                    }
                    syncRustPlayback()
                    if (!isPlayingState) break
                    delay(500)
                }
            }

            ZeneTheme(darkTheme = isSystemInDarkTheme()) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground
                ) {
                    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                        MusicScreen(
                            songs = songsState,
                            repeatMode = repeatModeState,
                            isShuffleMode = isShuffleModeState,
                            isPlaying = isPlayingState,
                            currentMediaId = currentMediaIdState,
                            playbackPosition = { playbackPositionState },
                            playbackDuration = { playbackDurationState },
                            appVolume = appVolumeState,
                            onSongSelected = { song, list -> handleSongClick(song, list) },
                            onCycleMode = { cyclePlaybackMode() },
                            onDeleteSong = { song -> deleteSong(song) },
                            onSeekTo = { pos -> mediaController?.seekTo(pos); playbackPositionState = pos },
                            onVolumeChanged = { newVol ->
                                appVolumeState = newVol
                                mediaController?.volume = newVol
                                sharedPreferences.edit().putFloat("app_volume", newVol).apply()
                                syncRustPlayback()
                            },
                            onPlayPause = { togglePlayPause() },
                            onNext = { mediaController?.seekToNextMediaItem() },
                            onPrevious = { mediaController?.seekToPrevious() },
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
            }
        }

        startPlaybackService()
        bindMediaController()
        checkAndRequestPermission()
    }

    private fun deleteSong(song: AudioItem) {
        lifecycleScope.launch(Dispatchers.IO) {
            val deletedRows = try {
                contentResolver.delete(song.contentUri, null, null)
            } catch (_: SecurityException) {
                0
            } catch (_: Throwable) {
                0
            }

            if (deletedRows > 0) {
                withContext(Dispatchers.Main) {
                    if (currentMediaIdState == song.id.toString()) {
                        mediaController?.stop()
                        mediaController?.clearMediaItems()
                    }
                    Toast.makeText(this@MainActivity, "Dal törölve", Toast.LENGTH_SHORT).show()
                    loadAudioFiles()
                }
                return@launch
            }

            // Android 11+: a rendszer kérjen megerősítést a törléshez.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val launched = try {
                    val request = MediaStore.createDeleteRequest(
                        contentResolver,
                        listOf(song.contentUri)
                    )
                    withContext(Dispatchers.Main) {
                        pendingDelete = song
                        deleteRequestLauncher.launch(
                            androidx.activity.result.IntentSenderRequest.Builder(
                                request.intentSender
                            ).build()
                        )
                    }
                    true
                } catch (_: Throwable) {
                    false
                }
                if (launched) return@launch
            }

            withContext(Dispatchers.Main) {
                Toast.makeText(
                    this@MainActivity,
                    "Nem sikerült törölni a fájlt (lehet rendszerfájl)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun startPlaybackService() {
        val intent = Intent(this, PlaybackService::class.java)
        startService(intent)
    }

    private fun bindMediaController() {
        if (mediaControllerFuture != null) return

        val sessionToken = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, sessionToken).buildAsync()
        mediaControllerFuture = future
        future.addListener({
            // Ha közben új/belépő kapcsolat készült, ezt hagyjuk figyelmen kívül.
            if (mediaControllerFuture !== future) return@addListener
            try {
                val controller = future.get()
                mediaController = controller
                controller.addListener(object : Player.Listener {
                    override fun onRepeatModeChanged(repeatMode: Int) {
                        repeatModeState = repeatMode
                        RustCore.syncMode(
                            repeatMode == Player.REPEAT_MODE_ONE,
                            controller.shuffleModeEnabled
                        )
                    }

                    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                        isShuffleModeState = shuffleModeEnabled
                        RustCore.syncMode(
                            controller.repeatMode == Player.REPEAT_MODE_ONE,
                            shuffleModeEnabled
                        )
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        isPlayingState = isPlaying
                        if (!isPlaying) playbackPositionState = controller.currentPosition
                        syncRustPlayback()
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        currentMediaIdState = mediaItem?.mediaId
                        RustCore.setCurrentTrack(mediaItem?.mediaId?.toLongOrNull() ?: -1L)
                        syncRustPlayback()
                    }
                })
                repeatModeState = controller.repeatMode
                isShuffleModeState = controller.shuffleModeEnabled
                isPlayingState = controller.isPlaying
                currentMediaIdState = controller.currentMediaItem?.mediaId
                RustCore.syncMode(
                    repeatModeState == Player.REPEAT_MODE_ONE,
                    isShuffleModeState
                )
                RustCore.setCurrentTrack(currentMediaIdState?.toLongOrNull() ?: -1L)
                syncRustPlayback()
                controller.volume = appVolumeState
            } catch (t: Throwable) {
                Log.e("MainActivity", "MediaController bind failed", t)
                if (mediaControllerFuture === future) {
                    mediaControllerFuture = null
                }
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun controller(): MediaController? {
        mediaController?.let { if (it.isConnected) return it }
        if (mediaControllerFuture == null) bindMediaController()
        return null
    }

    private fun releaseMediaController() {
        mediaController?.release()
        mediaController = null
        mediaControllerFuture?.let { MediaController.releaseFuture(it) }
        mediaControllerFuture = null
    }

    private fun togglePlayPause() {
        val c = controller() ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    override fun onResume() {
        super.onResume()
        if (mediaController == null && mediaControllerFuture == null) {
            bindMediaController()
        }
        if (hasAudioPermission()) {
            loadAudioFiles()
            registerMediaObserver()
        }
    }

    override fun onPause() {
        super.onPause()
        unregisterMediaObserver()
    }

    private fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun checkAndRequestPermission() {
        val permissionsToRequest = mutableListOf<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_MEDIA_AUDIO)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }

        if (permissionsToRequest.isEmpty()) {
            loadAudioFiles()
            registerMediaObserver()
        } else {
            permissionLauncher.launch(permissionsToRequest.toTypedArray())
        }
    }

    private fun registerMediaObserver() {
        if (observerRegistered) return
        contentResolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            false,
            mediaObserver
        )
        observerRegistered = true
    }

    private fun unregisterMediaObserver() {
        if (!observerRegistered) return
        try {
            contentResolver.unregisterContentObserver(mediaObserver)
        } catch (_: Throwable) {
        }
        observerRegistered = false
    }

    private fun loadAudioFiles() {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch(Dispatchers.IO) {
            val songs = AudioRepository.fetchAudioFiles(this@MainActivity)
            withContext(Dispatchers.Main) {
                songsState = songs
            }
        }
    }

    private fun handleSongClick(song: AudioItem, currentList: List<AudioItem> = songsState) {
        if (currentList.isEmpty()) return

        val controller = controller() ?: return

        if (currentMediaIdState == song.id.toString()) {
            if (controller.isPlaying) {
                controller.pause()
            } else {
                controller.play()
            }
            return
        }

        // A sorrend és a kiválasztott dal helye a Rust magban készül el.
        val queue = RustCore.buildQueue(currentList, song.id)
        if (queue.songs.isEmpty()) return

        val mediaItems = queue.songs.map {
            MediaItem.Builder()
                .setUri(it.contentUri)
                .setMediaId(it.id.toString())
                .setMediaMetadata(
                    androidx.media3.common.MediaMetadata.Builder()
                        .setTitle(it.title)
                        .setArtist(it.artist)
                        .setArtworkUri(
                            android.content.ContentUris.withAppendedId(
                                android.net.Uri.parse("content://media/external/audio/albumart"),
                                it.albumId
                            )
                        )
                        .build()
                )
                .build()
        }
        val selectedIndex = queue.startIndex.coerceIn(0, queue.songs.lastIndex)

        controller.setMediaItems(mediaItems, selectedIndex, 0L)
        controller.prepare()
        controller.play()
    }

    /** A pillanatnyi lejátszás-állapot átadása a Rust magnak. */
    private fun syncRustPlayback() {
        RustCore.updatePlayback(
            playing = isPlayingState,
            positionMs = playbackPositionState,
            durationMs = playbackDurationState,
            volume = appVolumeState
        )
    }

    private fun cyclePlaybackMode() {
        val controller = controller() ?: return
        val command = SessionCommand(PlaybackService.COMMAND_CYCLE_MODE, Bundle.EMPTY)
        controller.sendCustomCommand(command, Bundle.EMPTY)
    }

    override fun onDestroy() {
        unregisterMediaObserver()
        releaseMediaController()
        super.onDestroy()
    }
}