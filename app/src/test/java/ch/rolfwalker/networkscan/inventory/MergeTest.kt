package ch.rolfwalker.networkscan.inventory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MergeTest {
    private fun host(mac: String, ip: String, active: Boolean, name: String = "h-$mac") =
        FritzHost(ip, mac, active, name, "", "802.11", null, "", "", false)

    private fun fritz(vararg h: FritzHost) = FritzData(h.toList(), Mesh(), RouterInfo(), emptyList())

    @Test fun firstRunFlagsNothingAsNew() {
        val inv = Merge.apply(Inventory(), fritz(host("aa:00:00:00:00:01", "192.168.5.10", true), host("aa:00:00:00:00:02", "192.168.5.11", false)), null, null, 1000)
        assertEquals(2, inv.devices.size)
        assertTrue(inv.devices.none { it.isNew || it.isGone || it.isBack })
        assertEquals(1000L, inv.devices.first { it.mac == "aa:00:00:00:00:01" }.lastSeen)
    }

    @Test fun newGoneAndBackAreDetected() {
        val a = "aa:00:00:00:00:01"; val b = "aa:00:00:00:00:02"; val c = "aa:00:00:00:00:03"
        val first = Merge.apply(Inventory(), fritz(host(a, "192.168.5.10", true), host(b, "192.168.5.11", true), host(c, "192.168.5.12", false)), null, null, 1000)
        val second = Merge.apply(first, fritz(host(a, "192.168.5.10", true), host(b, "192.168.5.11", false), host(c, "192.168.5.12", true), host("aa:00:00:00:00:04", "192.168.5.13", true)), null, null, 2000)
        assertEquals(listOf("aa:00:00:00:00:04"), second.diff.added)
        assertEquals(listOf(b), second.diff.gone)
        assertEquals(listOf(c), second.diff.back)
        assertEquals(1000L, second.devices.first { it.key == b }.lastSeen)
        assertEquals(1000L, second.devices.first { it.key == a }.firstSeen)
    }

    @Test fun duplicateIpPrefersTheActiveEntryAndScanGoesToIt() {
        val scan = listOf(ScanInfo("192.168.5.101", listOf(80), "rev", listOf("x · _http._tcp"), null))
        val inv = Merge.apply(Inventory(), fritz(host("aa:00:00:00:00:01", "192.168.5.101", false), host("aa:00:00:00:00:02", "192.168.5.101", true)), scan, null, 1000)
        val active = inv.devices.first { it.mac == "aa:00:00:00:00:02" }
        assertTrue(active.scanSeen)
        assertEquals(listOf(80), active.ports)
        assertFalse(inv.devices.first { it.mac == "aa:00:00:00:00:01" }.scanSeen)
    }

    @Test fun scanOnlyDeviceBecomesObsoleteWhenRouterLearnsTheMac() {
        val scan = listOf(ScanInfo("192.168.5.124", listOf(22), null, emptyList(), null))
        val first = Merge.apply(Inventory(lastScan = 1), null, scan, null, 1000)
        assertNotNull(first.devices.firstOrNull { it.key == "ip:192.168.5.124" })
        val second = Merge.apply(first, fritz(host("aa:00:00:00:00:09", "192.168.5.124", true)), scan, null, 2000)
        assertNull(second.devices.firstOrNull { it.key.startsWith("ip:") })
        assertEquals(1, second.devices.size)
    }

    @Test fun routerNameBeatsReverseDnsAndCustomNameBeatsBoth() {
        val scan = listOf(ScanInfo("192.168.5.88", emptyList(), "MacMiniM4", emptyList(), null))
        val inv = Merge.apply(Inventory(), fritz(host("aa:00:00:00:00:01", "192.168.5.88", true, "Mac")), scan, null, 1000)
        val d = inv.devices.single()
        assertEquals("Mac", d.displayName)
        assertEquals("Eigener", d.copy(customName = "Eigener").displayName)
    }

    @Test fun randomMacDetection() {
        assertTrue(isRandomMac("da:a1:19:00:00:01"))
        assertFalse(isRandomMac("d0:11:e5:76:5b:60"))
    }

    @Test fun wanRateUnits() {
        assertEquals(1000L, wanMbit(1_000_000, "X_AVM-DE_Fiber"))
        assertEquals(50L, wanMbit(50_000_000, "DSL"))
    }
}

class VendorsTest {
    private fun dev(name: String = "", mdns: String = "", services: List<String> = emptyList(), ports: List<Int> = emptyList(), model: String = "") =
        Device(key = "k", fritzName = name, mdnsName = mdns, services = services, ports = ports, model = model)

    @Test fun macPrefixWinsOverName() {
        val hit = Vendors.detect(dev(name = "Galaxy-Tab"), "Apple, Inc.")!!
        assertEquals("apple", hit.key); assertEquals("MAC-Adresse", hit.source)
    }

    @Test fun namesAndServicesIdentifyBrandsWithoutMac() {
        assertEquals("samsung", Vendors.detect(dev(name = "S25-Ultra-von-Rolf"), null)!!.key)
        assertEquals("samsung", Vendors.detect(dev(name = "Galaxy-Tab-S7-FE"), null)!!.key)
        assertEquals("samsung", Vendors.detect(dev(name = "Z-Flip6-von-Valentyna"), null)!!.key)
        assertEquals("apple", Vendors.detect(dev(name = "Apple-TV-4K-2"), null)!!.key)
        assertEquals("apple", Vendors.detect(dev(name = "Mac"), null)!!.key)
        assertEquals("google", Vendors.detect(dev(name = "fuchsia-3c8d-2069-1174"), null)!!.key)
        assertEquals("synology", Vendors.detect(dev(name = "SYNODS224-3"), null)!!.key)
        assertEquals("apple", Vendors.detect(dev(services = listOf("MacMini · _companion-link._tcp")), null)!!.key)
        assertEquals("apple", Vendors.detect(dev(ports = listOf(62078)), null)!!.key)
    }

    @Test fun unknownStaysUnknownAndUnlistedVendorGetsLetterBadge() {
        assertNull(Vendors.detect(dev(name = "M910Q-003"), null))
        val hit = Vendors.detect(dev(), "Foo Bar Electronics Co.,Ltd")!!
        assertEquals("", hit.key); assertEquals("Foo Bar Electronics", hit.label)
    }
}
