package me.Gabix.zene

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** Egy előadó és a hozzá tartozó dalok száma a Rust magból. */
data class ArtistCount(val name: String, val count: Int)

/** A Rust magban összeállított lejátszási sor. */
data class QueueBuild(val songs: List<AudioItem>, val startIndex: Int)

/** A Rust magban tárolt lejátszás-állapot pillanatképe. */
data class PlaybackSnapshot(
    val currentTrackId: Long,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val volume: Float
)

/**
 * A Rust mag (`libzene_core.so`) JNI burkolója.
 *
 * A tényleges logika teljes egészében a Rust oldalon él: zenekönyvtár, keresés,
 * előadók, sorösszeállítás, lejátszási mód és állapot, ID3- és képfeldolgozás.
 * Itt csak a natív hívások és a JSON-konverzió vannak.
 */
object RustCore {

    private const val TAG = "RustCore"

    private var loaded = false

    init {
        loaded = try {
            System.loadLibrary("zene_core")
            true
        } catch (t: Throwable) {
            android.util.Log.e(TAG, "Nem sikerült betölteni a zene_core natív könyvtárat", t)
            false
        }
    }

    val isAvailable: Boolean get() = loaded

    private external fun nativeSetLibrary(json: String)
    private external fun nativeSearchSongs(query: String): String
    private external fun nativeArtists(query: String): String
    private external fun nativeArtistSongs(name: String): String
    private external fun nativeBuildQueue(songsJson: String, selectedId: Long): String
    private external fun nativeCycleMode(): Int
    private external fun nativeCurrentMode(): Int
    private external fun nativeSyncMode(repeatOne: Boolean, shuffleEnabled: Boolean)
    private external fun nativeUpdatePlayback(
        playing: Boolean,
        positionMs: Long,
        durationMs: Long,
        volume: Float
    )
    private external fun nativeSetCurrentTrack(id: Long)
    private external fun nativeCurrentTrackId(): Long
    private external fun nativeIsPlaying(): Boolean
    private external fun nativePlaybackState(): String
    private external fun nativeDecodeCover(id3Tag: ByteArray, targetPx: Int): ByteArray?
    private external fun nativeDecodeImage(imageBytes: ByteArray, targetPx: Int): ByteArray?

    /** A zenekönyvtár átadása a Rust magnak (ez az igazságforrás). */
    fun setLibrary(songs: List<AudioItem>) {
        if (!loaded) return
        val array = JSONArray()
        for (song in songs) {
            array.put(
                JSONObject().apply {
                    put("id", song.id)
                    put("title", song.title)
                    put("artist", song.artist)
                    put("albumId", song.albumId)
                    put("duration", song.duration)
                    put("uri", song.contentUri.toString())
                }
            )
        }
        nativeSetLibrary(array.toString())
    }

    fun searchSongs(query: String): List<AudioItem> {
        if (!loaded) return emptyList()
        return songsFromJson(nativeSearchSongs(query))
    }

    fun artists(query: String): List<ArtistCount> {
        if (!loaded) return emptyList()
        return try {
            val array = JSONArray(nativeArtists(query))
            val result = ArrayList<ArtistCount>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                result.add(
                    ArtistCount(
                        name = obj.optString("name"),
                        count = obj.optInt("count", 0)
                    )
                )
            }
            result
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun artistSongs(name: String): List<AudioItem> {
        if (!loaded) return emptyList()
        return songsFromJson(nativeArtistSongs(name))
    }

    fun buildQueue(songs: List<AudioItem>, selectedId: Long): QueueBuild {
        if (!loaded || songs.isEmpty()) {
            return QueueBuild(songs, songs.indexOfFirst { it.id == selectedId }.coerceAtLeast(0))
        }
        val array = JSONArray()
        for (song in songs) {
            array.put(
                JSONObject().apply {
                    put("id", song.id)
                    put("title", song.title)
                    put("artist", song.artist)
                    put("albumId", song.albumId)
                    put("duration", song.duration)
                    put("uri", song.contentUri.toString())
                }
            )
        }
        return try {
            val obj = JSONObject(nativeBuildQueue(array.toString(), selectedId))
            val parsedSongs = songsFromArray(obj.optJSONArray("songs"))
            val startIndex = obj.optInt("startIndex", 0).coerceIn(0, parsedSongs.lastIndex.coerceAtLeast(0))
            if (parsedSongs.isEmpty()) QueueBuild(songs, 0) else QueueBuild(parsedSongs, startIndex)
        } catch (_: Throwable) {
            QueueBuild(songs, songs.indexOfFirst { it.id == selectedId }.coerceAtLeast(0))
        }
    }

    /** A következő lejátszási mód kódja: 0 = Összes, 1 = Egy dal, 2 = Keverés. */
    fun cycleMode(): Int {
        if (!loaded) return 0
        return nativeCycleMode()
    }

    fun currentMode(): Int {
        if (!loaded) return 0
        return nativeCurrentMode()
    }

    fun syncMode(repeatOne: Boolean, shuffleEnabled: Boolean) {
        if (!loaded) return
        nativeSyncMode(repeatOne, shuffleEnabled)
    }

    fun updatePlayback(playing: Boolean, positionMs: Long, durationMs: Long, volume: Float) {
        if (!loaded) return
        nativeUpdatePlayback(playing, positionMs, durationMs, volume)
    }

    fun setCurrentTrack(id: Long) {
        if (!loaded) return
        nativeSetCurrentTrack(id)
    }

    fun currentTrackId(): Long = if (loaded) nativeCurrentTrackId() else -1L

    fun isPlaying(): Boolean = loaded && nativeIsPlaying()

    fun playbackState(): PlaybackSnapshot? {
        if (!loaded) return null
        return try {
            val obj = JSONObject(nativePlaybackState())
            PlaybackSnapshot(
                currentTrackId = obj.optLong("currentTrackId", -1L),
                isPlaying = obj.optBoolean("isPlaying", false),
                positionMs = obj.optLong("positionMs", 0L),
                durationMs = obj.optLong("durationMs", 0L),
                volume = obj.optDouble("volume", 1.0).toFloat()
            )
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * ID3v2 tagből a beágyazott borító kiolvasása és kicsinyítése.
     * Kimenet: 8 bájt fejléc (szélesség, magasság little-endian) + RGBA pixelek.
     */
    fun decodeCover(id3Tag: ByteArray, targetPx: Int): ByteArray {
        if (!loaded || id3Tag.isEmpty()) return ByteArray(0)
        return nativeDecodeCover(id3Tag, targetPx) ?: ByteArray(0)
    }

    /**
     * Tetszőleges képbájtok (pl. albumart tartalék) kicsinyítése.
     * Kimenet: 8 bájt fejléc (szélesség, magasság little-endian) + RGBA pixelek.
     */
    fun decodeImage(imageBytes: ByteArray, targetPx: Int): ByteArray {
        if (!loaded || imageBytes.isEmpty()) return ByteArray(0)
        return nativeDecodeImage(imageBytes, targetPx) ?: ByteArray(0)
    }

    private fun songsFromJson(json: String): List<AudioItem> {
        return try {
            songsFromArray(JSONArray(json))
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun songsFromArray(array: JSONArray?): List<AudioItem> {
        if (array == null) return emptyList()
        val result = ArrayList<AudioItem>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val uri = obj.optString("uri")
            result.add(
                AudioItem(
                    id = obj.optLong("id"),
                    title = obj.optString("title", "Ismeretlen cím"),
                    artist = obj.optString("artist", "Ismeretlen előadó"),
                    albumId = obj.optLong("albumId", -1L),
                    duration = obj.optLong("duration", 0L),
                    contentUri = Uri.parse(uri)
                )
            )
        }
        return result
    }
}
