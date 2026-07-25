package com.nourtube.app.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the VPN Gate CSV parser that replaced the dead `site43.mobilejumps.org` endpoint.
 * The sample rows mirror the real catalog's shape (verified against a live fetch).
 */
class VpnGateCsvTest {

    /** A minimal but valid `.ovpn`, base64'd — what column 14 actually carries. */
    private fun ovpn(remote: String): String {
        val config = "client\ndev tun\nproto udp\nremote $remote 1194\n"
        return java.util.Base64.getEncoder().encodeToString(config.toByteArray())
    }

    private fun row(
        host: String,
        ping: String,
        speed: String,
        countryLong: String,
        countryShort: String,
        config: String,
    ) = listOf(
        host, "1.2.3.4", "100", ping, speed, countryLong, countryShort,
        "5", "1000", "10", "100", "2weeks", "operator", "message", config,
    ).joinToString(",")

    private fun catalog(vararg rows: String) = buildString {
        appendLine("*vpn_servers")
        appendLine("#HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions,Uptime,TotalUsers,TotalTraffic,LogType,Operator,Message,OpenVPN_ConfigData_Base64")
        rows.forEach { appendLine(it) }
        appendLine("*")
    }

    @Test
    fun `parses the real catalog shape into countries`() {
        val csv = catalog(
            row("public-vpn-185", "20", "559407918", "Japan", "JP", ovpn("jp.example")),
            row("vpn900123", "35", "12000000", "Korea Republic of", "KR", ovpn("kr.example")),
        )
        val result = parseVpnGateCsv(csv)
        assertEquals(2, result.size)
        assertEquals(listOf("Japan", "Korea Republic of"), result.map { it.country })
        assertTrue(result[0].servers[0].ovpnConfig.contains("remote jp.example 1194"))
    }

    @Test
    fun `the marker and header lines are not treated as servers`() {
        assertTrue(parseVpnGateCsv("*vpn_servers\n#HostName,IP\n*").isEmpty())
        assertTrue(parseVpnGateCsv("").isEmpty())
    }

    @Test
    fun `server labels carry the numbers you would pick a server on`() {
        val csv = catalog(row("public-vpn-185", "20", "559407918", "Japan", "JP", ovpn("jp.example")))
        val name = parseVpnGateCsv(csv)[0].servers[0].serverName
        assertTrue("expected the host in '$name'", name.contains("public-vpn-185"))
        assertTrue("expected a speed in '$name'", name.contains("Mbps"))
        assertTrue("expected a ping in '$name'", name.contains("20ms"))
    }

    @Test
    fun `a row whose config is not valid base64 is dropped, not crashed on`() {
        val csv = catalog(row("bad", "10", "1000000", "Nowhere", "XX", "!!!not base64!!!"))
        assertTrue(parseVpnGateCsv(csv).isEmpty())
    }

    @Test
    fun `a config with no remote line is dropped — it could never connect`() {
        val useless = java.util.Base64.getEncoder().encodeToString("client\ndev tun\n".toByteArray())
        val csv = catalog(row("empty", "10", "1000000", "Nowhere", "XX", useless))
        assertTrue(parseVpnGateCsv(csv).isEmpty())
    }

    @Test
    fun `short rows are skipped rather than throwing`() {
        val csv = "*vpn_servers\nhost,1.2.3.4,100\n*"
        assertTrue(parseVpnGateCsv(csv).isEmpty())
    }

    @Test
    fun `servers within a country are ordered fastest first and capped`() {
        val rows = (1..12).map {
            row("host$it", "10", "${it * 1_000_000}", "Japan", "JP", ovpn("jp$it.example"))
        }.toTypedArray()
        val servers = parseVpnGateCsv(catalog(*rows))[0].servers
        assertEquals(8, servers.size)
        assertTrue("fastest should be first", servers[0].serverName.contains("host12"))
    }

    @Test
    fun `country codes become flag emoji`() {
        assertEquals("🇯🇵", flagEmojiFor("JP"))
        assertEquals("🇪🇬", flagEmojiFor("eg"))
        assertEquals("", flagEmojiFor("XYZ"))
        assertEquals("", flagEmojiFor(""))
    }
}
