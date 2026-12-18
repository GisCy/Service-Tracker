package com.servicetracker.app

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Entity(tableName = "vehicles")
data class Vehicle(
    @PrimaryKey val uid: String = UUID.randomUUID().toString(),
    val regNo: String,
    val name: String,
    val category: String = "Car",
    val fuel: String = "",
    val odometer: Int = 0,
    val remarks: String = "",
    val lastDate: Long? = null,
    val lastKm: Int? = null,
    val lastRemarks: String = "",
    val nextDate: Long? = null,
    val nextKm: Int? = null,
    val nextRemarks: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false
)

@Entity(tableName = "services", indices = [Index("vehicleUid")])
data class ServiceRecord(
    @PrimaryKey val uid: String = UUID.randomUUID().toString(),
    val vehicleUid: String,
    val date: Long,
    val odometer: Int,
    val description: String = "",
    val remarks: String = "",
    val prevNextDate: Long? = null,
    val prevNextKm: Int? = null,
    val newNextDate: Long? = null,
    val newNextKm: Int? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false
)

@Dao
abstract class AppDao {
    @Query("SELECT * FROM vehicles WHERE deleted = 0") abstract fun vehicles(): Flow<List<Vehicle>>
    @Query("SELECT * FROM vehicles WHERE uid = :uid AND deleted = 0") abstract fun vehicle(uid: String): Flow<Vehicle?>
    @Query("SELECT * FROM vehicles WHERE uid = :uid") abstract suspend fun getVehicleRaw(uid: String): Vehicle?
    @Query("SELECT * FROM vehicles WHERE deleted = 0") abstract suspend fun activeVehicles(): List<Vehicle>
    @Query("SELECT * FROM vehicles") abstract suspend fun allVehiclesRaw(): List<Vehicle>
    @Query("SELECT * FROM services") abstract suspend fun allServicesRaw(): List<ServiceRecord>
    @Query("SELECT * FROM services WHERE uid = :uid") abstract suspend fun getServiceRaw(uid: String): ServiceRecord?
    @Query("SELECT * FROM services WHERE vehicleUid = :uid AND deleted = 0 ORDER BY date DESC, odometer DESC")
    abstract fun services(uid: String): Flow<List<ServiceRecord>>
    @Query("SELECT * FROM services WHERE deleted = 0 ORDER BY date DESC, odometer DESC")
    abstract fun allServices(): Flow<List<ServiceRecord>>

    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertVehicle(v: Vehicle)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertService(s: ServiceRecord)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertVehicles(l: List<Vehicle>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) abstract suspend fun upsertServices(l: List<ServiceRecord>)
    @Query("DELETE FROM vehicles") abstract suspend fun clearVehicles()
    @Query("DELETE FROM services") abstract suspend fun clearServices()
    @Query("UPDATE services SET deleted = 1, updatedAt = :t WHERE vehicleUid = :uid AND deleted = 0")
    abstract suspend fun softDeleteServicesOf(uid: String, t: Long)

    // Records are never physically removed on delete: they are flagged, so deletions sync correctly.
    @Transaction
    open suspend fun deleteVehicle(v: Vehicle, t: Long) {
        upsertVehicle(v.copy(deleted = true, updatedAt = t))
        softDeleteServicesOf(v.uid, t)
    }

    @Transaction
    open suspend fun complete(v: Vehicle, s: ServiceRecord) { upsertService(s); upsertVehicle(v) }

    @Transaction
    open suspend fun replaceAll(vs: List<Vehicle>, ss: List<ServiceRecord>) {
        clearVehicles(); clearServices(); upsertVehicles(vs); upsertServices(ss)
    }

    /** Merges Google Drive data into the phone. Newer change wins per record; returns number of conflicts. */
    @Transaction
    open suspend fun mergeRemote(vs: List<Vehicle>, ss: List<ServiceRecord>, lastSync: Long): Int {
        var conflicts = 0
        for (r in vs) {
            val l = getVehicleRaw(r.uid)
            if (l == null) { upsertVehicle(r); continue }
            if (l == r) continue
            if (l.updatedAt > lastSync && r.updatedAt > lastSync) conflicts++
            if (r.updatedAt > l.updatedAt) upsertVehicle(r)
        }
        for (r in ss) {
            val l = getServiceRaw(r.uid)
            if (l == null) { upsertService(r); continue }
            if (l == r) continue
            if (l.updatedAt > lastSync && r.updatedAt > lastSync) conflicts++
            if (r.updatedAt > l.updatedAt) upsertService(r)
        }
        return conflicts
    }
}

// NOTE: when future versions add new fields, add a Room Migration here. Never use destructive migration.
@Database(entities = [Vehicle::class, ServiceRecord::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao
    companion object {
        @Volatile private var inst: AppDb? = null
        fun get(c: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, AppDb::class.java, "servicetracker.db").build().also { inst = it }
        }
    }
}

class Repo(private val ctx: Context) {
    val dao: AppDao = AppDb.get(ctx).dao()
    private fun now() = System.currentTimeMillis()

    suspend fun saveVehicle(v: Vehicle, old: Vehicle?) {
        val nv = v.copy(updatedAt = now())
        dao.upsertVehicle(nv)
        Reminders.kmCheck(ctx, old, nv)
        Sync.request(ctx)
    }

    suspend fun deleteVehicle(v: Vehicle) {
        dao.deleteVehicle(v, now()); Reminders.cancelFor(ctx, v); Sync.request(ctx)
    }

    suspend fun saveService(s: ServiceRecord) { dao.upsertService(s.copy(updatedAt = now())); Sync.request(ctx) }

    suspend fun deleteService(s: ServiceRecord) { dao.upsertService(s.copy(deleted = true, updatedAt = now())); Sync.request(ctx) }

    /** "Mark as Done": saves history, updates last service, sets the next schedule. Old records are kept. */
    suspend fun complete(v: Vehicle, s: ServiceRecord, nextDate: Long?, nextKm: Int?, nextRemarks: String) {
        val t = now()
        val latest = v.lastDate == null || s.date >= v.lastDate
        val nv = v.copy(
            odometer = maxOf(v.odometer, s.odometer),
            lastDate = if (latest) s.date else v.lastDate,
            lastKm = if (latest) s.odometer else v.lastKm,
            lastRemarks = if (latest) s.remarks.ifBlank { s.description } else v.lastRemarks,
            nextDate = nextDate, nextKm = nextKm, nextRemarks = nextRemarks, updatedAt = t
        )
        dao.complete(nv, s.copy(updatedAt = t))
        Reminders.cancelFor(ctx, v)
        Sync.request(ctx)
    }
}
