package me.Gabix.zene

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Milyen méretben kérjük a borítót. */
enum class ArtVariant { Thumb, Hero }

/**
 * Albumborító betöltő.
 *
 * A sorrend szándékos: a dal **saját** beágyazott képe az elsődleges forrás, mert a
 * MediaStore albumart végpontja gyakran egyetlen, közös és kicsi képet ad vissza az
 * egész albumra (főleg leszedett zenéknél). Csak ha nincs beágyazott kép, esünk vissza
 * az albumart végpontra.
 *
 * Teljesítmény: a képet már dekódoláskor a megjelenítési méretre kicsinyítjük,
 * a kész bitmapeket bájtra korlátozott LRU cache tartja, az azonos kulcsra induló
 * kérések pedig össze vannak vonva, így görgetésnél nincs párhuzamos újradekódolás.
 */
object AlbumArtLoader {

    private const val THUMB_PX = 320
    private const val HERO_PX = 900

    private data class Key(val songId: Long, val variant: ArtVariant)

    // Két külön cache: sok kicsi kép a listához, és csak néhány nagy a lejátszóhoz.
    // Így a lista görgetése nem szorítja ki a nagy borítót, és a memória kiszámítható.
    private val thumbCache = object : LruCache<Key, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 20).toInt()
    ) {
        override fun sizeOf(key: Key, value: Bitmap): Int = value.byteCount
    }
    private val heroCache = object : LruCache<Key, Bitmap>(3) {
        override fun sizeOf(key: Key, value: Bitmap): Int = 1
    }

    // Egyszerre ennyi fájlt olvasunk/dekódolunk, hogy görgetés közben se fojtsuk meg az I/O-t.
    private val lanes = Semaphore(3)
    private val locks = ConcurrentHashMap<Key, Mutex>()

    private fun cacheFor(variant: ArtVariant): LruCache<Key, Bitmap> =
        if (variant == ArtVariant.Hero) heroCache else thumbCache

    fun peek(songId: Long, variant: ArtVariant): Bitmap? =
        cacheFor(variant).get(Key(songId, variant))

    fun targetPx(variant: ArtVariant): Int =
        if (variant == ArtVariant.Hero) HERO_PX else THUMB_PX

    suspend fun load(context: Context, song: AudioItem, variant: ArtVariant): Bitmap? {
        val key = Key(song.id, variant)
        val cache = cacheFor(variant)
        cache.get(key)?.let { return it }

        val mutex = locks.getOrPut(key) { Mutex() }
        return mutex.withLock {
            cache.get(key) ?: decodeInto(context, song, variant, key)
        }
    }

    private suspend fun decodeInto(
        context: Context,
        song: AudioItem,
        variant: ArtVariant,
        key: Key
    ): Bitmap? {
        val px = targetPx(variant)
        val bitmap = lanes.withPermit {
            withContext(Dispatchers.IO) { embeddedArt(context, song.contentUri, px) }
                ?: withContext(Dispatchers.IO) { albumArt(context, song.albumId, px) }
        }
        bitmap?.let { cacheFor(variant).put(key, it) }
        return bitmap
    }

    /** A dal fájljába ágyazott kép (mp3/flac/m4a esetén ez a valódi borító). */
    private fun embeddedArt(context: Context, uri: Uri, targetPx: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.embeddedPicture?.let { decodeScaled(it, targetPx) }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Tartalék: album szintű borító. */
    private fun albumArt(context: Context, albumId: Long, targetPx: Int): Bitmap? {
        if (albumId <= 0) return null
        val uri = ContentUris.withAppendedId(
            Uri.parse("content://media/external/audio/albumart"),
            albumId
        )
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                decodeScaled(stream.readBytes(), targetPx)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeScaled(bytes: ByteArray, targetPx: Int): Bitmap? {
        if (bytes.isEmpty()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / (sampleSize * 2) >= targetPx) {
            sampleSize *= 2
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null

        // A mintavételezés csak durván kicsinyít, ezért pontosan a kijelzési méretre húzzuk.
        val decodedLongest = maxOf(decoded.width, decoded.height)
        if (decodedLongest <= targetPx) return decoded

        val scale = targetPx.toFloat() / decodedLongest
        val width = (decoded.width * scale).toInt().coerceAtLeast(1)
        val height = (decoded.height * scale).toInt().coerceAtLeast(1)
        return try {
            val scaled = Bitmap.createScaledBitmap(decoded, width, height, true)
            if (scaled !== decoded) decoded.recycle()
            scaled
        } catch (_: Throwable) {
            decoded
        }
    }
}

@Composable
fun rememberAlbumArt(song: AudioItem, variant: ArtVariant): Bitmap? {
    val context = LocalContext.current
    val state = produceState(
        initialValue = AlbumArtLoader.peek(song.id, variant),
        song.id,
        variant
    ) {
        value = AlbumArtLoader.load(context, song, variant)
    }
    return state.value
}

/** Kis, négyzetes borító listákhoz és a mini lejátszóhoz. */
@Composable
fun AlbumArtThumb(
    song: AudioItem,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    glyphSize: TextUnit = 18.sp,
    contentDescription: String? = null
) {
    val bitmap = rememberAlbumArt(song, ArtVariant.Thumb)
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .clip(shape)
            .background(artBrush(song)),
        contentAlignment = Alignment.Center
    ) {
        Crossfade(targetState = bitmap, label = "ThumbFade") { image ->
            if (image != null) {
                // Széles (videó-eredetű) képnél ne vágjunk, négyzetes borítónál töltsük ki.
                val scale = if (image.width > image.height * 1.25f) {
                    ContentScale.Fit
                } else {
                    ContentScale.Crop
                }
                Image(
                    bitmap = image.asImageBitmap(),
                    contentDescription = contentDescription,
                    contentScale = scale,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = "♪",
                    fontSize = glyphSize,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                )
            }
        }
    }
}

/**
 * Nagy borító a teljes lejátszóhoz. A képméret magától igazodik: a széles (16:9)
 * videó-eredetű képek is arányosan, vágás nélkül jelennek meg, nem nyúlnak el.
 */
@Composable
fun AlbumArtHero(
    song: AudioItem,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 26.dp
) {
    val bitmap = rememberAlbumArt(song, ArtVariant.Hero)
    val aspect = remember(bitmap) {
        bitmap?.let { it.width.toFloat() / it.height.toFloat() }
            ?.coerceIn(0.7f, 1.9f)
            ?: 1f
    }

    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val boxWidth: Dp
        val boxHeight: Dp
        if (maxWidth / maxHeight > aspect) {
            boxHeight = maxHeight
            boxWidth = maxHeight * aspect
        } else {
            boxWidth = maxWidth
            boxHeight = maxWidth / aspect
        }

        // Ambient háttér: a borító maga, elmosott hatású réteggel és sötétítéssel.
        // Így a széles kép körüli hely sem tűnik üresnek, és nem kell API 31-es blur.
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.22f,
                modifier = Modifier.fillMaxSize()
            )
            val background = MaterialTheme.colorScheme.background
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to background,
                            0.22f to background.copy(alpha = 0.5f),
                            0.6f to background.copy(alpha = 0.55f),
                            1f to background
                        )
                    )
            )
        }

        Box(
            modifier = Modifier
                .size(boxWidth, boxHeight)
                .shadow(
                    elevation = 14.dp,
                    shape = RoundedCornerShape(cornerRadius),
                    clip = false
                )
                .clip(RoundedCornerShape(cornerRadius))
                .background(artBrush(song)),
            contentAlignment = Alignment.Center
        ) {
            Crossfade(targetState = bitmap, label = "HeroFade") { image ->
                if (image != null) {
                    Image(
                        bitmap = image.asImageBitmap(),
                        contentDescription = "${song.title} borítója",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = "♪",
                        fontSize = 72.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                    )
                }
            }
        }
    }
}

@Composable
private fun artBrush(song: AudioItem): Brush {
    val scheme = MaterialTheme.colorScheme
    val palette = listOf(
        scheme.primaryContainer to scheme.tertiaryContainer,
        scheme.secondaryContainer to scheme.primaryContainer,
        scheme.tertiaryContainer to scheme.secondaryContainer
    )
    val seed = if (song.albumId > 0) song.albumId else song.id
    val index = ((seed % palette.size) + palette.size).toInt() % palette.size
    val (start, end) = palette[index]
    return Brush.linearGradient(listOf(start, end))
}
