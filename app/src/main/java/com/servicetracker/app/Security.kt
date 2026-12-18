package com.servicetracker.app

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class AppSettings(c: Context) {
    private val sp = c.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private fun str(k: String, d: String = "") = sp.getString(k, d) ?: d
    var pinHash: String
        get() = str("pinHash")
        set(v) { sp.edit().putString("pinHash", v).commit() }
    var recoveryHash: String
        get() = str("recoveryHash")
        set(v) { sp.edit().putString("recoveryHash", v).commit() }
    val hasPin: Boolean get() = pinHash.isNotEmpty()
    var lockMinutes: Int
        get() = sp.getInt("lockMinutes", 0)
        set(v) { sp.edit().putInt("lockMinutes", v).apply() }
    var notifyEnabled: Boolean
        get() = sp.getBoolean("notifyEnabled", true)
        set(v) { sp.edit().putBoolean("notifyEnabled", v).apply() }
    var notifyWeek: Boolean
        get() = sp.getBoolean("notifyWeek", true)
        set(v) { sp.edit().putBoolean("notifyWeek", v).apply() }
    var notify3: Boolean
        get() = sp.getBoolean("notify3", true)
        set(v) { sp.edit().putBoolean("notify3", v).apply() }
    var notify1: Boolean
        get() = sp.getBoolean("notify1", true)
        set(v) { sp.edit().putBoolean("notify1", v).apply() }
    var notifyOnDue: Boolean
        get() = sp.getBoolean("notifyOnDue", true)
        set(v) { sp.edit().putBoolean("notifyOnDue", v).apply() }
    var notifyHour: Int
        get() = sp.getInt("notifyHour", 9)
        set(v) { sp.edit().putInt("notifyHour", v).apply() }
    var notifyMinute: Int
        get() = sp.getInt("notifyMinute", 0)
        set(v) { sp.edit().putInt("notifyMinute", v).apply() }
    var driveConnected: Boolean
        get() = sp.getBoolean("driveConnected", false)
        set(v) { sp.edit().putBoolean("driveConnected", v).apply() }
    var driveEmail: String
        get() = str("driveEmail")
        set(v) { sp.edit().putString("driveEmail", v).apply() }
    var autoSync: Boolean
        get() = sp.getBoolean("autoSync", true)
        set(v) { sp.edit().putBoolean("autoSync", v).apply() }
    var lastSyncAt: Long
        get() = sp.getLong("lastSyncAt", 0L)
        set(v) { sp.edit().putLong("lastSyncAt", v).apply() }
    var lastSyncMsg: String
        get() = str("lastSyncMsg")
        set(v) { sp.edit().putString("lastSyncMsg", v).apply() }
}

object Crypto {
    private val rnd = SecureRandom()
    private val MAGIC = "SOLB1".toByteArray()
    fun rand(n: Int): ByteArray = ByteArray(n).also { rnd.nextBytes(it) }
    private fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)
    private fun kdf(p: String, salt: ByteArray, iter: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(p.toCharArray(), salt, iter, 256)).encoded

    /** One-way scrambled form of a PIN / code (the real value is never stored). */
    fun hash(secret: String): String { val s = rand(16); return b64(s) + ":" + b64(kdf(secret, s, 60000)) }
    fun verify(secret: String, stored: String): Boolean {
        val p = stored.split(":")
        if (p.size != 2) return false
        return MessageDigest.isEqual(kdf(secret, unb64(p[0]), 60000), unb64(p[1]))
    }

    fun newCode(): String {
        val a = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..12).map { a[rnd.nextInt(a.length)] }.joinToString("").chunked(4).joinToString("-")
    }
    fun normCode(s: String): String = s.uppercase().filter { it.isLetterOrDigit() }

    fun encrypt(data: ByteArray, pw: String): ByteArray {
        val salt = rand(16); val iv = rand(12)
        val ci = Cipher.getInstance("AES/GCM/NoPadding")
        ci.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kdf(pw, salt, 150000), "AES"), GCMParameterSpec(128, iv))
        return MAGIC + salt + iv + ci.doFinal(data)
    }

    fun decrypt(blob: ByteArray, pw: String): ByteArray? {
        if (blob.size < 34 || !blob.copyOfRange(0, 5).contentEquals(MAGIC)) return null
        return try {
            val salt = blob.copyOfRange(5, 21); val iv = blob.copyOfRange(21, 33)
            val ci = Cipher.getInstance("AES/GCM/NoPadding")
            ci.init(Cipher.DECRYPT_MODE, SecretKeySpec(kdf(pw, salt, 150000), "AES"), GCMParameterSpec(128, iv))
            ci.doFinal(blob, 33, blob.size - 33)
        } catch (e: GeneralSecurityException) { null }
    }
}


private fun JSONObject.lng(k: String): Long? = if (isNull(k)) null else getLong(k)
private fun JSONObject.int(k: String): Int? = if (isNull(k)) null else getInt(k)

/** Backup format shared by Google Drive and the encrypted file backup. The PIN is never included. */
object DataJson {
    class Parsed(val vehicles: List<Vehicle>, val services: List<ServiceRecord>, val settings: JSONObject?)

    fun build(vs: List<Vehicle>, ss: List<ServiceRecord>, st: AppSettings): String {
        val va = JSONArray()
        vs.forEach { v ->
            va.put(JSONObject().put("uid", v.uid).put("reg", v.regNo).put("name", v.name).put("cat", v.category)
                .put("fuel", v.fuel).put("odo", v.odometer).put("remarks", v.remarks)
                .put("ld", v.lastDate ?: JSONObject.NULL).put("lk", v.lastKm ?: JSONObject.NULL).put("lr", v.lastRemarks)
                .put("nd", v.nextDate ?: JSONObject.NULL).put("nk", v.nextKm ?: JSONObject.NULL).put("nr", v.nextRemarks)
                .put("upd", v.updatedAt).put("del", v.deleted))
        }
        val sa = JSONArray()
        ss.forEach { s ->
            sa.put(JSONObject().put("uid", s.uid).put("vuid", s.vehicleUid).put("date", s.date).put("odo", s.odometer)
                .put("desc", s.description).put("remarks", s.remarks)
                .put("pnd", s.prevNextDate ?: JSONObject.NULL).put("pnk", s.prevNextKm ?: JSONObject.NULL)
                .put("nnd", s.newNextDate ?: JSONObject.NULL).put("nnk", s.newNextKm ?: JSONObject.NULL)
                .put("upd", s.updatedAt).put("del", s.deleted))
        }
        val set = JSONObject().put("notifyEnabled", st.notifyEnabled).put("notifyWeek", st.notifyWeek)
            .put("notify3", st.notify3).put("notify1", st.notify1).put("notifyOnDue", st.notifyOnDue)
            .put("notifyHour", st.notifyHour).put("notifyMinute", st.notifyMinute)
            .put("lockMinutes", st.lockMinutes).put("autoSync", st.autoSync)
        return JSONObject().put("app", "servicetracker").put("version", 1).put("savedAt", System.currentTimeMillis())
            .put("vehicles", va).put("services", sa).put("settings", set).toString()
    }

    fun parse(text: String): Parsed {
        val root = JSONObject(text)
        if (root.optString("app") != "servicetracker") throw IllegalArgumentException("Not a Service Tracker backup")
        val va = root.getJSONArray("vehicles"); val sa = root.getJSONArray("services")
        val vs = (0 until va.length()).map { i ->
            val o = va.getJSONObject(i)
            Vehicle(o.getString("uid"), o.getString("reg"), o.getString("name"), o.getString("cat"), o.getString("fuel"),
                o.getInt("odo"), o.getString("remarks"), o.lng("ld"), o.int("lk"), o.getString("lr"),
                o.lng("nd"), o.int("nk"), o.getString("nr"), o.getLong("upd"), o.getBoolean("del"))
        }
        val ss = (0 until sa.length()).map { i ->
            val o = sa.getJSONObject(i)
            ServiceRecord(o.getString("uid"), o.getString("vuid"), o.getLong("date"), o.getInt("odo"), o.getString("desc"),
                o.getString("remarks"), o.lng("pnd"), o.int("pnk"), o.lng("nnd"), o.int("nnk"), o.getLong("upd"), o.getBoolean("del"))
        }
        return Parsed(vs, ss, root.optJSONObject("settings"))
    }

    fun applySettings(st: AppSettings, o: JSONObject?) {
        if (o == null) return
        st.notifyEnabled = o.optBoolean("notifyEnabled", st.notifyEnabled)
        st.notifyWeek = o.optBoolean("notifyWeek", st.notifyWeek)
        st.notify3 = o.optBoolean("notify3", st.notify3)
        st.notify1 = o.optBoolean("notify1", st.notify1)
        st.notifyOnDue = o.optBoolean("notifyOnDue", st.notifyOnDue)
        st.notifyHour = o.optInt("notifyHour", st.notifyHour)
        st.notifyMinute = o.optInt("notifyMinute", st.notifyMinute)
        st.lockMinutes = o.optInt("lockMinutes", st.lockMinutes)
        st.autoSync = o.optBoolean("autoSync", st.autoSync)
    }
}
