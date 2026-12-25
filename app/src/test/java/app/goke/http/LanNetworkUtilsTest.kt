package app.goke.http

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress

class LanNetworkUtilsTest {
    private fun iface(
        name: String,
        vararg ips: String,
        isUp: Boolean = true,
        isLoopback: Boolean = false,
        isVirtual: Boolean = false,
    ): NetworkInterfaceSnapshot =
        NetworkInterfaceSnapshot(
            name = name,
            isUp = isUp,
            isLoopback = isLoopback,
            isVirtual = isVirtual,
            addresses = ips.map { InetAddress.getByName(it) },
        )

    @Test
    fun prefersWlanEthAndApOverEarlierFallbackInterface() {
        assertEquals(
            "192.168.1.42",
            selectLanIpv4(
                sequenceOf(
                    iface("rmnet0", "10.0.0.5"),
                    iface("wlan0", "192.168.1.42"),
                ),
            ),
        )
        assertEquals(
            "192.168.2.10",
            selectLanIpv4(
                sequenceOf(
                    iface("tun0", "10.8.0.2"),
                    iface("ETH0", "192.168.2.10"),
                ),
            ),
        )
        assertEquals(
            "192.168.43.1",
            selectLanIpv4(
                sequenceOf(
                    iface("usb0", "172.16.0.9"),
                    iface("ap0", "192.168.43.1"),
                ),
            ),
        )
    }

    @Test
    fun fallsBackToFirstNonPreferredSiteLocalIpv4() {
        assertEquals(
            "10.0.0.5",
            selectLanIpv4(
                sequenceOf(
                    iface("rmnet0", "10.0.0.5"),
                    iface("tun0", "172.16.0.8"),
                ),
            ),
        )
    }

    @Test
    fun skipsDownLoopbackAndVirtualInterfaces() {
        assertEquals(
            "192.168.10.20",
            selectLanIpv4(
                sequenceOf(
                    iface("wlan0", "192.168.1.2", isUp = false),
                    iface("wlan1", "192.168.1.3", isLoopback = true),
                    iface("wlan2", "192.168.1.4", isVirtual = true),
                    iface("eth1", "192.168.10.20"),
                ),
            ),
        )
    }

    @Test
    fun skipsIpv6LoopbackAndPublicIpv4Addresses() {
        assertEquals(
            "192.168.50.7",
            selectLanIpv4(
                sequenceOf(
                    iface("wlan0", "fe80::1", "127.0.0.1", "8.8.8.8", "192.168.50.7"),
                ),
            ),
        )
    }

    @Test
    fun returnsNullWhenNoSiteLocalIpv4IsPresent() {
        assertNull(
            selectLanIpv4(
                sequenceOf(
                    iface("lo", "127.0.0.1", isLoopback = true),
                    iface("wlan0", "2001:db8::1", "1.1.1.1"),
                ),
            ),
        )
        assertNull(selectLanIpv4(emptySequence()))
    }

    @Test
    fun detectLanIpv4ReturnsNullOrValidSiteLocalIpv4() {
        val detected = detectLanIpv4()
        if (detected != null) {
            val addr = InetAddress.getByName(detected)
            assertTrue(addr is Inet4Address)
            assertTrue(!addr.isLoopbackAddress && addr.isSiteLocalAddress)
        }
    }
}
