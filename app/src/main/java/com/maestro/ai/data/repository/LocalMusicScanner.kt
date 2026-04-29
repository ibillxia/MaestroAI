package com.maestro.ai.data.repository

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.Song

/**
 * Scans local audio files via MediaStore and caches results in PrefsManager.
 * Scanned songs use content:// URIs which ExoPlayer handles natively.
 */
object LocalMusicScanner {

    private const val TAG = "LocalMusicScanner"

    /**
     * Scan device for audio files. Returns scanned songs and caches them.
     */
    fun scan(context: Context): List<Song> {
        val songs = mutableListOf<Song>()

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA, // file path (deprecated but still works)
        )

        // Filter out short clips (< 30s) and non-music
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 30000"
        val sortOrder = "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"

        try {
            context.contentResolver.query(collection, projection, selection, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol) ?: continue
                    val artist = cursor.getString(artistCol) ?: "<unknown>"
                    val album = cursor.getString(albumCol) ?: ""
                    val albumId = cursor.getLong(albumIdCol)
                    val duration = cursor.getLong(durationCol)

                    // Build content:// URI for playback
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id
                    )

                    // Album art URI
                    val albumArtUri = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"), albumId
                    )

                    songs.add(Song(
                        id = id,
                        name = title,
                        artist = if (artist == "<unknown>") "Unknown" else artist,
                        album = album,
                        coverUrl = albumArtUri.toString(),
                        duration = duration,
                        url = contentUri.toString()  // content:// URI, ExoPlayer handles natively
                    ))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Scan failed: ${e.message}")
        }

        Log.d(TAG, "Scanned ${songs.size} local songs")

        // Cache to PrefsManager
        PrefsManager.saveLocalSongs(songs)
        PrefsManager.saveLocalScanTime(System.currentTimeMillis())

        return songs
    }

    /**
     * Get cached local songs (no scan). Returns empty if never scanned.
     */
    fun getCached(): List<Song> = PrefsManager.loadLocalSongs()

    /**
     * Search local songs by keyword (name, artist, album).
     */
    fun search(keywords: String, limit: Int = 10): List<Song> {
        val cached = getCached()
        if (cached.isEmpty() || keywords.isBlank()) return emptyList()

        val terms = keywords.lowercase().split(" ", ",", "，").filter { it.isNotBlank() }
        return cached.filter { song ->
            val haystack = "${song.name} ${song.artist} ${song.album}".lowercase()
            terms.any { haystack.contains(it) }
        }.take(limit)
    }

    /**
     * Get song count without loading full list.
     */
    fun getCachedCount(): Int = getCached().size

    fun getLastScanTime(): Long = PrefsManager.loadLocalScanTime()
}
