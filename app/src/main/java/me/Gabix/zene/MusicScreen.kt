package me.Gabix.zene

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%d:%02d", minutes, seconds)
}

private fun splitArtists(artistString: String): List<String> {
    val delimiters = Regex("[,&/]|\\s+feat\\.?\\s+|\\s+ft\\.?\\s+", RegexOption.IGNORE_CASE)
    return artistString.split(delimiters)
        .map { it.trim() }
        .filter {
            it.isNotEmpty() &&
                !it.equals("unknown", ignoreCase = true) &&
                !it.equals("<unknown>", ignoreCase = true) &&
                !it.equals("ismeretlen előadó", ignoreCase = true)
        }
        .ifEmpty { listOf("Ismeretlen előadó") }
}

@Composable
fun MusicScreen(
    songs: List<AudioItem>,
    repeatMode: Int,
    isShuffleMode: Boolean,
    isPlaying: Boolean,
    currentMediaId: String?,
    playbackPosition: () -> Long,
    playbackDuration: () -> Long,
    appVolume: Float,
    onSongSelected: (AudioItem, List<AudioItem>) -> Unit,
    onCycleMode: () -> Unit,
    onDeleteSong: (AudioItem) -> Unit,
    onSeekTo: (Long) -> Unit,
    onVolumeChanged: (Float) -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    val pagerState = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    // 0 = Összes dal, 1 = Előadók
    val selectedTab = pagerState.currentPage
    var selectedArtist by remember { mutableStateOf<String?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showNowPlaying by remember { mutableStateOf(false) }
    var songToDelete by remember { mutableStateOf<AudioItem?>(null) }

    fun goToTab(page: Int) {
        scope.launch { pagerState.animateScrollToPage(page) }
    }

    val artistsGrouped = remember(songs) {
        val map = mutableMapOf<String, MutableList<AudioItem>>()
        songs.forEach { song ->
            splitArtists(song.artist).forEach { artist ->
                map.getOrPut(artist) { mutableListOf() }.add(song)
            }
        }
        map.toSortedMap()
    }

    val filteredSongs = remember(songs, searchQuery) {
        if (searchQuery.isBlank()) {
            songs
        } else {
            songs.filter { song ->
                song.title.contains(searchQuery, ignoreCase = true) ||
                    song.artist.contains(searchQuery, ignoreCase = true)
            }
        }
    }

    val isModeActive = isShuffleMode || repeatMode != Player.REPEAT_MODE_OFF

    val modeLabel = when {
        isShuffleMode -> "Keverés"
        repeatMode == Player.REPEAT_MODE_ONE -> "Egy szám ismétlése"
        repeatMode == Player.REPEAT_MODE_ALL -> "Összes ismétlése"
        else -> "Nincs ismétlés"
    }

    val modeIcon: ImageVector = when {
        isShuffleMode -> ShuffleIcon
        repeatMode == Player.REPEAT_MODE_ONE -> RepeatOneIcon
        else -> RepeatIcon
    }

    val currentPlayingSong = remember(currentMediaId, songs) {
        currentMediaId?.let { id -> songs.firstOrNull { it.id.toString() == id } }
    }

    // Ha a dal eltűnik (pl. törlés), a teljes lejátszó is záruljon be.
    LaunchedEffect(currentPlayingSong) {
        if (currentPlayingSong == null) showNowPlaying = false
    }

    // A rendszer Vissza gombja lépkedjen vissza: beállítások -> lejátszó -> előadó -> fülek.
    BackHandler(
        enabled = showSettings || showNowPlaying ||
            selectedArtist != null || pagerState.currentPage != 0
    ) {
        when {
            showSettings -> showSettings = false
            showNowPlaying -> showNowPlaying = false
            selectedArtist != null -> selectedArtist = null
            pagerState.currentPage != 0 -> goToTab(0)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (showSettings) {
            SettingsView(
                appVolume = appVolume,
                onVolumeChanged = onVolumeChanged,
                onBack = { showSettings = false },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = if (currentPlayingSong != null) 96.dp else 0.dp)
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = if (currentPlayingSong != null) 96.dp else 0.dp)
            ) {
                Surface(
                    tonalElevation = 3.dp,
                    shadowElevation = 4.dp,
                    shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AnimatedContent(
                        targetState = selectedArtist,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(250)) togetherWith fadeOut(animationSpec = tween(200))
                        },
                        label = "HeaderAnimation"
                    ) { artist ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 14.dp)
                        ) {
                            if (artist != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = { selectedArtist = null }) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "Vissza"
                                        )
                                    }
                                    Column(modifier = Modifier.padding(start = 4.dp)) {
                                        Text(
                                            text = artist,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${artistsGrouped[artist].orEmpty().size} dal",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = if (selectedTab == 0) "Zenekönyvtár" else "Előadók",
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = if (selectedTab == 0) {
                                                "${songs.size} dal • $modeLabel"
                                            } else {
                                                "${artistsGrouped.size} előadó • $modeLabel"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        FilledIconButton(
                                            onClick = onCycleMode,
                                            shape = CircleShape,
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = if (isModeActive) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                                },
                                                contentColor = if (isModeActive) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            ),
                                            modifier = Modifier.size(42.dp)
                                        ) {
                                            Icon(
                                                imageVector = modeIcon,
                                                contentDescription = modeLabel,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }

                                        IconButton(
                                            onClick = { showSettings = true },
                                            modifier = Modifier.size(42.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Settings,
                                                contentDescription = "Beállítások"
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                val tabPosition = pagerState.currentPage +
                                    pagerState.currentPageOffsetFraction

                                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                    val halfWidth = maxWidth / 2
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(42.dp)
                                    ) {
                                        Row(modifier = Modifier.fillMaxSize()) {
                                            TabLabel(
                                                text = "Összes dal",
                                                active = tabPosition < 0.5f,
                                                modifier = Modifier.weight(1f),
                                                onClick = { goToTab(0) }
                                            )
                                            TabLabel(
                                                text = "Előadók",
                                                active = tabPosition >= 0.5f,
                                                modifier = Modifier.weight(1f),
                                                onClick = { goToTab(1) }
                                            )
                                        }

                                        // A jelző csík együtt csúszik a húzással, nem ugrik.
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .offset(x = halfWidth * tabPosition)
                                                .width(halfWidth)
                                                .height(3.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .width(44.dp)
                                                    .fillMaxHeight()
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primary)
                                            )
                                        }
                                    }
                                }
                            }

                            if (artist == null) {
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp),
                                    placeholder = {
                                        Text(
                                            if (selectedTab == 0) "Keresés cím vagy előadó alapján" else "Előadó keresése",
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Search,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    trailingIcon = {
                                        if (searchQuery.isNotEmpty()) {
                                            IconButton(onClick = { searchQuery = "" }) {
                                                Icon(
                                                    imageVector = Icons.Default.Clear,
                                                    contentDescription = "Keresés törlése",
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    textStyle = MaterialTheme.typography.bodyMedium,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        unfocusedBorderColor = Color.Transparent,
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                    )
                                )
                            }
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxSize().weight(1f)) {
                    AnimatedContent(
                        targetState = selectedArtist,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(160))
                        },
                        label = "ContentAnimation"
                    ) { artist ->
                        if (artist != null) {
                            val artistSongs = artistsGrouped[artist].orEmpty()
                            SongsListView(
                                songs = artistSongs,
                                currentMediaId = currentMediaId,
                                isPlaying = isPlaying,
                                onSongSelected = { song ->
                                    onSongSelected(song, artistSongs)
                                    showNowPlaying = true
                                },
                                onRequestDelete = { songToDelete = it }
                            )
                        } else {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize()
                            ) { page ->
                                when (page) {
                                    0 -> {
                                        if (filteredSongs.isEmpty()) {
                                            EmptyStateView(
                                                title = if (searchQuery.isEmpty()) "Még nincs zene a készüléken" else "Nincs találat",
                                                subtitle = if (searchQuery.isEmpty()) {
                                                    "A készülékeden található zenefájlok itt fognak megjelenni."
                                                } else {
                                                    "Próbálj másik címet vagy előadót."
                                                },
                                                icon = if (searchQuery.isEmpty()) null else Icons.Default.Search,
                                                glyph = if (searchQuery.isEmpty()) "♪" else null
                                            )
                                        } else {
                                            SongsListView(
                                                songs = filteredSongs,
                                                currentMediaId = currentMediaId,
                                                isPlaying = isPlaying,
                                                onSongSelected = { song ->
                                                    onSongSelected(song, filteredSongs)
                                                    showNowPlaying = true
                                                },
                                                onRequestDelete = { songToDelete = it }
                                            )
                                        }
                                    }

                                    else -> {
                                        val filteredArtists = if (searchQuery.isBlank()) {
                                            artistsGrouped.keys.toList()
                                        } else {
                                            artistsGrouped.keys.filter {
                                                it.contains(searchQuery, ignoreCase = true)
                                            }
                                        }

                                        if (filteredArtists.isEmpty()) {
                                            EmptyStateView(
                                                title = "Nincs előadó",
                                                subtitle = "A keresésre nem található előadó.",
                                                icon = Icons.Default.Search
                                            )
                                        } else {
                                            ArtistListView(
                                                artists = filteredArtists,
                                                songCount = { artistsGrouped[it]?.size ?: 0 },
                                                onArtistSelected = { selectedArtist = it }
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

        AnimatedVisibility(
            visible = currentPlayingSong != null && !showNowPlaying,
            enter = slideInVertically(initialOffsetY = { it }, animationSpec = tween(400)) + fadeIn(animationSpec = tween(300)),
            exit = slideOutVertically(targetOffsetY = { it }, animationSpec = tween(300)) + fadeOut(animationSpec = tween(200)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            currentPlayingSong?.let { playingSong ->
                MiniPlayer(
                    song = playingSong,
                    isPlaying = isPlaying,
                    playbackPosition = playbackPosition,
                    playbackDuration = playbackDuration,
                    onOpen = { showNowPlaying = true },
                    onPlayPause = onPlayPause,
                    onNext = onNext
                )
            }
        }

        AnimatedVisibility(
            visible = showNowPlaying && currentPlayingSong != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(animationSpec = tween(250)),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(animationSpec = tween(200)),
            modifier = Modifier.fillMaxSize()
        ) {
            currentPlayingSong?.let { playingSong ->
                NowPlayingScreen(
                    song = playingSong,
                    isPlaying = isPlaying,
                    isShuffleMode = isShuffleMode,
                    repeatMode = repeatMode,
                    playbackPosition = playbackPosition,
                    playbackDuration = playbackDuration,
                    appVolume = appVolume,
                    onClose = { showNowPlaying = false },
                    onPlayPause = onPlayPause,
                    onNext = onNext,
                    onPrevious = onPrevious,
                    onCycleMode = onCycleMode,
                    onSeekTo = onSeekTo,
                    onVolumeChanged = onVolumeChanged
                )
            }
        }
    }

    songToDelete?.let { song ->
        AlertDialog(
            onDismissRequest = { songToDelete = null },
            title = { Text("Dal törlése") },
            text = { Text("\"${song.title}\" véglegesen törlődik a készülékről. Ez a művelet nem visszavonható.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        songToDelete = null
                        onDeleteSong(song)
                    }
                ) { Text("Törlés", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { songToDelete = null }) { Text("Mégse") }
            }
        )
    }
}

@Composable
private fun RowScope.TabLabel(
    text: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}

@Composable
private fun MiniPlayer(
    song: AudioItem,
    isPlaying: Boolean,
    playbackPosition: () -> Long,
    playbackDuration: () -> Long,
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit
) {
    val duration = playbackDuration()
    val position = playbackPosition()
    val progress = if (duration > 0) {
        (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        tonalElevation = 10.dp,
        shadowElevation = 12.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpen)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AlbumArtThumb(
                    song = song,
                    cornerRadius = 10.dp,
                    glyphSize = 18.sp,
                    modifier = Modifier
                        .width(60.dp)
                        .height(38.dp)
                )

                Column(
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .weight(1f)
                ) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = onNext, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = SkipNextIcon,
                        contentDescription = "Következő dal",
                        modifier = Modifier.size(24.dp)
                    )
                }

                FilledIconButton(
                    onClick = onPlayPause,
                    shape = CircleShape,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(46.dp)
                ) {
                    Icon(
                        imageVector = if (isPlaying) PauseIcon else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Szünet" else "Lejátszás",
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SongsListView(
    songs: List<AudioItem>,
    currentMediaId: String?,
    isPlaying: Boolean,
    onSongSelected: (AudioItem) -> Unit,
    onRequestDelete: (AudioItem) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(items = songs, key = { it.id }) { song ->
            val isCurrent = currentMediaId == song.id.toString()
            var menuExpanded by remember { mutableStateOf(false) }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isCurrent) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSongSelected(song) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AlbumArtThumb(
                            song = song,
                            cornerRadius = 10.dp,
                            modifier = Modifier
                                .width(78.dp)
                                .height(44.dp)
                        )
                        if (isCurrent) {
                            Box(
                                modifier = Modifier
                                    .width(78.dp)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black.copy(alpha = 0.35f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isPlaying) {
                                    EqualizerBars(color = Color.White)
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "Szüneteltetve",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .weight(1f)
                    ) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = song.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = formatTime(song.duration),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )

                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Opciók"
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Törlés") },
                                onClick = {
                                    menuExpanded = false
                                    onRequestDelete(song)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EqualizerBars(color: Color) {
    val transition = rememberInfiniteTransition(label = "equalizer")
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.height(16.dp)
    ) {
        repeat(3) { index ->
            val heightFactor by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 380 + index * 140, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "bar$index"
            )
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height((16 * heightFactor).dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
    }
}

@Composable
private fun artistColor(artist: String): Color {
    val scheme = MaterialTheme.colorScheme
    val palette = listOf(
        scheme.primaryContainer,
        scheme.secondaryContainer,
        scheme.tertiaryContainer
    )
    return palette[((artist.hashCode() % palette.size) + palette.size) % palette.size]
}

@Composable
private fun ArtistListView(
    artists: List<String>,
    songCount: (String) -> Int,
    onArtistSelected: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(items = artists, key = { it }) { artist ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onArtistSelected(artist) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val avatarColor = artistColor(artist)
                    Surface(
                        shape = CircleShape,
                        color = avatarColor,
                        contentColor = contentColorFor(avatarColor),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = artist.take(1).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .weight(1f)
                    ) {
                        Text(
                            text = artist,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${songCount(artist)} dal",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Icon(
                        imageVector = ChevronRightIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsView(
    appVolume: Float,
    onVolumeChanged: (Float) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var memoryUsage by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (true) {
            val runtime = Runtime.getRuntime()
            val usedMegabytes = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
            val maxMegabytes = runtime.maxMemory() / (1024 * 1024)
            memoryUsage = "$usedMegabytes MB / $maxMegabytes MB"
            delay(1000)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Vissza")
            }
            Text(
                text = "Beállítások",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Alkalmazás hangereje",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${(appVolume * 100).toInt()}%",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(48.dp)
                    )
                    Slider(
                        value = appVolume,
                        onValueChange = onVolumeChanged,
                        valueRange = 0f..1f,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Memóriahasználat",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = memoryUsage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
fun EmptyStateView(
    title: String,
    subtitle: String,
    icon: ImageVector? = null,
    glyph: String? = null
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            if (icon != null || glyph != null) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (icon != null) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = glyph.orEmpty(),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
