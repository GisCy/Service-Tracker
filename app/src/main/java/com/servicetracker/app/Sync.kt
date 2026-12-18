package com.servicetracker.app

import android.content.Context
import androidx.work.*
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.TimeUnit

object Sync {
    private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Called after every data change: uploads shortly after, as soon as internet is available. */
    fun request(c: Context) {
        val s = AppSettings(c)
        if (!s.driveConnected || !s.autoSync) return
        val req = OneTimeWorkRequestBuilder<SyncWorker>().setInitialDelay(20, TimeUnit.SECONDS).setConstraints(net).build()
        WorkManager.getInstance(c).enqueueUniqueWork("sync-now", ExistingWorkPolicy.REPLACE, req)
    }

    fun ensurePeriodic(c: Context) {
        val s = AppSettings(c)
        val wm = WorkManager.getInstance(c)
        if (!s.driveConnected || !s.autoSync) { wm.cancelUniqueWork("sync-periodic"); return }
        val req = PeriodicWorkRequestBuilder<SyncWorker>(12, TimeUnit.HOURS).setConstraints(net).build()
        wm.enqueueUniquePeriodicWork("sync-periodic", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class SyncWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val r = DriveSync.runSync(applicationContext)
        return if (r.retry) Result.retry() else Result.success()
    }
}

class NeedsConsent : Exception("Google sign-in needed. Open Settings and tap Connect Google Drive.")
class DriveError(msg: String) : Exception(msg)
class SyncResult(val ok: Boolean, val needsConsent: Boolean, val retry: Boolean, val msg: String)

object DriveAuth {
    fun request(): AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.file"))).build()
}

object DriveSync {
    private val mutex = Mutex()
    private const val FOLDER = "Service Tracker Backup"
    private const val MAIN = "servicetracker-data.json"
    private const val API = "https://www.googleapis.com/drive/v3/files"
    private const val UP = "https://www.googleapis.com/upload/drive/v3/files"

    suspend fun token(c: Context): String {
        val r = Identity.getAuthorizationClient(c).authorize(DriveAuth.request()).await()
        if (r.hasResolution()) throw NeedsConsent()
        return r.accessToken ?: throw NeedsConsent()
    }

    private fun call(method: String, url: String, token: String, body: ByteArray? = null, ctype: String? = null, override: String? = null): String {
        val con = URL(url).openConnection() as HttpURLConnection
        try {
            con.requestMethod = method
            con.connectTimeout = 20000; con.readTimeout = 60000
            con.setRequestProperty("Authorization", "Bearer $token")
            if (override != null) con.setRequestProperty("X-HTTP-Method-Override", override)
            if (body != null) {
                con.doOutput = true
                con.setRequestProperty("Content-Type", ctype ?: "application/json")
                con.outputStream.use { it.write(body) }
            }
            val code = con.responseCode
            val stream = if (code in 200..299) con.inputStream else con.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw DriveError("Google Drive error $code: ${text.take(160)}")
            return text
        } finally { con.disconnect() }
    }

    private fun q(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun folderId(t: String): String {
        val r = JSONObject(call("GET", "$API?q=${q("name='$FOLDER' and mimeType='application/vnd.google-apps.folder' and trashed=false")}&fields=files(id)&pageSize=5", t))
        val a = r.getJSONArray("files")
        if (a.length() > 0) return a.getJSONObject(0).getString("id")
        val meta = JSONObject().put("name", FOLDER).put("mimeType", "application/vnd.google-apps.folder").toString()
        return JSONObject(call("POST", "$API?fields=id", t, meta.toByteArray(Charsets.UTF_8), "application/json")).getString("id")
    }

    private fun listFolder(t: String, folder: String): Map<String, String> {
        val r = JSONObject(call("GET", "$API?q=${q("'$folder' in parents and trashed=false")}&fields=files(id,name)&pageSize=200", t))
        val a = r.getJSONArray("files")
        val m = HashMap<String, String>()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); m[o.getString("name")] = o.getString("id") }
        return m
    }

    private fun upload(t: String, folder: String, fileId: String?, name: String, json: String): String {
        val meta = JSONObject().put("name", name)
        if (fileId == null) meta.put("parents", JSONArray().put(folder))
        val b = "stbound" + System.currentTimeMillis()
        val body = ("--$b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n" +
            "--$b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$json\r\n--$b--").toByteArray(Charsets.UTF_8)
        val ct = "multipart/related; boundary=$b"
        val r = if (fileId == null) call("POST", "$UP?uploadType=multipart&fields=id", t, body, ct)
        else call("POST", "$UP/$fileId?uploadType=multipart&fields=id", t, body, ct, "PATCH")
        return JSONObject(r).getString("id")
    }

    private fun prune(t: String, files: Map<String, String>) {
        val re = Regex("servicetracker-\\d{4}-\\d{2}-\\d{2}\\.json")
        val dated = files.keys.filter { re.matches(it) }.sortedDescending()
        for (n in dated.drop(10)) { val id = files[n]; if (id != null) call("DELETE", "$API/$id", t) }
    }

    /** Two-way sync: merges Drive data into the phone, then uploads the merged result. */
    suspend fun sync(c: Context): String = withContext(Dispatchers.IO) {
        val s = AppSettings(c); val dao = AppDb.get(c).dao()
        val started = System.currentTimeMillis()
        val t = token(c)
        val folder = folderId(t)
        val files = listFolder(t, folder)
        var conflicts = 0
        val mainId = files[MAIN]
        if (mainId != null) {
            val remote = DataJson.parse(call("GET", "$API/$mainId?alt=media", t))
            conflicts = dao.mergeRemote(remote.vehicles, remote.services, s.lastSyncAt)
        }
        val vs = dao.allVehiclesRaw(); val ss = dao.allServicesRaw()
        val json = DataJson.build(vs, ss, s)
        upload(t, folder, mainId, MAIN, json)
        val dated = "servicetracker-${LocalDate.now()}.json"
        val datedId = files[dated]
        upload(t, folder, datedId, dated, json)
        prune(t, files + (dated to (datedId ?: "")))
        s.lastSyncAt = started
        var msg = "Synced ${vs.count { !it.deleted }} vehicle(s) and ${ss.count { !it.deleted }} service record(s)."
        if (conflicts > 0) msg += " $conflicts record(s) were changed on two devices; the newer change was kept (older copies stay in your Drive backups)."
        msg
    }

    /** Replaces everything on this phone with the latest Drive backup. */
    suspend fun restore(c: Context): String = withContext(Dispatchers.IO) {
        val s = AppSettings(c); val dao = AppDb.get(c).dao()
        val started = System.currentTimeMillis()
        val t = token(c)
        val folder = folderId(t)
        val id = listFolder(t, folder)[MAIN] ?: return@withContext "No backup was found in your Google Drive."
        val remote = DataJson.parse(call("GET", "$API/$id?alt=media", t))
        dao.replaceAll(remote.vehicles, remote.services)
        DataJson.applySettings(s, remote.settings)
        s.lastSyncAt = started
        Reminders.schedule(c)
        "Restored ${remote.vehicles.count { !it.deleted }} vehicle(s) and ${remote.services.count { !it.deleted }} service record(s)."
    }

    suspend fun runSync(c: Context): SyncResult = mutex.withLock {
        val s = AppSettings(c)
        try {
            val m = sync(c)
            s.lastSyncMsg = "Success: $m"
            SyncResult(true, false, false, m)
        } catch (e: NeedsConsent) {
            s.lastSyncMsg = "Failed: ${e.message}"
            SyncResult(false, true, false, e.message ?: "")
        } catch (e: IOException) {
            s.lastSyncMsg = "Waiting for internet: ${e.message}"
            SyncResult(false, false, true, "No internet connection. Will retry automatically.")
        } catch (e: Exception) {
            s.lastSyncMsg = "Failed: ${e.message}"
            SyncResult(false, false, false, e.message ?: "Sync failed")
        }
    }

    suspend fun runRestore(c: Context): SyncResult = mutex.withLock {
        try { SyncResult(true, false, false, restore(c)) }
        catch (e: NeedsConsent) { SyncResult(false, true, false, e.message ?: "") }
        catch (e: Exception) { SyncResult(false, false, false, e.message ?: "Restore failed") }
    }
}
