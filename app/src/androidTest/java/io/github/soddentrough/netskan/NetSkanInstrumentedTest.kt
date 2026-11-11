package io.github.soddentrough.netskan

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.soddentrough.netskan.data.OuiDatabase
import io.github.soddentrough.netskan.data.SqliteInventoryStore
import io.github.soddentrough.netskan.model.DeviceCategory
import io.github.soddentrough.netskan.model.Host
import io.github.soddentrough.netskan.model.HostnameSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetSkanInstrumentedTest {

    @Test
    fun appContextAndSqliteInventoryRoundTrip() = runBlocking {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("io.github.soddentrough.netskan", appContext.packageName)

        OuiDatabase.initialize(appContext)
        assertTrue(OuiDatabase.entryCount > 35_000)

        val store = SqliteInventoryStore(appContext)
        val netKey = "test-net-${System.currentTimeMillis()}"
        val savedHost = Host(
            id = "inst-host-1",
            ip = "192.168.88.10",
            hostname = "mikrotik.lan",
            hostnameSource = HostnameSource.DNS_PTR,
            manualMac = "68:72:51:00:11:22",
            deviceCategory = DeviceCategory.ROUTER,
            isReachable = true,
            isPinned = true,
            openPorts = listOf(22, 80),
            customNotes = "Core Router"
        )
        store.upsertHosts(netKey, listOf(savedHost))
        val loaded = store.loadHostsForNetwork(netKey)
        assertEquals(1, loaded.size)
        assertEquals("mikrotik.lan", loaded.single().hostname)
        assertEquals("Core Router", loaded.single().customNotes)
        assertEquals(listOf(22, 80), loaded.single().baselinePorts)

        store.deleteHost(netKey, "inst-host-1")
        assertTrue(store.loadHostsForNetwork(netKey).isEmpty())
    }
}
