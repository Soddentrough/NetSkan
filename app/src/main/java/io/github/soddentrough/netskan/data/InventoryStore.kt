package io.github.soddentrough.netskan.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.soddentrough.netskan.model.DeviceCategory
import io.github.soddentrough.netskan.model.Host
import io.github.soddentrough.netskan.model.HostnameSource
import io.github.soddentrough.netskan.model.ServiceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * Local inventory persistence contract supporting offline Wake-on-LAN, persistent custom notes,
 * manual MAC overrides, and per-network baseline port-drift detection.
 */
interface InventoryStore {
    suspend fun loadHostsForNetwork(networkKey: String): List<Host>
    suspend fun upsertHosts(networkKey: String, hosts: List<Host>)
    suspend fun deleteHost(networkKey: String, hostId: String)
}

class InMemoryInventoryStore : InventoryStore {
    private val map = ConcurrentHashMap<String, MutableMap<String, Host>>()

    override suspend fun loadHostsForNetwork(networkKey: String): List<Host> {
        return map[networkKey]?.values?.map { it.copy(isReachable = false) } ?: emptyList()
    }

    override suspend fun upsertHosts(networkKey: String, hosts: List<Host>) {
        val bucket = map.getOrPut(networkKey) { ConcurrentHashMap() }
        for (h in hosts) {
            val key = storageKeyFor(h)
            val savedBaseline = h.openPorts.ifEmpty { h.baselinePorts }
            bucket[key] = h.copy(baselinePorts = savedBaseline)
        }
    }

    override suspend fun deleteHost(networkKey: String, hostId: String) {
        val bucket = map[networkKey] ?: return
        val match = bucket.entries.firstOrNull { it.value.id == hostId }?.key
        if (match != null) bucket.remove(match)
    }

    companion object {
        fun storageKeyFor(host: Host): String =
            host.effectiveMac?.uppercase() ?: "IP:${host.ip}"
    }
}

class SqliteInventoryStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION),
    InventoryStore {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE saved_hosts (
                network_key TEXT NOT NULL,
                storage_key TEXT NOT NULL,
                host_id TEXT NOT NULL,
                ip TEXT NOT NULL,
                all_ips_json TEXT NOT NULL,
                hostname TEXT,
                hostname_source TEXT NOT NULL,
                mac TEXT,
                manual_mac TEXT,
                vendor TEXT,
                os TEXT,
                category TEXT NOT NULL,
                device_model TEXT,
                is_pinned INTEGER NOT NULL DEFAULT 0,
                baseline_ports_json TEXT NOT NULL,
                services_json TEXT NOT NULL,
                detailed_services_json TEXT NOT NULL,
                custom_notes TEXT,
                last_seen_epoch_ms INTEGER NOT NULL,
                PRIMARY KEY (network_key, storage_key)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_saved_hosts_network ON saved_hosts(network_key)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS saved_hosts")
        onCreate(db)
    }

    override suspend fun loadHostsForNetwork(networkKey: String): List<Host> = withContext(Dispatchers.IO) {
        val results = mutableListOf<Host>()
        val db = readableDatabase
        db.query(
            "saved_hosts",
            null,
            "network_key = ?",
            arrayOf(networkKey),
            null,
            null,
            "last_seen_epoch_ms DESC"
        ).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow("host_id")
            val ipCol = cursor.getColumnIndexOrThrow("ip")
            val allIpsCol = cursor.getColumnIndexOrThrow("all_ips_json")
            val hostnameCol = cursor.getColumnIndexOrThrow("hostname")
            val sourceCol = cursor.getColumnIndexOrThrow("hostname_source")
            val macCol = cursor.getColumnIndexOrThrow("mac")
            val manualMacCol = cursor.getColumnIndexOrThrow("manual_mac")
            val vendorCol = cursor.getColumnIndexOrThrow("vendor")
            val osCol = cursor.getColumnIndexOrThrow("os")
            val catCol = cursor.getColumnIndexOrThrow("category")
            val modelCol = cursor.getColumnIndexOrThrow("device_model")
            val pinnedCol = cursor.getColumnIndexOrThrow("is_pinned")
            val baselineCol = cursor.getColumnIndexOrThrow("baseline_ports_json")
            val servicesCol = cursor.getColumnIndexOrThrow("services_json")
            val detailedCol = cursor.getColumnIndexOrThrow("detailed_services_json")
            val notesCol = cursor.getColumnIndexOrThrow("custom_notes")
            val seenCol = cursor.getColumnIndexOrThrow("last_seen_epoch_ms")

            while (cursor.moveToNext()) {
                val allIps = runCatching { json.decodeFromString<List<String>>(cursor.getString(allIpsCol)) }
                    .getOrDefault(emptyList())
                val baselinePorts = runCatching { json.decodeFromString<List<Int>>(cursor.getString(baselineCol)) }
                    .getOrDefault(emptyList())
                val services = runCatching { json.decodeFromString<List<String>>(cursor.getString(servicesCol)) }
                    .getOrDefault(emptyList())
                val detailedServices = runCatching {
                    json.decodeFromString<List<ServiceInfo>>(cursor.getString(detailedCol))
                }.getOrDefault(emptyList())

                val category = runCatching { DeviceCategory.valueOf(cursor.getString(catCol)) }
                    .getOrDefault(DeviceCategory.GENERIC)
                val source = runCatching { HostnameSource.valueOf(cursor.getString(sourceCol)) }
                    .getOrDefault(HostnameSource.NONE)

                results.add(
                    Host(
                        id = cursor.getString(idCol),
                        ip = cursor.getString(ipCol),
                        allIps = allIps,
                        hostname = if (cursor.isNull(hostnameCol)) null else cursor.getString(hostnameCol),
                        hostnameSource = source,
                        mac = if (cursor.isNull(macCol)) null else cursor.getString(macCol),
                        manualMac = if (cursor.isNull(manualMacCol)) null else cursor.getString(manualMacCol),
                        vendor = if (cursor.isNull(vendorCol)) null else cursor.getString(vendorCol),
                        os = if (cursor.isNull(osCol)) null else cursor.getString(osCol),
                        deviceCategory = category,
                        deviceModel = if (cursor.isNull(modelCol)) null else cursor.getString(modelCol),
                        isReachable = false, // Loaded offline until confirmed live by a scan
                        isPinned = cursor.getInt(pinnedCol) != 0,
                        openPorts = baselinePorts,
                        baselinePorts = baselinePorts,
                        services = services,
                        detailedServices = detailedServices,
                        customNotes = if (cursor.isNull(notesCol)) null else cursor.getString(notesCol),
                        lastSeenEpochMs = cursor.getLong(seenCol)
                    )
                )
            }
        }
        results
    }

    override suspend fun upsertHosts(networkKey: String, hosts: List<Host>) = withContext(Dispatchers.IO) {
        if (hosts.isEmpty()) return@withContext
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            for (h in hosts) {
                val baseline = if (h.openPorts.isNotEmpty()) {
                    (h.baselinePorts + h.openPorts).distinct().sorted()
                } else {
                    h.baselinePorts
                }
                val values = ContentValues().apply {
                    put("network_key", networkKey)
                    put("storage_key", InMemoryInventoryStore.storageKeyFor(h))
                    put("host_id", h.id)
                    put("ip", h.ip)
                    put("all_ips_json", json.encodeToString(h.allIps))
                    put("hostname", h.hostname)
                    put("hostname_source", h.hostnameSource.name)
                    put("mac", h.mac)
                    put("manual_mac", h.manualMac)
                    put("vendor", h.vendor)
                    put("os", h.os)
                    put("category", h.deviceCategory.name)
                    put("device_model", h.deviceModel)
                    put("is_pinned", if (h.isPinned) 1 else 0)
                    put("baseline_ports_json", json.encodeToString(baseline))
                    put("services_json", json.encodeToString(h.services))
                    put("detailed_services_json", json.encodeToString(h.detailedServices))
                    put("custom_notes", h.customNotes)
                    put("last_seen_epoch_ms", h.lastSeenEpochMs)
                }
                db.insertWithOnConflict("saved_hosts", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override suspend fun deleteHost(networkKey: String, hostId: String) = withContext(Dispatchers.IO) {
        writableDatabase.delete(
            "saved_hosts",
            "network_key = ? AND host_id = ?",
            arrayOf(networkKey, hostId)
        )
        Unit
    }

    companion object {
        private const val DB_NAME = "netskan_inventory.db"
        private const val DB_VERSION = 1
    }
}
