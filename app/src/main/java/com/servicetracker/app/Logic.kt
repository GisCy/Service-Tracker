package com.servicetracker.app

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Pure date / kilometre logic (no Android code), so it can be tested on its own.

enum class Status { NONE, UPCOMING, DUE, OVERDUE }

fun today(): Long = LocalDate.now().toEpochDay()

fun fmt(d: Long?): String =
    if (d == null) "Not set" else LocalDate.ofEpochDay(d).format(DateTimeFormatter.ofPattern("dd MMM yyyy"))

fun fmtDateTime(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm"))

fun kmFmt(n: Int?): String = if (n == null) "-" else String.format("%,d km", n)

fun dateStatus(nextDate: Long?, today: Long): Status = when {
    nextDate == null -> Status.NONE
    nextDate < today -> Status.OVERDUE
    nextDate == today -> Status.DUE
    else -> Status.UPCOMING
}

fun kmStatus(nextKm: Int?, odo: Int): Status = when {
    nextKm == null -> Status.NONE
    odo > nextKm -> Status.OVERDUE
    odo == nextKm -> Status.DUE
    else -> Status.UPCOMING
}

/** Combined rule: whichever condition (date or km) is worse/first wins. */
fun statusOf(nextDate: Long?, nextKm: Int?, odo: Int, today: Long): Status {
    val a = dateStatus(nextDate, today)
    val b = kmStatus(nextKm, odo)
    return if (a.ordinal >= b.ordinal) a else b
}

fun statusLabel(s: Status): String = when (s) {
    Status.NONE -> "No schedule"
    Status.UPCOMING -> "Upcoming"
    Status.DUE -> "Due"
    Status.OVERDUE -> "Overdue"
}

fun dueText(next: Long, today: Long): String {
    val d = next - today
    return when {
        d < 0 -> "${-d} day(s) overdue"
        d == 0L -> "due today"
        d == 1L -> "tomorrow"
        else -> "in $d days"
    }
}

fun kmLeftText(nextKm: Int, odo: Int): String {
    val d = nextKm - odo
    return when {
        d > 0 -> String.format("%,d km to go", d)
        d == 0 -> "reached"
        else -> String.format("%,d km over", -d)
    }
}

fun reasonText(nextDate: Long?, nextKm: Int?, odo: Int, today: Long): String {
    val parts = ArrayList<String>()
    if (nextDate != null) parts.add("Date: ${fmt(nextDate)} (${dueText(nextDate, today)})")
    if (nextKm != null) parts.add("Odometer: ${kmFmt(odo)}, due at ${kmFmt(nextKm)} (${kmLeftText(nextKm, odo)})")
    return parts.joinToString("\n")
}

fun scheduleText(date: Long?, km: Int?): String {
    val p = ArrayList<String>()
    if (date != null) p.add(fmt(date))
    if (km != null) p.add(kmFmt(km))
    return if (p.isEmpty()) "Not scheduled" else p.joinToString("  or  ")
}

fun normReg(s: String): String = s.filter { it.isLetterOrDigit() }.lowercase()

/** Should an "approaching" date notification go out today? offsets = days before the due date. */
fun shouldNotifyUpcoming(nextDate: Long?, today: Long, week: Boolean, three: Boolean, one: Boolean): Boolean {
    if (nextDate == null) return false
    return when (nextDate - today) {
        7L -> week
        3L -> three
        1L -> one
        else -> false
    }
}

/** True when this odometer change newly reaches/crosses the service kilometre. */
fun kmNewlyReached(oldOdo: Int?, oldNextKm: Int?, newOdo: Int, newNextKm: Int?): Boolean {
    if (newNextKm == null || newOdo < newNextKm) return false
    val already = oldOdo != null && oldNextKm == newNextKm && oldOdo >= newNextKm
    return !already
}
