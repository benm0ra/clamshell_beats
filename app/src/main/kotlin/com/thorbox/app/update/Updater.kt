// SPDX-License-Identifier: GPL-3.0-or-later
package com.thorbox.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import com.thorbox.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * UPDATES (SET → SYSTEM): the app updates itself from the newest green dev build on GitHub, no PC needed.
 *
 *  - CHANNEL: BETA follows the tagged releases (v…, for testers); DEV follows every green build (the "dev"
 *    release). CHECK compares the newest one with this copy: by version for BETA, by commit for DEV (the
 *    release's build.txt vs BuildConfig.BUILD_SHA). A launch checks once by itself (AUTO CHECK).
 *  - GET downloads the APK (≈ 220 MB) into the app's cache with progress, then checks it against the
 *    release's SHA256SUMS.txt before anything is installed.
 *  - INSTALL saves the project and hands the APK to Android's package installer. Android asks once to allow
 *    installs from Clamshell Beats, then confirms the update; the app closes and the new build replaces it,
 *    keeping projects and presets (every dev build is signed with the same key).
 *
 * Network: only github.com (the release list, a checksum file and the APK), only when you check (or the
 * once-per-launch auto check).
 */
class Updater(private val ctx: Context, private val scope: CoroutineScope) {
    enum class Phase { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, READY, INSTALLING, ERROR }

    val phase = mutableStateOf(Phase.IDLE)
    val progress = mutableFloatStateOf(0f)
    val message = mutableStateOf("")
    /** The newest dev build: its commit (short) and branch, once checked. */
    val latest = mutableStateOf("")
    val autoCheck = mutableStateOf(prefs().getBoolean(KEY_AUTO, true))
    /** BETA: only tagged releases (v…), for testers. DEV: every green build. A release build starts on BETA, a dev build on DEV. */
    val beta = mutableStateOf(prefs().getBoolean(KEY_BETA, isReleaseBuild))
    private var latestSha = ""
    private var apkUrl = ""; private var sumsUrl = ""; private var apkName = ""
    private var job: Job? = null
    private val apk get() = File(ctx.cacheDir, "update.apk")

    val current: String get() = BuildConfig.BUILD_SHA.take(7).ifEmpty { "local" }

    fun setAuto(on: Boolean) { autoCheck.value = on; prefs().edit().putBoolean(KEY_AUTO, on).apply() }
    fun setBeta(on: Boolean) {
        beta.value = on; prefs().edit().putBoolean(KEY_BETA, on).apply()
        phase.value = Phase.IDLE; message.value = ""; latest.value = ""; apk.delete()
    }

    /** Asks GitHub for the newest build on the channel. [quiet]: from the launch check, only speaks up when there's one. */
    fun check(quiet: Boolean = false, onAvailable: (() -> Unit)? = null) {
        if (job?.isActive == true) return
        phase.value = Phase.CHECKING; message.value = "Checking…"
        job = scope.launch {
            try {
                if (beta.value) {
                    // the newest tagged release (pre-releases count: that's what a beta is)
                    val json = withContext(Dispatchers.IO) { fetchText("$API/releases?per_page=15") }
                    val arr = org.json.JSONArray(json)
                    var tag = ""; var assets: org.json.JSONArray? = null
                    for (i in 0 until arr.length()) {
                        val r = arr.getJSONObject(i)
                        if (r.optBoolean("draft") || !r.optString("tag_name").startsWith("v")) continue
                        tag = r.getString("tag_name"); assets = r.getJSONArray("assets"); break
                    }
                    if (tag.isEmpty() || assets == null) error("no beta release yet")
                    val ver = tag.removePrefix("v")
                    // the same kind of build as this one (a debug build updates to the -debug APK)
                    val want = if (BuildConfig.DEBUG) "ClamshellBeats-$ver-debug.apk" else "ClamshellBeats-$ver.apk"
                    var url = ""; var sums = ""
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        when (a.getString("name")) { want -> url = a.getString("browser_download_url"); "SHA256SUMS.txt" -> sums = a.getString("browser_download_url") }
                    }
                    if (url.isEmpty() || sums.isEmpty()) error("$tag has no APK yet (it may still be building)")
                    apkUrl = url; sumsUrl = sums; apkName = want
                    latest.value = tag
                    if (BuildConfig.VERSION_NAME == ver) { phase.value = Phase.UP_TO_DATE; message.value = "You're on the newest beta ($tag)" }
                    else { phase.value = Phase.AVAILABLE; message.value = "Beta $tag is out"; onAvailable?.invoke() }
                    return@launch
                }
                val lines = withContext(Dispatchers.IO) { fetchText("$BASE/build.txt") }.lines()
                apkUrl = "$BASE/$APK"; sumsUrl = "$BASE/SHA256SUMS.txt"; apkName = APK
                latestSha = lines.getOrNull(0)?.trim().orEmpty()
                val branch = lines.getOrNull(1)?.trim().orEmpty()
                latest.value = if (latestSha.isEmpty()) "" else "${latestSha.take(7)} ($branch)"
                val mine = BuildConfig.BUILD_SHA
                if (latestSha.isEmpty()) error("the release has no build.txt")
                if (mine.isNotEmpty() && latestSha.startsWith(mine.take(7))) {
                    phase.value = Phase.UP_TO_DATE; message.value = "You're on the newest build"
                } else {
                    phase.value = Phase.AVAILABLE; message.value = "New build ${latestSha.take(7)} from $branch"
                    onAvailable?.invoke()
                }
            } catch (e: Exception) {
                Log.w(TAG, "check failed", e)
                if (quiet) { phase.value = Phase.IDLE; message.value = "" }
                else { phase.value = Phase.ERROR; message.value = "Couldn't reach GitHub (${e.message ?: "no connection"})" }
            }
        }
    }

    /** Downloads the newest APK and checks its SHA-256 against the release's SHA256SUMS.txt. */
    fun download() {
        if (job?.isActive == true) return
        phase.value = Phase.DOWNLOADING; progress.floatValue = 0f; message.value = "Downloading…"
        job = scope.launch {
            try {
                if (apkUrl.isEmpty()) error("check first")
                val want = withContext(Dispatchers.IO) { fetchText(sumsUrl) }
                    .lines().firstOrNull { it.trim().endsWith(apkName) }?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.lowercase()
                    ?: error("the release has no checksum for $apkName")
                val got = withContext(Dispatchers.IO) { fetchFile(apkUrl, apk) { p -> scope.launch { progress.floatValue = p } } }
                if (got != want) { apk.delete(); error("the download was damaged (checksum mismatch); try again") }
                phase.value = Phase.READY; progress.floatValue = 1f
                message.value = "Ready: ${apk.length() / (1024 * 1024)} MB, checked"
            } catch (e: Exception) {
                Log.w(TAG, "download failed", e)
                phase.value = Phase.ERROR; message.value = "Download failed: ${e.message ?: "no connection"}"
            }
        }
    }

    /**
     * Hands the checked APK to Android's installer (after [beforeInstall], which saves the project). If installs
     * from this app aren't allowed yet, opens that setting instead: allow it, come back, tap INSTALL again.
     */
    fun install(beforeInstall: () -> Unit) {
        if (!apk.exists()) { phase.value = Phase.ERROR; message.value = "Download the build first"; return }
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            message.value = "Allow installs from Clamshell Beats, then come back and tap INSTALL"
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        beforeInstall()
        phase.value = Phase.INSTALLING; message.value = "Installing… the app closes and comes back updated"
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val pi = ctx.packageManager.packageInstaller
                    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                    params.setAppPackageName(ctx.packageName)
                    if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                    val id = pi.createSession(params)
                    pi.openSession(id).use { s ->
                        s.openWrite("base.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out, 1 shl 20) }; s.fsync(out) }
                        val i = Intent(ctx, InstallReceiver::class.java).setPackage(ctx.packageName)
                        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                        s.commit(PendingIntent.getBroadcast(ctx, id, i, flags).intentSender)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "install failed", e)
                phase.value = Phase.ERROR; message.value = "Install failed: ${e.message}"
            }
        }
    }

    private fun prefs() = ctx.getSharedPreferences("updates", Context.MODE_PRIVATE)

    private fun open(url: String): HttpURLConnection {
        var u = URL(url)
        repeat(6) {                                            // GitHub redirects to its file host
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000; c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "ClamshellBeats/${BuildConfig.VERSION_NAME}")
            val code = c.responseCode
            if (code in 300..399) { u = URL(u, c.getHeaderField("Location")); c.disconnect(); return@repeat }
            if (code != 200) { c.disconnect(); error("HTTP $code") }
            return c
        }
        error("too many redirects")
    }

    private fun fetchText(url: String): String = open(url).let { c -> try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() } }

    /** Streams [url] into [to], reporting 0..1; returns the file's SHA-256 (hex). */
    private fun fetchFile(url: String, to: File, onProgress: (Float) -> Unit): String {
        val c = open(url)
        try {
            val total = c.contentLengthLong.coerceAtLeast(1L)
            val md = MessageDigest.getInstance("SHA-256")
            val part = File(to.path + ".part")
            var done = 0L; var lastShown = 0f
            c.inputStream.use { inp ->
                part.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = inp.read(buf); if (n < 0) break
                        out.write(buf, 0, n); md.update(buf, 0, n); done += n
                        val p = done.toFloat() / total
                        if (p - lastShown >= 0.01f) { lastShown = p; onProgress(p) }
                    }
                }
            }
            if (!part.renameTo(to)) { to.delete(); if (!part.renameTo(to)) error("couldn't save the download") }
            return md.digest().joinToString("") { "%02x".format(it) }
        } finally { c.disconnect() }
    }

    companion object {
        private const val TAG = "Thorbox"
        private const val KEY_AUTO = "auto"
        private const val KEY_BETA = "beta"
        private const val API = "https://api.github.com/repos/benm0ra/clamshell_beats"
        /** A tagged release build (versionName like 0.9.0-beta.1), not a CI dev build (0.0.0-ci.N+sha) or a local one. */
        val isReleaseBuild: Boolean get() = !BuildConfig.VERSION_NAME.startsWith("0.0.0")
        /** The optimized build. (The release has a -debug one beside it: copies from before this look for that name, and so do the PC's screenshots.) */
        private const val APK = "ClamshellBeats-dev.apk"
        private const val BASE = "https://github.com/benm0ra/clamshell_beats/releases/download/dev"
        /** The installer's last word, for the UI (set by [InstallReceiver]). */
        val lastResult = mutableStateOf("")
    }
}

/** Android's package installer reports here: it may first need you to confirm the update. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                              else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                // only ever the system installer's own confirmation screen
                if (confirm != null) context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.lastResult.value = "Updated"
            else -> {
                val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
                Log.w("Thorbox", "update install failed: $why")
                Updater.lastResult.value = if (why.contains("DOWNGRADE", true))
                    "Android won't install an older build over a newer one (that build is from another branch)"
                    else "Install failed: $why"
            }
        }
    }
}
