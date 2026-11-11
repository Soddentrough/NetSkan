package io.github.soddentrough.netskan.data

import android.content.Context
import io.github.soddentrough.netskan.R
import io.github.soddentrough.netskan.model.MacAddress
import io.github.soddentrough.netskan.util.NetSkanLogger
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class VendorResolution(
    val vendor: String?,
    val isLocallyAdministered: Boolean
) {
    val displayLabel: String?
        get() = when {
            vendor != null && isLocallyAdministered -> "$vendor (Virtual/Local MAC)"
            vendor != null -> vendor
            isLocallyAdministered -> "Randomized (Private MAC)"
            else -> null
        }
}

/**
 * Binary-packed IEEE MA-L OUI database (40,425+ prefixes compiled from IEEE/hwdata).
 * Uses O(log N) binary search over a primitive [IntArray] + UTF-8 string pool.
 */
object OuiDatabase {

    @Volatile
    private var loadedTable: PackedOuiTable? = null
    private val lock = Any()

    private class PackedOuiTable(
        val packedEntries: IntArray, // Upper 24 bits: OUI, Wait -> OUI (24b) in ouiKeys, vendorIdx in ShortArray!
        val vendorIndices: ShortArray,
        val vendorOffsets: IntArray,
        val utf8Pool: ByteArray
    ) {
        fun lookupOui24(oui24: Int): String? {
            val idx = packedEntries.binarySearch(oui24)
            if (idx < 0) return null
            val vIdx = vendorIndices[idx].toInt() and 0xFFFF
            if (vIdx + 1 >= vendorOffsets.size) return null
            val start = vendorOffsets[vIdx]
            val end = vendorOffsets[vIdx + 1]
            if (start < 0 || end > utf8Pool.size || end < start) return null
            return String(utf8Pool, start, end - start, Charsets.UTF_8)
        }
    }

    fun initialize(context: Context) {
        if (loadedTable != null) return
        synchronized(lock) {
            if (loadedTable != null) return
            try {
                context.resources.openRawResource(R.raw.oui_db).use { stream ->
                    loadedTable = parseStream(stream)
                }
            } catch (e: Exception) {
                NetSkanLogger.w("OuiDatabase", "Failed to load raw oui_db resource", e)
            }
        }
    }

    private fun ensureLoadedForJvmFallback(): PackedOuiTable? {
        loadedTable?.let { return it }
        synchronized(lock) {
            loadedTable?.let { return it }
            val resStream = OuiDatabase::class.java.getResourceAsStream("/oui_db.bin") ?: return null
            return try {
                resStream.use { parseStream(it) }.also { loadedTable = it }
            } catch (e: Exception) {
                NetSkanLogger.w("OuiDatabase", "Failed to load classpath /oui_db.bin", e)
                null
            }
        }
    }

    private fun parseStream(stream: InputStream): PackedOuiTable {
        val bytes = stream.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val magic = ByteArray(4)
        buf.get(magic)
        require(magic.contentEquals(byteArrayOf('N'.code.toByte(), 'S'.code.toByte(), 'D'.code.toByte(), '1'.code.toByte()))) {
            "Invalid OUI database magic header"
        }

        val entryCount = buf.int
        val vendorCount = buf.int
        val ouiKeys = IntArray(entryCount)
        val vendorIndices = ShortArray(entryCount)

        for (i in 0 until entryCount) {
            val b0 = buf.get().toInt() and 0xFF
            val b1 = buf.get().toInt() and 0xFF
            val b2 = buf.get().toInt() and 0xFF
            ouiKeys[i] = (b0 shl 16) or (b1 shl 8) or b2
            vendorIndices[i] = buf.short
        }

        val offsets = IntArray(vendorCount + 1)
        for (i in 0..vendorCount) {
            offsets[i] = buf.int
        }

        val poolBytes = ByteArray(buf.remaining())
        buf.get(poolBytes)
        return PackedOuiTable(ouiKeys, vendorIndices, offsets, poolBytes)
    }

    fun resolve(macString: String?): VendorResolution {
        val parsed = MacAddress.parse(macString) ?: return VendorResolution(null, false)
        return resolve(parsed)
    }

    fun resolve(mac: MacAddress): VendorResolution {
        val table = ensureLoadedForJvmFallback()
        val vendor = table?.lookupOui24(mac.oui24)
        return VendorResolution(
            vendor = vendor,
            isLocallyAdministered = mac.isLocallyAdministered
        )
    }

    fun lookupVendor(macString: String?): String? {
        val parsed = MacAddress.parse(macString) ?: return null
        return ensureLoadedForJvmFallback()?.lookupOui24(parsed.oui24)
    }

    val entryCount: Int
        get() = ensureLoadedForJvmFallback()?.packedEntries?.size ?: 0
}
