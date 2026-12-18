package com.servicetracker.app

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PinPad(
    title: String, subtitle: String = "", error: String = "",
    footer: @Composable () -> Unit = {}, onSubmit: (String) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        if (subtitle.isNotEmpty()) Text(subtitle, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        Text(pin.map { "●" }.joinToString(" "), fontSize = 28.sp, modifier = Modifier.padding(top = 16.dp).height(44.dp))
        Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.height(24.dp))
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "OK")).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                row.forEach { k ->
                    FilledTonalButton(
                        onClick = {
                            when (k) {
                                "⌫" -> { pin = pin.dropLast(1) }
                                "OK" -> { if (pin.length >= 4) { val p = pin; pin = ""; onSubmit(p) } }
                                else -> { if (pin.length < 6) pin += k }
                            }
                        },
                        modifier = Modifier.size(width = 80.dp, height = 56.dp)
                    ) { Text(k, fontSize = 20.sp) }
                }
            }
        }
        footer()
    }
}

@Composable
fun LockScreen(st: AppSettings) {
    val ctx = LocalContext.current
    BackHandler { (ctx as? Activity)?.moveTaskToBack(true) }
    var mode by remember { mutableStateOf(if (st.hasPin) "unlock" else "setup1") }
    var first by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var reset by remember { mutableStateOf(false) }
    var entered by remember { mutableStateOf("") }
    Surface(Modifier.fillMaxSize()) {
        when (mode) {
            "unlock" -> PinPad("Service Tracker", "Enter your PIN", err,
                footer = { TextButton(onClick = { err = ""; mode = "forgot" }) { Text("Forgot PIN?") } }
            ) { p ->
                if (Crypto.verify(p, st.pinHash)) { err = ""; AppState.locked = false } else { err = "Wrong PIN" }
            }
            "setup1" -> PinPad(if (reset) "Choose a new PIN" else "Create a PIN", "Choose 4 to 6 digits", err) { p ->
                first = p; err = ""; mode = "setup2"
            }
            "setup2" -> PinPad("Confirm your PIN", "Enter the same PIN again", err) { p ->
                if (p == first) {
                    st.pinHash = Crypto.hash(p); err = ""
                    if (reset) { AppState.locked = false } else {
                        code = Crypto.newCode(); st.recoveryHash = Crypto.hash(Crypto.normCode(code)); mode = "code"
                    }
                } else { err = "PINs did not match. Try again."; mode = "setup1" }
            }
            "code" -> Column(
                Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
            ) {
                Text("Your recovery code", style = MaterialTheme.typography.headlineSmall)
                Text(code, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 20.dp))
                Text(
                    "Write this code on paper and keep it safe. If you ever forget your PIN, this code lets you set a new one " +
                        "without losing any customer data. It will NOT be shown again.",
                    textAlign = TextAlign.Center
                )
                Button(onClick = { AppState.locked = false }, modifier = Modifier.padding(top = 24.dp)) { Text("I have written it down") }
            }
            else -> Column(
                Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center
            ) {
                Text("Reset PIN", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Enter the recovery code you wrote down when you created your PIN. Your customer data is not affected.",
                    modifier = Modifier.padding(vertical = 12.dp)
                )
                OutlinedTextField(entered, { entered = it }, label = { Text("Recovery code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp))
                Button(onClick = {
                    if (Crypto.verify(Crypto.normCode(entered), st.recoveryHash)) { err = ""; reset = true; mode = "setup1" }
                    else { err = "Incorrect recovery code" }
                }, modifier = Modifier.fillMaxWidth()) { Text("Continue") }
                TextButton(onClick = { err = ""; mode = "unlock" }) { Text("Back") }
            }
        }
    }
}
