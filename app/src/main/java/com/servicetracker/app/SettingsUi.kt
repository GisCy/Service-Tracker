@file:OptIn(ExperimentalMaterial3Api::class)

package com.servicetracker.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun SettingsTab(repo: Repo, st: AppSettings) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = repo.dao
    var dialog by remember { mutableStateOf("") }
    var lockMin by remember { mutableIntStateOf(st.lockMinutes) }
    var notify by remember { mutableStateOf(st.notifyEnabled) }
    var week by remember { mutableStateOf(st.notifyWeek) }
    var d3 by remember { mutableStateOf(st.notify3) }
    var d1 by remember { mutableStateOf(st.notify1) }
    var onDue by remember { mutableStateOf(st.notifyOnDue) }
    var hour by remember { mutableIntStateOf(st.notifyHour) }
    var minute by remember { mutableIntStateOf(st.notifyMinute) }
    var connected by remember { mutableStateOf(st.driveConnected) }
    var email by remember { mutableStateOf(st.driveEmail) }
    var autoSync by remember { mutableStateOf(st.autoSync) }
    var lastAt by remember { mutableLongStateOf(st.lastSyncAt) }
    var lastMsg by remember { mutableStateOf(st.lastSyncMsg) }
    var busy by remember { mutableStateOf(false) }
    var pwd by remember { mutableStateOf("") }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }

    fun toast(m: String) = Toast.makeText(ctx, m, Toast.LENGTH_LONG).show()
    fun refresh() { lastAt = st.lastSyncAt; lastMsg = st.lastSyncMsg }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askPermission() { if (Build.VERSION.SDK_INT >= 33) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }

    fun onConnected(r: AuthorizationResult) {
        st.driveConnected = true
        st.driveEmail = r.toGoogleSignInAccount()?.email ?: st.driveEmail.ifBlank { "Google account" }
        connected = true; email = st.driveEmail
        Sync.ensurePeriodic(ctx)
        toast("Google Drive connected")
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        try {
            val r = Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(res.data)
            onConnected(r)
        } catch (e: Exception) { toast("Google sign-in was not completed: ${e.message}") }
    }

    fun connect() {
        scope.launch {
            try {
                val r = Identity.getAuthorizationClient(ctx).authorize(DriveAuth.request()).await()
                val pi = r.pendingIntent
                if (r.hasResolution() && pi != null) consent.launch(IntentSenderRequest.Builder(pi).build()) else onConnected(r)
            } catch (e: Exception) { toast("Could not start Google sign-in: ${e.message}") }
        }
    }

    fun backupNow() {
        scope.launch {
            busy = true
            val r = DriveSync.runSync(ctx)
            busy = false; refresh()
            if (r.needsConsent) connect() else toast(if (r.ok) "Backup complete. ${r.msg}" else r.msg)
        }
    }

    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            val msg = try {
                val json = DataJson.build(dao.allVehiclesRaw(), dao.allServicesRaw(), st)
                val bytes = withContext(Dispatchers.IO) { Crypto.encrypt(json.toByteArray(Charsets.UTF_8), pwd) }
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) } }
                "Backup file saved. Keep the file and your password safe."
            } catch (e: Exception) { "Backup failed: ${e.message}" }
            pwd = ""; toast(msg)
        }
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { restoreUri = uri; dialog = "restoreFile" }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        Text("Security", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { dialog = "pin" }, modifier = Modifier.fillMaxWidth()) { Text("Change PIN") }
        OutlinedButton(onClick = { dialog = "code" }, modifier = Modifier.fillMaxWidth()) { Text("Create new recovery code") }
        OutlinedButton(onClick = { dialog = "lock" }, modifier = Modifier.fillMaxWidth()) {
            Text("App lock: " + if (lockMin == 0) "immediately when app is left" else "after $lockMin minute(s)")
        }

        Text("Notifications", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
        SwitchRow("Service reminders", notify) { notify = it; st.notifyEnabled = it; Reminders.schedule(ctx); if (it) askPermission() }
        Text("Remind me before the service date:", style = MaterialTheme.typography.bodySmall)
        SwitchRow("1 week before", week) { week = it; st.notifyWeek = it }
        SwitchRow("3 days before", d3) { d3 = it; st.notify3 = it }
        SwitchRow("1 day before", d1) { d1 = it; st.notify1 = it }
        SwitchRow("On the due date, then daily until done", onDue) { onDue = it; st.notifyOnDue = it }
        OutlinedButton(onClick = { dialog = "time" }, modifier = Modifier.fillMaxWidth()) { Text("Reminder time: %02d:%02d".format(hour, minute)) }
        Text("Kilometre reminders are sent as soon as you update the odometer and it reaches or passes the service kilometre.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = {
            askPermission()
            if (!androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()) {
                toast("Notifications are turned off for this app. Turn them on in phone settings.")
            } else {
                Reminders.notifyVehicle(ctx, Vehicle(regNo = "TEST 0000", name = "Test vehicle"), "Test notification", "Notifications are working.")
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Send a test notification") }
        Text(
            "Tip: some phones (Xiaomi, Oppo, Vivo, Realme, Samsung) stop apps from running in the background. " +
                "Set this app's battery usage to \"Unrestricted\" / \"No restrictions\" and turn on \"Autostart\" if your phone has it.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedButton(onClick = {
            try { ctx.startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            catch (e: Exception) { toast("Open your phone Settings > Apps > Service Tracker > Battery") }
        }, modifier = Modifier.fillMaxWidth()) { Text("Open battery settings") }

        Text("Google Drive backup and sync", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
        Text(if (connected) "Connected: ${email.ifBlank { "Google account" }}" else "Not connected")
        if (!connected) Button(onClick = { connect() }, modifier = Modifier.fillMaxWidth()) { Text("Connect Google Drive") }
        else {
            SwitchRow("Automatic sync when internet is available", autoSync) { autoSync = it; st.autoSync = it; Sync.ensurePeriodic(ctx) }
            Button(onClick = { backupNow() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Backup Now") }
            OutlinedButton(onClick = { dialog = "restoreDrive" }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Restore Backup from Drive") }
            OutlinedButton(onClick = {
                st.driveConnected = false; connected = false; Sync.ensurePeriodic(ctx); toast("Disconnected from Google Drive")
            }, modifier = Modifier.fillMaxWidth()) { Text("Disconnect Google Drive") }
        }
        Text("Last successful backup: " + if (lastAt > 0) fmtDateTime(lastAt) else "never")
        if (lastMsg.isNotBlank()) Text("Status: $lastMsg", style = MaterialTheme.typography.bodySmall)
        Text("Your data is saved in the folder \"Service Tracker Backup\" in your Google Drive. The PIN is never uploaded.", style = MaterialTheme.typography.bodySmall)

        Text("Backup file (extra safety)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
        Text("A password-protected file you can keep anywhere, for example in WhatsApp or on a computer.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { dialog = "backupFile" }, modifier = Modifier.fillMaxWidth()) { Text("Create backup file") }
        OutlinedButton(onClick = { openLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Restore from backup file") }

        Text("About", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
        Text("Service Tracker, version 1.0\nYour data is stored on this phone first and works without internet.", style = MaterialTheme.typography.bodyMedium)
    }

    when (dialog) {
        "pin" -> ChangePinDialog(st) { dialog = "" }
        "code" -> NewCodeDialog(st) { dialog = "" }
        "lock" -> AlertDialog(
            onDismissRequest = { dialog = "" }, title = { Text("App lock") },
            text = {
                Column {
                    listOf(0 to "Immediately", 1 to "After 1 minute", 5 to "After 5 minutes", 15 to "After 15 minutes").forEach { (m, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = lockMin == m, onClick = { lockMin = m; st.lockMinutes = m; dialog = "" })
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = "" }) { Text("Close") } }
        )
        "time" -> {
            val ts = rememberTimePickerState(hour, minute, true)
            AlertDialog(
                onDismissRequest = { dialog = "" },
                confirmButton = {
                    TextButton(onClick = {
                        hour = ts.hour; minute = ts.minute; st.notifyHour = hour; st.notifyMinute = minute
                        Reminders.schedule(ctx); dialog = ""
                    }) { Text("OK") }
                },
                dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } },
                text = { TimePicker(state = ts) }
            )
        }
        "backupFile" -> PasswordDialog(
            "Create backup file", "Choose a backup password. You need it to restore. If you forget it, the file cannot be opened.",
            true, "Continue", { dialog = "" }
        ) { p ->
            pwd = p; dialog = ""
            createLauncher.launch("ServiceTracker-backup-${LocalDate.now()}.stbackup")
        }
        "restoreFile" -> PasswordDialog(
            "Restore from file", "Enter the backup password. WARNING: this replaces ALL vehicles and history currently in the app.",
            false, "Restore", { dialog = ""; restoreUri = null }
        ) { p ->
            val uri = restoreUri
            dialog = ""
            if (uri != null) scope.launch {
                val msg = try {
                    val data = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
                    val plain = withContext(Dispatchers.IO) { Crypto.decrypt(data, p) }
                    if (plain == null) "Wrong password, or this is not a valid backup file."
                    else {
                        val parsed = DataJson.parse(String(plain, Charsets.UTF_8))
                        dao.replaceAll(parsed.vehicles, parsed.services)
                        DataJson.applySettings(st, parsed.settings)
                        Reminders.schedule(ctx)
                        "Restore complete"
                    }
                } catch (e: Exception) { "Restore failed: ${e.message}" }
                restoreUri = null; toast(msg)
            }
        }
        "restoreDrive" -> AlertDialog(
            onDismissRequest = { dialog = "" }, title = { Text("Restore from Google Drive?") },
            text = { Text("This replaces ALL vehicles and history on this phone with the latest backup in your Google Drive. Use it when setting up a new phone.") },
            confirmButton = {
                TextButton(onClick = {
                    dialog = ""
                    scope.launch {
                        busy = true
                        val r = DriveSync.runRestore(ctx)
                        busy = false; refresh()
                        if (r.needsConsent) connect() else toast(r.msg)
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } }
        )
    }
}
