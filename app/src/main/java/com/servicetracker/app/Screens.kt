@file:OptIn(ExperimentalMaterial3Api::class)

package com.servicetracker.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

fun vStatus(v: Vehicle): Status = statusOf(v.nextDate, v.nextKm, v.odometer, today())

val urgency: Comparator<Vehicle> = compareBy<Vehicle>(
    { -vStatus(it).ordinal },
    { it.nextDate ?: Long.MAX_VALUE },
    { (it.nextKm ?: Int.MAX_VALUE) - it.odometer }
)

@Composable
fun MainScreen(repo: Repo, st: AppSettings, tab: Int, setTab: (Int) -> Unit, go: (Screen) -> Unit) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(listOf("Vehicles", "Reminders", "Settings")[tab]) }) },
        bottomBar = {
            NavigationBar {
                listOf(Icons.Default.Home to "Vehicles", Icons.Default.Notifications to "Reminders", Icons.Default.Settings to "Settings")
                    .forEachIndexed { i, (ic, label) ->
                        NavigationBarItem(selected = tab == i, onClick = { setTab(i) }, icon = { Icon(ic, label) }, label = { Text(label) })
                    }
            }
        },
        floatingActionButton = {
            if (tab == 0) FloatingActionButton(onClick = { go(Screen.Form(null)) }) { Icon(Icons.Default.Add, "Add vehicle") }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> VehiclesTab(repo, go)
                1 -> RemindersTab(repo, go)
                else -> SettingsTab(repo, st)
            }
        }
    }
}

@Composable
fun StatusChip(s: Status) {
    val color = when (s) {
        Status.NONE -> Color(0xFF757575)
        Status.UPCOMING -> Color(0xFF2E7D32)
        Status.DUE -> Color(0xFFEF6C00)
        Status.OVERDUE -> Color(0xFFC62828)
    }
    Text(
        statusLabel(s), color = Color.White, style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.background(color, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp)
    )
}

fun subtitle(v: Vehicle): String = if (v.fuel.isBlank()) v.name else "${v.name} – ${v.fuel}"

@Composable
fun VehicleCard(v: Vehicle, onClick: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable { onClick() }) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(v.regNo, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(subtitle(v), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusChip(vStatus(v))
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Menu") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; onEdit() })
                        DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() })
                    }
                }
            }
            if (v.category.isNotBlank()) Text(v.category, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Next Service: ${scheduleText(v.nextDate, v.nextKm)}", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun VehiclesTab(repo: Repo, go: (Screen) -> Unit) {
    val all by remember { repo.dao.vehicles() }.collectAsState(emptyList())
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var sort by remember { mutableIntStateOf(0) }
    var del by remember { mutableStateOf<Vehicle?>(null) }
    val nq = normReg(q)
    val filtered = all.filter { q.isBlank() || (nq.isNotEmpty() && normReg(it.regNo).contains(nq)) || it.name.contains(q.trim(), true) }
    val list = when (sort) {
        0 -> filtered.sortedBy { normReg(it.regNo) }
        1 -> filtered.sortedBy { it.name.lowercase() }
        else -> filtered.sortedWith(urgency)
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            q, { q = it }, singleLine = true, label = { Text("Search by registration number or name") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Default.Close, "Clear") } },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
        )
        Row(Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Sort:")
            FilterChip(selected = sort == 0, onClick = { sort = 0 }, label = { Text("Reg. number") })
            FilterChip(selected = sort == 1, onClick = { sort = 1 }, label = { Text("Name") })
            FilterChip(selected = sort == 2, onClick = { sort = 2 }, label = { Text("Next service") })
        }
        if (list.isEmpty()) Text(
            if (all.isEmpty()) "No vehicles yet. Tap the + button to add your first vehicle." else "No vehicles match your search.",
            modifier = Modifier.padding(24.dp)
        )
        LazyColumn(contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.uid }) { v ->
                VehicleCard(v, { go(Screen.Detail(v.uid)) }, { go(Screen.Form(v.uid)) }, { del = v })
            }
        }
    }
    del?.let { v ->
        AlertDialog(
            onDismissRequest = { del = null },
            title = { Text("Delete ${v.regNo}?") },
            text = { Text("This deletes the vehicle and its entire service history. It cannot be undone.") },
            confirmButton = { TextButton(onClick = { scope.launch { repo.deleteVehicle(v) }; del = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { del = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun RemindersTab(repo: Repo, go: (Screen) -> Unit) {
    val all by remember { repo.dao.vehicles() }.collectAsState(emptyList())
    val services by remember { repo.dao.allServices() }.collectAsState(emptyList())
    var filter by remember { mutableIntStateOf(0) }
    var doneFor by remember { mutableStateOf<Vehicle?>(null) }
    val pending = all.filter { vStatus(it) != Status.NONE }.sortedWith(urgency)
    val byId = all.associateBy { it.uid }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = filter == 0, onClick = { filter = 0 }, label = { Text("Pending (${pending.size})") })
            FilterChip(selected = filter == 1, onClick = { filter = 1 }, label = { Text("Completed") })
        }
        if (filter == 0) {
            if (pending.isEmpty()) Text("No pending reminders. Set a next service date or kilometre for a vehicle and it appears here.", modifier = Modifier.padding(24.dp))
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(pending, key = { it.uid }) { v ->
                    Card(Modifier.fillMaxWidth().clickable { go(Screen.Detail(v.uid)) }) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(v.regNo, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                    Text(subtitle(v), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                StatusChip(vStatus(v))
                            }
                            Text("Due: ${scheduleText(v.nextDate, v.nextKm)}")
                            Text("Current odometer: ${kmFmt(v.odometer)}")
                            Text(reasonText(v.nextDate, v.nextKm, v.odometer, today()), style = MaterialTheme.typography.bodySmall)
                            if (v.nextRemarks.isNotBlank()) Text("Notes: ${v.nextRemarks}", style = MaterialTheme.typography.bodySmall)
                            Button(onClick = { doneFor = v }, modifier = Modifier.padding(top = 6.dp)) {
                                Icon(Icons.Default.Check, null); Spacer(Modifier.width(6.dp)); Text("Mark as Done")
                            }
                        }
                    }
                }
            }
        } else {
            if (services.isEmpty()) Text("No completed services yet.", modifier = Modifier.padding(24.dp))
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(services, key = { it.uid }) { s ->
                    val v = byId[s.vehicleUid]
                    Card(Modifier.fillMaxWidth().clickable { if (v != null) go(Screen.Detail(v.uid)) }) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(v?.regNo ?: "Deleted vehicle", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            if (v != null) Text(subtitle(v), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Completed on ${fmt(s.date)} at ${kmFmt(s.odometer)}")
                            if (s.description.isNotBlank()) Text(s.description, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
    doneFor?.let { v -> CompleteDialog(v, repo) { doneFor = null } }
}

@Composable
fun DateField(label: String, value: Long?, onChange: (Long?) -> Unit, clearable: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.weight(1f)) { Text("$label: ${fmt(value)}") }
        if (clearable && value != null) TextButton(onClick = { onChange(null) }) { Text("Clear") }
    }
    if (open) {
        val ps = rememberDatePickerState(initialSelectedDateMillis = (value ?: today()) * 86_400_000L)
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = { ps.selectedDateMillis?.let { onChange(Math.floorDiv(it, 86_400_000L)) }; open = false }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } }
        ) { DatePicker(state = ps) }
    }
}

@Composable
fun FieldEditor(label: String, shown: String, initial: String, numeric: Boolean, onSave: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("$label: $shown") }
    if (open) {
        var v by remember { mutableStateOf(initial) }
        AlertDialog(
            onDismissRequest = { open = false }, title = { Text(label) },
            text = {
                OutlinedTextField(
                    v, { v = if (numeric) it.filter { c -> c.isDigit() }.take(7) else it },
                    keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
                    supportingText = { Text("Leave empty and tap Save to clear") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = { TextButton(onClick = { onSave(v.trim().ifEmpty { null }); open = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun CompleteDialog(v: Vehicle, repo: Repo, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var date by remember { mutableStateOf(today()) }
    var odo by remember { mutableStateOf(v.odometer.toString()) }
    var desc by remember { mutableStateOf(v.nextRemarks) }
    var remarks by remember { mutableStateOf("") }
    var nDate by remember { mutableStateOf<Long?>(null) }
    var nKm by remember { mutableStateOf("") }
    var nNotes by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Service: ${v.regNo}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("Service date", date, { d -> if (d != null) date = d })
                OutlinedTextField(odo, { odo = it.filter { c -> c.isDigit() }.take(7) }, label = { Text("Odometer now (km)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(desc, { desc = it }, label = { Text("What was serviced") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(remarks, { remarks = it }, label = { Text("Remarks (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Text("Next service (optional)", style = MaterialTheme.typography.titleSmall)
                DateField("Next date", nDate, { nDate = it }, clearable = true)
                OutlinedTextField(nKm, { nKm = it.filter { c -> c.isDigit() }.take(7) }, label = { Text("Next service at (km)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(nNotes, { nNotes = it }, label = { Text("Notes for next service") }, modifier = Modifier.fillMaxWidth())
                if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val o = odo.toIntOrNull()
                val k = nKm.toIntOrNull()
                val nd = nDate
                when {
                    o == null -> { err = "Enter the odometer reading (numbers only)" }
                    nKm.isNotBlank() && k == null -> { err = "Next service km must be a number" }
                    k != null && k <= o -> { err = "Next service km must be higher than the odometer ($o km)" }
                    nd != null && nd <= date -> { err = "Next service date must be after the service date" }
                    else -> {
                        scope.launch {
                            repo.complete(
                                v,
                                ServiceRecord(vehicleUid = v.uid, date = date, odometer = o, description = desc.trim().ifEmpty { "Service" },
                                    remarks = remarks.trim(), prevNextDate = v.nextDate, prevNextKm = v.nextKm, newNextDate = nd, newNextKm = k),
                                nd, k, nNotes.trim()
                            )
                            onDismiss()
                        }
                    }
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun HistoryEditDialog(r: ServiceRecord, repo: Repo, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var date by remember { mutableStateOf(r.date) }
    var odo by remember { mutableStateOf(r.odometer.toString()) }
    var desc by remember { mutableStateOf(r.description) }
    var remarks by remember { mutableStateOf(r.remarks) }
    var err by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Edit service record") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("Service date", date, { d -> if (d != null) date = d })
                OutlinedTextField(odo, { odo = it.filter { c -> c.isDigit() }.take(7) }, label = { Text("Odometer (km)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(desc, { desc = it }, label = { Text("What was serviced") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(remarks, { remarks = it }, label = { Text("Remarks") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val o = odo.toIntOrNull()
                if (o == null) { err = "Enter the odometer reading (numbers only)" }
                else { scope.launch { repo.saveService(r.copy(date = date, odometer = o, description = desc.trim(), remarks = remarks.trim())); onDismiss() } }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun DetailScreen(repo: Repo, uid: String, autoDone: Boolean, onBack: () -> Unit, onEdit: () -> Unit) {
    val scope = rememberCoroutineScope()
    val vOpt by remember(uid) { repo.dao.vehicle(uid) }.collectAsState(null)
    val history by remember(uid) { repo.dao.services(uid) }.collectAsState(emptyList())
    var showDone by remember { mutableStateOf(autoDone) }
    var showOdo by remember { mutableStateOf(false) }
    var confirmDel by remember { mutableStateOf(false) }
    var delRec by remember { mutableStateOf<ServiceRecord?>(null) }
    var editRec by remember { mutableStateOf<ServiceRecord?>(null) }
    val v = vOpt
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(v?.regNo ?: "") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") } },
            actions = {
                IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Edit") }
                IconButton(onClick = { confirmDel = true }) { Icon(Icons.Default.Delete, "Delete") }
            }
        )
    }) { pad ->
        if (v != null) LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(v.regNo, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                                Text(subtitle(v), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            StatusChip(vStatus(v))
                        }
                        Text("Category: ${v.category.ifBlank { "-" }}")
                        Text("Current odometer: ${kmFmt(v.odometer)}", fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = { showOdo = true }) { Text("Update odometer") }
                        if (v.remarks.isNotBlank()) Text("Remarks: ${v.remarks}")
                        if (vStatus(v) != Status.NONE) Text(reasonText(v.nextDate, v.nextKm, v.odometer, today()), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Last service", style = MaterialTheme.typography.titleMedium)
                        DateField("Date", v.lastDate, { d -> scope.launch { repo.saveVehicle(v.copy(lastDate = d), v) } }, clearable = true)
                        FieldEditor("Kilometres", v.lastKm?.let { kmFmt(it) } ?: "Not set", v.lastKm?.toString() ?: "", true) { s ->
                            scope.launch { repo.saveVehicle(v.copy(lastKm = s?.toIntOrNull()), v) }
                        }
                        FieldEditor("Remarks", v.lastRemarks.ifBlank { "None" }, v.lastRemarks, false) { s ->
                            scope.launch { repo.saveVehicle(v.copy(lastRemarks = s ?: ""), v) }
                        }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Next service", style = MaterialTheme.typography.titleMedium)
                        DateField("Date", v.nextDate, { d -> scope.launch { repo.saveVehicle(v.copy(nextDate = d), v) } }, clearable = true)
                        FieldEditor("Kilometres", v.nextKm?.let { kmFmt(it) } ?: "Not set", v.nextKm?.toString() ?: "", true) { s ->
                            scope.launch { repo.saveVehicle(v.copy(nextKm = s?.toIntOrNull()), v) }
                        }
                        FieldEditor("Remarks", v.nextRemarks.ifBlank { "None" }, v.nextRemarks, false) { s ->
                            scope.launch { repo.saveVehicle(v.copy(nextRemarks = s ?: ""), v) }
                        }
                        Text("A reminder is raised when the date OR the kilometre is reached, whichever comes first.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Button(onClick = { showDone = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Check, null); Spacer(Modifier.width(6.dp)); Text("Mark as Done / Record service")
                }
            }
            item { Text("Service history", style = MaterialTheme.typography.titleMedium) }
            if (history.isEmpty()) item { Text("No services recorded yet.") }
            items(history, key = { it.uid }) { r ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${fmt(r.date)}  ·  ${kmFmt(r.odometer)}", fontWeight = FontWeight.Bold)
                            if (r.description.isNotBlank()) Text(r.description)
                            if (r.remarks.isNotBlank()) Text("Remarks: ${r.remarks}", style = MaterialTheme.typography.bodySmall)
                            if (r.prevNextDate != null || r.prevNextKm != null)
                                Text("Was scheduled for: ${scheduleText(r.prevNextDate, r.prevNextKm)}", style = MaterialTheme.typography.bodySmall)
                            if (r.newNextDate != null || r.newNextKm != null)
                                Text("Next scheduled: ${scheduleText(r.newNextDate, r.newNextKm)}", style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { editRec = r }) { Icon(Icons.Default.Edit, "Edit entry") }
                        IconButton(onClick = { delRec = r }) { Icon(Icons.Default.Delete, "Delete entry") }
                    }
                }
            }
        }
    }
    if (v != null && showDone) CompleteDialog(v, repo) { showDone = false }
    if (v != null && showOdo) {
        var t by remember { mutableStateOf(v.odometer.toString()) }
        var err by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showOdo = false }, title = { Text("Update odometer") },
            text = {
                Column {
                    OutlinedTextField(t, { t = it.filter { c -> c.isDigit() }.take(7) }, label = { Text("Odometer (km)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                    if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val n = t.toIntOrNull()
                    if (n == null) { err = "Enter a number" }
                    else if (n < v.odometer) { err = "Cannot be lower than the current ${kmFmt(v.odometer)}. To correct a mistake, use Edit (pencil)." }
                    else { scope.launch { repo.saveVehicle(v.copy(odometer = n), v) }; showOdo = false }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showOdo = false }) { Text("Cancel") } }
        )
    }
    if (confirmDel && v != null) AlertDialog(
        onDismissRequest = { confirmDel = false },
        title = { Text("Delete ${v.regNo}?") },
        text = { Text("This deletes the vehicle and its entire service history. It cannot be undone.") },
        confirmButton = { TextButton(onClick = { confirmDel = false; scope.launch { repo.deleteVehicle(v) }; onBack() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDel = false }) { Text("Cancel") } }
    )
    delRec?.let { r ->
        AlertDialog(
            onDismissRequest = { delRec = null }, title = { Text("Delete this service record?") },
            text = { Text("The record from ${fmt(r.date)} will be removed.") },
            confirmButton = { TextButton(onClick = { scope.launch { repo.deleteService(r) }; delRec = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { delRec = null }) { Text("Cancel") } }
        )
    }
    editRec?.let { r -> HistoryEditDialog(r, repo) { editRec = null } }
}

@Composable
fun FormScreen(repo: Repo, uid: String?, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var base by remember { mutableStateOf<Vehicle?>(null) }
    var reg by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf("Car") }
    var fuel by remember { mutableStateOf("") }
    var odo by remember { mutableStateOf("") }
    var remarks by remember { mutableStateOf("") }
    var lastDate by remember { mutableStateOf<Long?>(null) }
    var lastKm by remember { mutableStateOf("") }
    var nextDate by remember { mutableStateOf<Long?>(null) }
    var nextKm by remember { mutableStateOf("") }
    var nextNotes by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(uid == null) }

    LaunchedEffect(uid) {
        if (uid != null) {
            repo.dao.vehicle(uid).first()?.let { v ->
                base = v; reg = v.regNo; name = v.name; cat = v.category; fuel = v.fuel; odo = v.odometer.toString()
                remarks = v.remarks; lastDate = v.lastDate; lastKm = v.lastKm?.toString() ?: ""
                nextDate = v.nextDate; nextKm = v.nextKm?.toString() ?: ""; nextNotes = v.nextRemarks
            }
            loaded = true
        }
    }

    fun save() {
        val r = reg.trim().uppercase()
        val n = name.trim()
        if (r.isEmpty()) { err = "Registration number is required"; return }
        if (n.isEmpty()) { err = "Vehicle name / model is required"; return }
        val o = if (odo.isBlank()) 0 else odo.toIntOrNull()
        if (o == null) { err = "Odometer must be a number"; return }
        val lk = lastKm.toIntOrNull()
        val nk = nextKm.toIntOrNull()
        if (lastKm.isNotBlank() && lk == null) { err = "Last service km must be a number"; return }
        if (nextKm.isNotBlank() && nk == null) { err = "Next service km must be a number"; return }
        scope.launch {
            val dup = repo.dao.activeVehicles().any { it.uid != (uid ?: "") && normReg(it.regNo) == normReg(r) }
            if (dup) { err = "A vehicle with this registration number already exists"; return@launch }
            val old = base
            val nv = (old ?: Vehicle(regNo = r, name = n)).copy(
                regNo = r, name = n, category = cat, fuel = fuel, odometer = o, remarks = remarks.trim(),
                lastDate = lastDate, lastKm = lk, nextDate = nextDate, nextKm = nk, nextRemarks = nextNotes.trim()
            )
            repo.saveVehicle(nv, old)
            onClose()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (uid == null) "Add vehicle" else "Edit vehicle") },
            navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Cancel") } }
        )
    }) { pad ->
        if (loaded) Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(reg, { reg = it }, label = { Text("Registration number *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(name, { name = it }, label = { Text("Vehicle name / model *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Category", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Car", "Bike", "Scooter", "Truck", "Other").forEach { c -> FilterChip(selected = cat == c, onClick = { cat = c }, label = { Text(c) }) }
            }
            Text("Fuel type (optional)", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Petrol", "Diesel", "CNG", "Electric", "Hybrid").forEach { f ->
                    FilterChip(selected = fuel == f, onClick = { fuel = if (fuel == f) "" else f }, label = { Text(f) })
                }
            }
            OutlinedTextField(odo, { odo = it.filter { c -> c.isDigit() }.take(7) }, label = { Text("Current odometer (km)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(remarks, { remarks = it }, label = { Text("Additional remarks") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            Text("Service schedule (optional)", style = MaterialTheme.typography.titleSmall)
            DateField("Last service date", lastDate, { lastDate = it }, clearable = true)
            OutlinedTextField(lastKm, { lastKm = it.filter { c -> c.isDigit() }.take(7) }, label = { Text("Last service at (km)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            DateField("Next service date", nextDate, { nextDate = it }, clearable = true)
            OutlinedTextField(nextKm, { nextKm = it.filter { c -> c.isDigit() }.take(7) }, label = { Text("Next service at (km)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(nextNotes, { nextNotes = it }, label = { Text("Notes for next service") }, modifier = Modifier.fillMaxWidth())
            if (err.isNotEmpty()) Text(err, color = MaterialTheme.colorScheme.error)
            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
    }
}
