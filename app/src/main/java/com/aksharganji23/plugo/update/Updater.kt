package com.aksharganji23.plugo.update

import android.app.DownloadManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import com.aksharganji23.plugo.BuildConfig
import com.aksharganji23.plugo.data.Prefs
import com.aksharganji23.plugo.notify.MessageBank
import com.aksharganji23.plugo.notify.Notifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(val tag: String, val notes: String, val apkUrl: String, val apkName: String, val shaUrl: String) {
    fun toJson(): String = JSONObject().apply {
        put("tag", tag); put("notes", notes); put("apkUrl", apkUrl); put("apkName", apkName); put("shaUrl", shaUrl)
    }.toString()

    companion object {
        fun fromJson(s: String?): UpdateInfo? = try {
            if (s.isNullOrBlank()) null else JSONObject(s).run {
                UpdateInfo(getString("tag"), optString("notes"), getString("apkUrl"), getString("apkName"), optString("shaUrl"))
            }
        } catch (_: Exception) { null }
    }
}

/** What the update banner on Home shows. */
sealed class UpdateState {
    object None : UpdateState()
    object Checking : UpdateState()
    data class Available(val info: UpdateInfo) : UpdateState()
    data class Downloading(val info: UpdateInfo) : UpdateState()
    data class Ready(val info: UpdateInfo) : UpdateState()
    data class Failed(val reason: String) : UpdateState()
    object UpToDate : UpdateState()
}

/**
 * In-app updates from GitHub Releases (same idea as ClassVibe).
 *  - Checks ONLY when you open the app (at most every 3 hours) or tap "Check for updates". No background checks.
 *  - Downloads Plugo-vX.Y.Z.apk with Android's DownloadManager into Downloads/Plugo.
 *  - Verifies the SHA-256 checksum and that it's signed with the same key, then you tap it to install.
 *    Your history stays – Android keeps app data on update.
 */
object Updater {
    val state = MutableStateFlow<UpdateState>(UpdateState.None)

    private val repo get() = BuildConfig.GITHUB_REPO
    val version: String get() = BuildConfig.VERSION_NAME
    val releasesUrl: String get() = "https://github.com/$repo/releases"

    fun restore(context: Context) {
        val info = UpdateInfo.fromJson(Prefs.getString(context, "upd_info"))
        if (info == null || !isNewer(info.tag)) {
            Prefs.putString(context, "upd_info", null); Prefs.putString(context, "upd_ready", null)
            cleanupDownloads(context)
            return
        }
        state.value = if (Prefs.getString(context, "upd_ready") == info.tag) UpdateState.Ready(info) else UpdateState.Available(info)
    }

    suspend fun checkOnOpen(context: Context) {
        if (BuildConfig.DEBUG) return
        val last = Prefs.getLong(context, "upd_last")
        if (System.currentTimeMillis() - last < 3 * 3_600_000L) return
        check(context, manual = false)
    }

    suspend fun check(context: Context, manual: Boolean) {
        if (state.value is UpdateState.Downloading) return
        if (manual) state.value = UpdateState.Checking
        val result = withContext(Dispatchers.IO) {
            try { Result.success(latest()) } catch (e: Exception) { Result.failure(e) }
        }
        Prefs.putLong(context, "upd_last", System.currentTimeMillis())
        result.onSuccess { info ->
            if (info != null && isNewer(info.tag)) {
                Prefs.putString(context, "upd_info", info.toJson())
                state.value = if (Prefs.getString(context, "upd_ready") == info.tag) UpdateState.Ready(info) else UpdateState.Available(info)
            } else {
                Prefs.putString(context, "upd_info", null)
                state.value = if (manual) UpdateState.UpToDate else UpdateState.None
            }
        }.onFailure {
            state.value = if (manual) UpdateState.Failed(explain(it)) else state.value.takeIf { s -> s is UpdateState.Available || s is UpdateState.Ready } ?: UpdateState.None
        }
    }

    private fun explain(e: Throwable): String = when (e) {
        is java.net.UnknownHostException, is java.net.SocketTimeoutException, is java.net.ConnectException ->
            "Internet ledu bro (or network blocks GitHub). Mobile data try cheyyi."
        is HttpError -> if (e.code == 403 || e.code == 429) "Too many checks from this network 😅 Konchem sepu aagi try cheyyi." else "GitHub answered ${e.code}."
        else -> e.message ?: "Check failed"
    }

    class HttpError(val code: Int) : Exception("HTTP $code")

    private fun open(url: String, follow: Boolean = true) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 15_000; instanceFollowRedirects = follow; useCaches = false
        setRequestProperty("Accept", "application/vnd.github+json")
        setRequestProperty("User-Agent", "Plugo-Android/$version")
    }

    private fun get(url: String): String {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) throw HttpError(c.responseCode)
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun apkName(tag: String) = "Plugo-$tag.apk"

    /** GitHub API first (has release notes); if it's rate-limited, the releases/latest redirect (no limit). */
    private fun latest(): UpdateInfo? {
        try {
            val r = JSONObject(get("https://api.github.com/repos/$repo/releases/latest"))
            val tag = r.getString("tag_name")
            val assets = r.optJSONArray("assets")
            var apkUrl = ""; var shaUrl = ""; var name = apkName(tag)
            if (assets != null) for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val n = a.getString("name")
                if (n.endsWith(".apk")) { apkUrl = a.getString("browser_download_url"); name = n }
                if (n.endsWith(".apk.sha256")) shaUrl = a.getString("browser_download_url")
            }
            if (apkUrl.isBlank()) return null
            return UpdateInfo(tag, r.optString("body"), apkUrl, name, shaUrl)
        } catch (e: HttpError) {
            if (e.code != 403 && e.code != 429) throw e
        }
        val c = open("https://github.com/$repo/releases/latest", follow = false)
        val location = try {
            if (c.responseCode !in 300..399) throw HttpError(c.responseCode)
            c.getHeaderField("Location") ?: throw HttpError(c.responseCode)
        } finally { c.disconnect() }
        val tag = location.substringAfter("/releases/tag/", "").substringBefore('?').ifBlank { return null }
        val base = "https://github.com/$repo/releases/download/$tag/${apkName(tag)}"
        return UpdateInfo(tag, "", base, apkName(tag), "$base.sha256")
    }

    fun isNewer(tag: String): Boolean = compare(tag.removePrefix("v"), version) > 0

    /** Semantic version compare: 1.2.0 > 1.2.0-beta.1 > 1.1.9 */
    fun compare(a: String, b: String): Int {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }.let { it + List(3) { 0 } }.take(3)
        val pa = parts(a); val pb = parts(b)
        for (i in 0..2) if (pa[i] != pb[i]) return pa[i].compareTo(pb[i])
        val ra = a.substringAfter('-', ""); val rb = b.substringAfter('-', "")
        return when {
            ra == rb -> 0
            ra.isEmpty() -> 1
            rb.isEmpty() -> -1
            else -> ra.compareTo(rb)
        }
    }

    /** Release notes are Markdown; show clean text. */
    fun plainNotes(md: String): String = md.lines().joinToString("\n") { line ->
        line.trim().replace(Regex("""^#{1,6}\s*"""), "").replace(Regex("""^[-*+]\s+"""), "• ")
            .replace(Regex("""\*\*(.+?)\*\*"""), "$1").replace(Regex("""`([^`]*)`"""), "$1")
    }.replace(Regex("\n{3,}"), "\n\n").trim()

    fun download(context: Context, info: UpdateInfo) {
        val dm = context.getSystemService(DownloadManager::class.java)
        val req = DownloadManager.Request(Uri.parse(info.apkUrl))
            .setTitle("Plugo ${info.tag}")
            .setDescription("Downloading update…")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        if (Build.VERSION.SDK_INT >= 29) {
            // Downloads/Plugo – tap it there (or on the notification) to install.
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Plugo/${info.apkName}")
        } else {
            File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), info.apkName).delete()
            req.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, info.apkName)
        }
        val id = dm.enqueue(req)
        Prefs.putLong(context, "upd_dl_id", id)
        Prefs.putString(context, "upd_info", info.toJson())
        state.value = UpdateState.Downloading(info)
    }

    /**
     * Deletes update APKs that Plugo downloaded and no longer needs – like WhatsApp, nothing is left in Downloads.
     * Runs right after an update installs, and on app start. A download for a version newer than the
     * installed one is kept (that's the update you haven't installed yet).
     */
    fun cleanupDownloads(context: Context) {
        try {
            val dm = context.getSystemService(DownloadManager::class.java)
            // DownloadManager only returns downloads made by Plugo itself.
            dm.query(DownloadManager.Query()).use { c ->
                val idCol = c.getColumnIndex(DownloadManager.COLUMN_ID)
                val titleCol = c.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val statusCol = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val tag = c.getString(titleCol).orEmpty().removePrefix("Plugo ").trim()
                    val failed = c.getInt(statusCol) == DownloadManager.STATUS_FAILED
                    if (failed || tag.isBlank() || !isNewer(tag)) dm.remove(id) // also deletes the file
                }
            }
        } catch (_: Exception) {}
    }

    fun downloadsIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 300, Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /**
     * Opens the Downloads list, where tapping Plugo-vX.Y.Z.apk installs it with Android's own installer.
     * Plugo deliberately doesn't install apps itself – apps that do are what Play Protect flags (learned from ClassVibe).
     */
    fun openInstaller(context: Context) {
        try {
            context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }

    // ---------------- verification ----------------

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo?): Set<String>? {
        info ?: return null
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else info.signatures
        return sigs?.map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }?.toSet()
    }

    @Suppress("DEPRECATION")
    private val sigFlag get() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    /** Null when the download is safe to install, otherwise the reason. */
    fun verify(context: Context, id: Long, info: UpdateInfo): String? {
        val dm = context.getSystemService(DownloadManager::class.java)
        val tmp = File(context.cacheDir, "update-check.apk")
        try {
            dm.openDownloadedFile(id).use { pfd ->
                android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input -> tmp.outputStream().use { input.copyTo(it) } }
            }
            if (info.shaUrl.isNotBlank()) {
                val expected = try { get(info.shaUrl).trim().split(Regex("""\s+""")).first().lowercase() } catch (_: Exception) { null }
                    ?: return "Checksum download avvaledu."
                if (sha256(tmp) != expected) return "Checksum match avvaledu – file corrupt aindi."
            }
            val archive = context.packageManager.getPackageArchiveInfo(tmp.absolutePath, sigFlag) ?: return "Idi valid APK kaadu."
            if (archive.packageName != context.packageName) return "Idi vere app APK."
            val theirs = signers(archive)
            val ours = signers(context.packageManager.getPackageInfo(context.packageName, sigFlag))
            if (theirs != null && ours != null && theirs.intersect(ours).isEmpty()) return "Signature match avvaledu – install cheyyakudadu."
            return null
        } catch (e: Exception) {
            return "Download read cheyyalekapoyam: ${e.message}"
        } finally {
            tmp.delete()
        }
    }
}

/** Runs when the update download finishes: verifies it, then says it's ready. */
class DownloadCompleteReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
        if (id < 0 || id != Prefs.getLong(context, "upd_dl_id", -2)) return
        val info = UpdateInfo.fromJson(Prefs.getString(context, "upd_info")) ?: return
        val pending = goAsync()
        Thread {
            try {
                val problem = Updater.verify(context, id, info)
                if (problem == null) {
                    Prefs.putString(context, "upd_ready", info.tag)
                    Updater.state.value = UpdateState.Ready(info)
                    Notifier.update(
                        context, "Plugo ${info.tag} ready ✅",
                        MessageBank.pick(context, "update_ready", mapOf("ver" to info.tag)),
                        Updater.downloadsIntent(context)
                    )
                } else {
                    context.getSystemService(DownloadManager::class.java).remove(id)
                    Updater.state.value = UpdateState.Failed(problem)
                    Notifier.update(context, "⚠️ Update blocked", problem, Notifier.openApp(context))
                }
            } finally {
                pending.finish()
            }
        }.start()
    }
}
