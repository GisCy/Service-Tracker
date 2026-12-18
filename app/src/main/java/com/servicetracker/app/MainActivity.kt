package com.servicetracker.app

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

object AppState {
    var locked by mutableStateOf(true)
    var openVehicle by mutableStateOf<String?>(null)
    var openDone by mutableStateOf(false)
}

sealed class Screen {
    object Main : Screen()
    data class Detail(val uid: String, val done: Boolean = false) : Screen()
    data class Form(val uid: String?) : Screen()
}

class MainActivity : ComponentActivity() {
    private var stoppedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Hides vehicle data in the "recent apps" view and blocks screenshots.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        if (savedInstanceState == null) AppState.locked = true
        Reminders.createChannel(this)
        Reminders.schedule(this)
        Sync.ensurePeriodic(this)
        handleIntent(intent)
        val st = AppSettings(this)
        setContent { AppTheme { App(st) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        val uid = i?.getStringExtra("vehicle") ?: return
        AppState.openDone = i.getBooleanExtra("done", false)
        AppState.openVehicle = uid
    }

    override fun onStop() { super.onStop(); stoppedAt = SystemClock.elapsedRealtime() }

    override fun onStart() {
        super.onStart()
        if (stoppedAt != 0L && SystemClock.elapsedRealtime() - stoppedAt >= AppSettings(this).lockMinutes * 60_000L) {
            AppState.locked = true
        }
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFF90CAF9), onPrimary = Color.Black)
    else lightColorScheme(primary = Color(0xFF1565C0))
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun App(st: AppSettings) {
    val ctx = LocalContext.current
    val repo = remember { Repo(ctx) }
    var screen by remember { mutableStateOf<Screen>(Screen.Main) }
    var tab by remember { mutableIntStateOf(0) }

    // Opens a vehicle when a notification is tapped (after the PIN is entered).
    LaunchedEffect(AppState.openVehicle, AppState.locked) {
        val u = AppState.openVehicle
        if (u != null && !AppState.locked) {
            screen = Screen.Detail(u, AppState.openDone)
            AppState.openVehicle = null
            AppState.openDone = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        when (val s = screen) {
            is Screen.Main -> MainScreen(repo, st, tab, { tab = it }, { screen = it })
            is Screen.Detail -> {
                BackHandler { screen = Screen.Main }
                DetailScreen(repo, s.uid, s.done, { screen = Screen.Main }, { screen = Screen.Form(s.uid) })
            }
            is Screen.Form -> {
                BackHandler { screen = if (s.uid != null) Screen.Detail(s.uid) else Screen.Main }
                FormScreen(repo, s.uid) { screen = if (s.uid != null) Screen.Detail(s.uid) else Screen.Main }
            }
        }
        if (AppState.locked) LockScreen(st)
    }
}
