@file:OptIn(ExperimentalMaterial3Api::class)

package com.servicetracker.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun PinField(label: String, v: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        v, { if (it.length <= 6 && it.all { ch -> ch.isDigit() }) onChange(it) }, label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    )
}

@Composable
fun ChangePinDialog(st: AppSettings, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var cur by remember { mutableStateOf("") }
    var n1 by remember { mutableStateOf("") }
    var n2 by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Change PIN") },
        text = {
            Column {
                PinField("Current PIN", cur) { cur = it }
                PinField("New PIN (4 to 6 digits)", n1) { n1 = it }
                PinField("Confirm new PIN", n2) { n2 = it }
                if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    !Crypto.verify(cur, st.pinHash) -> { err = "Current PIN is wrong" }
                    n1.length < 4 -> { err = "New PIN must be 4 to 6 digits" }
                    n1 != n2 -> { err = "New PINs do not match" }
                    else -> {
                        st.pinHash = Crypto.hash(n1)
                        Toast.makeText(ctx, "PIN changed", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun NewCodeDialog(st: AppSettings, onDismiss: () -> Unit) {
    var cur by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Recovery code") },
        text = {
            Column {
                if (code.isEmpty()) {
                    Text("Enter your PIN to create a new recovery code. The old code will stop working.")
                    PinField("Current PIN", cur) { cur = it }
                    if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
                } else {
                    Text("Write this code on paper and keep it safe:")
                    Text(code, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))
                }
            }
        },
        confirmButton = {
            if (code.isEmpty()) TextButton(onClick = {
                if (Crypto.verify(cur, st.pinHash)) {
                    code = Crypto.newCode(); st.recoveryHash = Crypto.hash(Crypto.normCode(code))
                } else { err = "PIN is wrong" }
            }) { Text("Create") } else TextButton(onClick = onDismiss) { Text("I have written it down") }
        },
        dismissButton = { if (code.isEmpty()) TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun PasswordDialog(title: String, text: String, confirm: Boolean, okLabel: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text)
                OutlinedTextField(p1, { p1 = it }, label = { Text("Password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                if (confirm) OutlinedTextField(p2, { p2 = it }, label = { Text("Repeat password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (p1.length < 6) { err = "Use at least 6 characters" }
                else if (confirm && p1 != p2) { err = "Passwords do not match" }
                else { onOk(p1) }
            }) { Text(okLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

