package com.zul3.dengar.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Keeps chosen playlists in a folder the user picks (like Music/Dengar), outside the app's
 * own storage, so they survive an uninstall. The folder holds:
 *  - songs/ and covers/ with the files,
 *  - dengar-backup.json, which Restore reads back,
 *  - one .m3u per playlist, so other music players can play them too.
 * Files are only added or updated here, never deleted.
 */
object Backup {
    private const val INDEX = "dengar-backup.json"
    private const val BINARY = "application/octet-stream"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private lateinit var app: Context

    @OptIn(FlowPreview::class)
    fun init(ctx: Context) {
        app = ctx.applicationContext
        // Any change to the library (a new song, a renamed or kept playlist) syncs a few seconds later.
        scope.launch { Library.state.debounce(3000).collect { syncNow() } }
        scope.launch { Settings.saveFolder.drop(1).collect { syncNow() } }
    }

    /** The picked folder, if the app can still write to it. */
    fun folder(): Uri? {
        val s = Settings.saveFolder.value.ifBlank { return null }
        val uri = Uri.parse(s)
        val ok = app.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        return if (ok) uri else null
    }

    fun folderName(): String? = folder()?.let { DocumentFile.fromTreeUri(app, it)?.name }

    fun setFolder(uri: Uri) {
        app.contentResolver.takePersistableUriPermission(
            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        Settings.setSaveFolder(uri.toString())
    }

    private suspend fun syncNow() {
        mutex.withLock {
            runCatching { sync() }.onFailure { toast("Couldn't save playlists to your folder: ${it.message ?: it.javaClass.simpleName}") }
        }
    }

    private fun sync() {
        val uri = folder() ?: return
        val root = DocumentFile.fromTreeUri(app, uri) ?: return
        val state = Library.state.value
        val keep = state.playlists.filter { it.saved }
        val indexFile = root.findFile(INDEX)
        if (keep.isEmpty() && indexFile == null) return

        val songsDir = dir(root, "songs")
        val coversDir = dir(root, "covers")
        val haveSongs = songsDir.listFiles().associateBy { it.name ?: "" }
        val haveCovers = coversDir.listFiles().associateBy { it.name ?: "" }

        val songs = keep.flatMap { it.songIds }.distinct().mapNotNull { state.song(it) }
        for (song in songs) {
            val src = Library.fileOf(song)
            if (!src.exists()) continue
            val old = haveSongs[song.fileName]
            if (old == null || old.length() != src.length()) copyOut(src, songsDir, old, song.fileName)
            Library.thumbOf(song)?.let { t ->
                if (haveCovers[t.name] == null) copyOut(t, coversDir, null, t.name)
            }
        }

        // Playlists saved earlier (maybe before a reinstall) that aren't in the app now stay in the
        // folder, unless the user deleted them in the app.
        val dropped = Settings.droppedSaved
        val inApp = state.playlists.map { it.id }.toSet()
        val old = indexFile?.let { runCatching { JSONObject(read(it)) }.getOrNull() }
        val oldPlaylists = old?.optJSONArray("playlists").objects()
            .filter { it.getString("id") !in inApp && it.getString("id") !in dropped }
        val oldSongs = old?.optJSONArray("songs").objects().associateBy { it.getString("id") }

        val outSongs = LinkedHashMap<String, JSONObject>()
        oldPlaylists.forEach { p ->
            p.optJSONArray("songIds")?.let { a -> (0 until a.length()).map { a.getString(it) } }?.forEach { id ->
                oldSongs[id]?.let { outSongs[id] = it }
            }
        }
        songs.forEach { outSongs[it.id] = songJson(it) }
        val outPlaylists = oldPlaylists + keep.map { p ->
            JSONObject().put("id", p.id).put("name", p.name).put("sourceUrl", p.sourceUrl ?: "")
                .put("songIds", JSONArray(p.songIds.filter { id -> state.song(id) != null }))
        }
        val index = JSONObject().put("version", 1)
            .put("songs", JSONArray(outSongs.values.toList()))
            .put("playlists", JSONArray(outPlaylists))
        write(root, indexFile, INDEX, index.toString(2).toByteArray())

        // An .m3u per kept playlist, for other music players.
        val names = root.listFiles().associateBy { it.name ?: "" }
        for (p in keep) {
            val name = safeName(p.name) + ".m3u"
            val text = buildString {
                appendLine("#EXTM3U")
                p.songIds.mapNotNull { state.song(it) }.forEach {
                    appendLine("#EXTINF:${it.durationSec},${it.artist} - ${it.title}")
                    appendLine("songs/${it.fileName}")
                }
            }
            write(root, names[name], name, text.toByteArray())
        }
        Settings.clearDropped(dropped)
    }

    /** Reads playlists back from a folder. Returns a short message for the user. */
    suspend fun restore(uri: Uri): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            val root = DocumentFile.fromTreeUri(app, uri) ?: return@withLock "Couldn't open that folder."
            val indexFile = root.findFile(INDEX)
                ?: return@withLock "No saved Dengar playlists in that folder. Pick the folder you saved them to."
            setFolder(uri)
            val o = JSONObject(read(indexFile))
            val songsDir = root.findFile("songs")
            val coversDir = root.findFile("covers")
            val haveSongs = songsDir?.listFiles()?.associateBy { it.name ?: "" } ?: emptyMap()
            val haveCovers = coversDir?.listFiles()?.associateBy { it.name ?: "" } ?: emptyMap()

            val restored = ArrayList<Song>()
            for (j in o.optJSONArray("songs").objects()) {
                val id = j.getString("id")
                val fileName = j.getString("fileName")
                val existing = Library.song(id)
                if (existing != null && Library.fileOf(existing).exists()) continue
                val doc = haveSongs[fileName] ?: continue
                val dest = File(Library.musicDir, fileName)
                copyIn(doc, dest)
                val thumb = j.optString("thumbFile").ifBlank { null }?.let { t ->
                    haveCovers[t]?.let { c -> runCatching { copyIn(c, File(Library.thumbDir, t)); t }.getOrNull() }
                }
                restored += Song(
                    id = id,
                    title = j.optString("title"),
                    artist = j.optString("artist"),
                    durationSec = j.optLong("durationSec"),
                    fileName = fileName,
                    thumbFile = thumb,
                    sourceUrl = j.optString("sourceUrl"),
                    sizeBytes = dest.length(),
                    addedAt = j.optLong("addedAt").takeIf { it > 0 } ?: System.currentTimeMillis(),
                    highQuality = j.optBoolean("highQuality"),
                )
            }
            val playlists = o.optJSONArray("playlists").objects().map { p ->
                Playlist(
                    id = p.getString("id"),
                    name = p.getString("name"),
                    songIds = p.optJSONArray("songIds")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
                    sourceUrl = p.optString("sourceUrl").ifBlank { null },
                    saved = true,
                )
            }
            Library.restore(restored, playlists)
            "Restored ${playlists.size} playlist${if (playlists.size == 1) "" else "s"} and ${restored.size} song${if (restored.size == 1) "" else "s"}."
        }
    }

    private fun songJson(s: Song) = JSONObject()
        .put("id", s.id).put("title", s.title).put("artist", s.artist)
        .put("durationSec", s.durationSec).put("fileName", s.fileName)
        .put("thumbFile", s.thumbFile ?: "").put("sourceUrl", s.sourceUrl)
        .put("addedAt", s.addedAt).put("highQuality", s.highQuality)

    private fun dir(parent: DocumentFile, name: String): DocumentFile =
        parent.findFile(name)?.takeIf { it.isDirectory } ?: parent.createDirectory(name)
            ?: error("Couldn't make the $name folder")

    private fun copyOut(src: File, dir: DocumentFile, existing: DocumentFile?, name: String) {
        val doc = existing ?: dir.createFile(BINARY, name) ?: error("Couldn't save $name")
        app.contentResolver.openOutputStream(doc.uri, "wt").use { out ->
            requireNotNull(out) { "Couldn't write $name" }
            src.inputStream().use { it.copyTo(out) }
        }
    }

    private fun copyIn(doc: DocumentFile, dest: File) {
        val tmp = File(dest.path + ".part")
        app.contentResolver.openInputStream(doc.uri).use { input ->
            requireNotNull(input) { "Couldn't read ${doc.name}" }
            tmp.outputStream().use { input.copyTo(it) }
        }
        dest.delete()
        tmp.renameTo(dest)
    }

    private fun write(dir: DocumentFile, existing: DocumentFile?, name: String, bytes: ByteArray) {
        val doc = existing ?: dir.createFile(BINARY, name) ?: error("Couldn't save $name")
        app.contentResolver.openOutputStream(doc.uri, "wt").use { out ->
            requireNotNull(out) { "Couldn't write $name" }
            out.write(bytes)
        }
    }

    private fun read(doc: DocumentFile): String =
        app.contentResolver.openInputStream(doc.uri).use { requireNotNull(it).readBytes().decodeToString() }

    private fun safeName(name: String) =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(80).ifBlank { "Playlist" }

    private fun toast(msg: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(app, msg, Toast.LENGTH_LONG).show() }
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
}
