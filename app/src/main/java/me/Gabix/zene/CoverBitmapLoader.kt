package me.Gabix.zene

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.Futures
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Borítóbetöltő a media3 értesítéséhez (`DefaultMediaNotificationProvider`).
 *
 * A media3 beépített betöltője csak `file://` és `http(s)://` URI-kat kezel,
 * ezért a dal `content://` URI-ját (a zenei fájlét) itt olvassuk be: a saját
 * beágyazett borítót a Rust mag dekódolja, a kész bitmapet pedig egy kis LRU
 * cache tartja. Így az értesítés háttere mindig az aktuális dal borítója.
 */
@OptIn(UnstableApi::class)
class CoverBitmapLoader(private val context: Context) : BitmapLoader {

    private val cache = LruCache<Uri, Bitmap>(8)

    // Néhány párhuzamos sáv: az előtöltés és az értesítés kérése ne torlódjon.
    private val executor = Executors.newFixedThreadPool(2)

    override fun supportsMimeType(mimeType: String): Boolean = true

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
        return loadAsync {
            if (data.isEmpty()) null
            else AlbumArtLoader.decodeImageBytes(data, NOTIFICATION_PX)
        }
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        loadBitmapFromMetadata(MediaMetadata.Builder().setArtworkUri(uri).build())

    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap> {
        metadata.artworkData?.let { return decodeBitmap(it) }
        val uri = metadata.artworkUri ?: return Futures.immediateFailedFuture(
            IllegalArgumentException("Nincs artwork URI")
        )
        cache.get(uri)?.let { return Futures.immediateFuture(it) }

        // Ha a lista már dekódolta ezt a dalt, a kész thumbot használjuk (nincs újraolvasás).
        val songId = runCatching { ContentUris.parseId(uri) }.getOrNull()
        if (songId != null) {
            AlbumArtLoader.peek(songId, ArtVariant.Thumb)?.let { cached ->
                cache.put(uri, cached)
                return Futures.immediateFuture(cached)
            }
        }

        return loadAsync {
            AlbumArtLoader.coverFromUri(context, uri, NOTIFICATION_PX)?.also { bitmap ->
                cache.put(uri, bitmap)
            }
        }
    }

    private fun loadAsync(block: () -> Bitmap?): ListenableFuture<Bitmap> {
        val future = PendingBitmapFuture()
        try {
            executor.execute {
                try {
                    val bitmap = block()
                    if (bitmap != null) {
                        future.complete(bitmap, null)
                    } else {
                        future.complete(null, IllegalStateException("Nem sikerült a borító betöltése"))
                    }
                } catch (t: Throwable) {
                    future.complete(null, t)
                }
            }
        } catch (t: Throwable) {
            future.complete(null, t)
        }
        return future
    }

    companion object {
        private const val NOTIFICATION_PX = 256
    }
}

/**
 * Minimál aszinkron `ListenableFuture`: a media3 értesítéskezelője csak
 * `get()`-tel és figyelőkkel használja. Nincs plusz függőség.
 */
private class PendingBitmapFuture : ListenableFuture<Bitmap> {

    private class ListenerEntry(val listener: Runnable, val executor: Executor)

    private val latch = CountDownLatch(1)
    private val listeners = CopyOnWriteArrayList<ListenerEntry>()

    @Volatile
    private var bitmap: Bitmap? = null

    @Volatile
    private var error: Throwable? = null

    fun complete(result: Bitmap?, failure: Throwable?) {
        bitmap = result
        error = failure
        latch.countDown()
        for (entry in listeners) {
            try {
                entry.executor.execute { entry.listener.run() }
            } catch (_: Throwable) {
            }
        }
        listeners.clear()
    }

    override fun cancel(mayInterruptIfRunning: Boolean): Boolean = false

    override fun isCancelled(): Boolean = false

    override fun isDone(): Boolean = latch.count == 0L

    override fun get(): Bitmap {
        latch.await()
        error?.let { throw java.util.concurrent.ExecutionException(it) }
        return bitmap ?: throw java.util.concurrent.ExecutionException(
            IllegalStateException("Nincs kép")
        )
    }

    override fun get(timeout: Long, unit: TimeUnit): Bitmap {
        if (!latch.await(timeout, unit)) {
            throw java.util.concurrent.TimeoutException()
        }
        return get()
    }

    override fun addListener(listener: Runnable, executor: Executor) {
        val entry = ListenerEntry(listener, executor)
        listeners.add(entry)
        // Ha már kész, azonnal (a megadott executoron) hívjuk.
        if (latch.count == 0L) {
            listeners.remove(entry)
            try {
                executor.execute { listener.run() }
            } catch (_: Throwable) {
            }
        }
    }
}
