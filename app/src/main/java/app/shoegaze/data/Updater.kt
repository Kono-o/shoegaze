package app.shoegaze.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
import android.util.Log
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import app.shoegaze.BuildConfig
import app.shoegaze.engine.parse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A published version. [sha256] is what GitHub says the file should hash to. */
data class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String)

/** Reads GitHub's "latest release" answer. Null when it has no APK that can be verified. */
fun releaseFrom(json: String, trusted: String): Release? = runCatching {
    val o = parse(json); fun JsonObject.text(k: String) = this[k]?.jsonPrimitive?.contentOrNull
    if (o.text("draft") == "true" || o.text("prerelease") == "true") return null
    val apk = o["assets"]!!.jsonArray.map { it.jsonObject }.firstOrNull { it.text("name")?.endsWith(".apk") == true } ?: return null
    val url = apk.text("browser_download_url")!!; val digest = apk.text("digest")?.removePrefix("sha256:")?.lowercase()
    if (!url.startsWith(trusted) || digest == null || !Regex("[0-9a-f]{64}").matches(digest)) return null
    Release(o.text("tag_name")!!.removePrefix("v"), o.text("body").orEmpty().trim(), url, apk["size"]!!.jsonPrimitive.longOrNull!!, digest)
}.getOrNull()

fun newer(candidate: String, than: String): Boolean {
    fun parts(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(candidate); val b = parts(than)
    for (i in 0 until maxOf(a.size, b.size)) { val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }; if (x != y) return x > y }
    return false
}

sealed interface UpdateStep {
    data object Idle : UpdateStep
    data object Checking : UpdateStep
    data class Offer(val release: Release) : UpdateStep
    data class Fetching(val release: Release, val part: Float) : UpdateStep
    /** Android wants a yes in its own settings before an app may install things. */
    data class NeedsPermission(val release: Release) : UpdateStep
    data class Installing(val release: Release) : UpdateStep
    data class Failed(val release: Release, val why: String) : UpdateStep
}

/** Looks for a newer version on GitHub, downloads it, checks it and hands it to Android's installer. */
class Updater(private val context: Context, private val prefs: SharedPreferences) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val file = File(context.cacheDir, "update.apk")
    private var job: Job? = null
    val step = MutableStateFlow<UpdateStep>(UpdateStep.Idle)

    /** [asked] means the user pressed the button, so "nothing new" and failures are worth saying. */
    fun check(asked: Boolean, say: (String) -> Unit = {}) {
        if (job?.isActive == true || step.value !is UpdateStep.Idle) return
        if (asked) step.value = UpdateStep.Checking
        job = scope.launch {
            try {
                val c = open(BuildConfig.FEED).apply { setRequestProperty("Accept", "application/vnd.github+json") }
                val text = try { when (c.responseCode) { 200 -> c.inputStream.use { it.readNBytesCompat(512 * 1024) }.decodeToString(); 404 -> null; else -> error("GitHub answered ${c.responseCode}") } } finally { c.disconnect() }
                ensureActive()
                val r = text?.let { releaseFrom(it, BuildConfig.TRUSTED) }
                if (r == null || !newer(r.version, BuildConfig.VERSION_NAME)) { file.delete(); if (asked) say("You have the newest version") }
                else if (asked || prefs.getString("skipped", null) != r.version) step.value = UpdateStep.Offer(r)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Log.w("Shoegaze", "update check", e); if (asked && step.value == UpdateStep.Checking) say("Couldn't reach GitHub. Check your connection and try again.") }
            finally { if (asked) step.compareAndSet(UpdateStep.Checking, UpdateStep.Idle) }
        }
    }

    fun later() { job?.cancel(); step.value = UpdateStep.Idle }
    fun skip(r: Release) { prefs.edit { putString("skipped", r.version) }; later() }

    fun install(r: Release) {
        if (!context.packageManager.canRequestPackageInstalls()) { step.value = UpdateStep.NeedsPermission(r); return }
        job?.cancel()
        job = scope.launch {
            try {
                if (!(file.length() == r.size && hash(file) == r.sha256)) { step.value = UpdateStep.Fetching(r, 0f); fetch(r) }
                step.value = UpdateStep.Installing(r)
                vet(); commit()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                Log.w("Shoegaze", "update", e)
                step.value = UpdateStep.Failed(r, if (e is java.io.IOException) "The download stopped. Check your connection and free space, then try again." else e.message ?: "The update couldn't be installed")
            }
        }
    }
    fun permissionPage() = Intent(ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    private suspend fun fetch(r: Release) {
        val sum = MessageDigest.getInstance("SHA-256"); val c = open(r.url); var got = 0L; var shown = 0f
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            c.inputStream.use { i -> file.outputStream().use { o ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val n = i.read(buf); if (n < 0) break
                    got += n; if (got > r.size) error("The download was bigger than it should be, so it was thrown away")
                    o.write(buf, 0, n); sum.update(buf, 0, n)
                    val part = got.toFloat() / r.size; if (part - shown > 0.01f) { shown = part; step.value = UpdateStep.Fetching(r, part) }
                }
            } }
        } catch (e: Exception) { file.delete(); throw e } finally { c.disconnect() }
        if (got < r.size) { file.delete(); throw java.io.IOException("short download") }
        if (sum.digest().hex() != r.sha256) { file.delete(); error("The download didn't match what was published, so it was thrown away") }
    }

    /** The file has to be this app, and newer. Android itself refuses one signed by anybody else. */
    private fun vet() {
        val pm = context.packageManager; val mine = pm.getPackageInfo(context.packageName, 0)
        val i = checkNotNull(pm.getPackageArchiveInfo(file.path, 0)) { "The download is damaged. Try again." }
        check(i.packageName == context.packageName && PackageInfoCompat.getLongVersionCode(i) > PackageInfoCompat.getLongVersionCode(mine)) { "That download isn't a newer Shoegaze" }
    }

    private fun commit() {
        val pi = context.packageManager.packageInstaller
        for (s in pi.mySessions) runCatching { pi.abandonSession(s.sessionId) }
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName); setSize(file.length()); setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(p)
        pi.openSession(id).use { s ->
            s.openWrite("shoegaze.apk", 0, file.length()).use { o -> file.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            // The installer fills in the result, so this one has to be mutable. It is explicit and stays inside the app.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            s.commit(PendingIntent.getBroadcast(context, id, Intent(context, InstallResult::class.java), flags).intentSender)
        }
    }
    fun finished(ok: Boolean, why: String?) {
        val r = (step.value as? UpdateStep.Installing)?.release ?: return
        step.value = if (ok) UpdateStep.Idle else UpdateStep.Failed(r, why ?: "Android didn't install the update")
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 12_000; readTimeout = 20_000; setRequestProperty("User-Agent", "Shoegaze-Android")
    }
    private fun hash(f: File) = MessageDigest.getInstance("SHA-256").also { d -> f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } } }.digest().hex()
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val b = ByteArray(16 * 1024)
        while (true) { val n = read(b); if (n < 0) return out.toByteArray(); out.write(b, 0, n); check(out.size() <= max) { "GitHub's answer was too long" } }
    }
}

/** Hears back from Android's installer. */
class InstallResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updater = (context.applicationContext as app.shoegaze.ShoegazeApp).updater
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                ?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { updater.finished(false, "Open Shoegaze and try the update again") } }
            PackageInstaller.STATUS_SUCCESS -> updater.finished(true, null)
            PackageInstaller.STATUS_FAILURE_ABORTED -> updater.finished(false, "The update was cancelled")
            PackageInstaller.STATUS_FAILURE_STORAGE -> updater.finished(false, "There isn't enough free space for the update")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> updater.finished(false, "This copy of Shoegaze came from somewhere else, so it can't be updated here")
            else -> updater.finished(false, null)
        }
    }
}
