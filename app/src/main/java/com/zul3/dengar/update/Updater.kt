package com.zul3.dengar.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.zul3.dengar.download.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Checks the "latest" GitHub release of zul3/dengar for a newer APK, downloads it and
 * hands it to Android's installer. The release notes say "Version 1.0.N", where N is the
 * versionCode (the Actions run number), so that is what we compare.
 */
object Updater {
    private const val RELEASE_API = "https://api.github.com/repos/zul3/dengar/releases/tags/latest"
    private const val APK_NAME = "dengar.apk"
    private val VERSION_RE = Regex("""Version\s+(\d+)\.(\d+)\.(\d+)""")

    data class Release(val versionCode: Long, val versionName: String, val apkUrl: String, val size: Long)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class UpToDate(val versionName: String) : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val progress: Float) : State
        data class Ready(val release: Release, val file: File) : State
        data class NeedsPermission(val release: Release, val file: File) : State
        data class Failed(val message: String, val release: Release? = null) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    fun installedCode(ctx: Context): Long {
        return PackageInfoCompat.getLongVersionCode(ctx.packageManager.getPackageInfo(ctx.packageName, 0))
    }

    fun installedName(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""

    fun check(ctx: Context) {
        val app = ctx.applicationContext
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = State.Checking
            _state.value = try {
                val rel = fetchRelease()
                if (rel.versionCode > installedCode(app)) State.Available(rel)
                else State.UpToDate(installedName(app))
            } catch (e: Exception) {
                State.Failed("Couldn't check for updates. ${e.message ?: "Check your internet and try again."}")
            }
        }
    }

    private fun fetchRelease(): Release {
        val req = Request.Builder()
            .url(RELEASE_API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Dengar-app")
            .build()
        val json = Http.client.newCall(req).execute().use { r ->
            if (r.code == 404) throw IllegalStateException("No release found. A new build may be in progress, try again in a few minutes.")
            if (!r.isSuccessful) throw IllegalStateException("GitHub answered ${r.code}.")
            JSONObject(r.body?.string() ?: throw IllegalStateException("Empty answer from GitHub."))
        }
        val text = json.optString("body") + " " + json.optString("name")
        val m = VERSION_RE.find(text) ?: throw IllegalStateException("The release has no version number.")
        val (major, minor, patch) = m.destructured
        val assets = json.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name") == APK_NAME) {
                return Release(
                    versionCode = patch.toLong(),
                    versionName = "$major.$minor.$patch",
                    apkUrl = a.getString("browser_download_url"),
                    size = a.optLong("size", -1),
                )
            }
        }
        throw IllegalStateException("The release has no APK yet. Try again in a few minutes.")
    }

    fun download(ctx: Context, rel: Release) {
        val app = ctx.applicationContext
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = State.Downloading(rel, 0f)
            try {
                val dir = File(app.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val out = File(dir, "dengar-${rel.versionName}.apk")
                val req = Request.Builder().url(rel.apkUrl).header("User-Agent", "Dengar-app").build()
                Http.client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) throw IllegalStateException("Download failed (${r.code}).")
                    val body = r.body ?: throw IllegalStateException("Empty download.")
                    val total = body.contentLength().takeIf { it > 0 } ?: rel.size
                    body.byteStream().use { input ->
                        out.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            var lastShown = -1
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                done += n
                                if (total > 0) {
                                    val pct = (done * 100 / total).toInt()
                                    if (pct != lastShown) {
                                        lastShown = pct
                                        _state.value = State.Downloading(rel, (done.toFloat() / total).coerceIn(0f, 1f))
                                    }
                                }
                            }
                        }
                    }
                }
                if (rel.size > 0 && out.length() != rel.size) {
                    out.delete()
                    throw IllegalStateException("The download was incomplete. Try again.")
                }
                checkApk(app, out)
                _state.value = State.Ready(rel, out)
                withContext(Dispatchers.Main) { install(app) }
            } catch (e: Exception) {
                _state.value = State.Failed(e.message ?: "Download failed. Try again.", rel)
            }
        }
    }

    /** Makes sure the file really is a newer Dengar before handing it to the installer. */
    private fun checkApk(ctx: Context, file: File) {
        val info = ctx.packageManager.getPackageArchiveInfo(file.path, 0)
            ?: run { file.delete(); throw IllegalStateException("The downloaded file isn't a valid app. Try again.") }
        if (info.packageName != ctx.packageName) {
            file.delete(); throw IllegalStateException("The downloaded file isn't Dengar.")
        }
        val code = PackageInfoCompat.getLongVersionCode(info)
        if (code <= installedCode(ctx)) {
            file.delete(); throw IllegalStateException("You already have this version or newer.")
        }
    }

    /** Opens Android's installer for the downloaded APK, or asks for permission first. */
    fun install(ctx: Context) {
        val s = _state.value
        val (rel, file) = when (s) {
            is State.Ready -> s.release to s.file
            is State.NeedsPermission -> s.release to s.file
            else -> return
        }
        if (!file.exists()) {
            _state.value = State.Failed("The downloaded update is gone. Tap Update again.", rel)
            return
        }
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            _state.value = State.NeedsPermission(rel, file)
            return
        }
        _state.value = State.Ready(rel, file)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(intent)
        } catch (e: Exception) {
            _state.value = State.Failed("Couldn't open the installer. ${e.message ?: ""}".trim(), rel)
        }
    }

    /** Opens the system screen where the user lets Dengar install apps. */
    fun openInstallPermission(ctx: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(intent) }
    }
}
