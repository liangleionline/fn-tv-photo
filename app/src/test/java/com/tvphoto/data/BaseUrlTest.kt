package com.tvphoto.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The app speaks both HTTPS and the cleartext port fnOS also serves.
 *
 * These pin the address rules: what a bare address becomes, what an explicit scheme is
 * allowed to mean, and which addresses are local enough for a failed handshake to be
 * retried in the clear.
 */
class BaseUrlTest {

    @Test
    fun `a bare address becomes https on the secure port`() {
        assertEquals("https://192.168.1.10:5667", normalizeBaseUrl("192.168.1.10"))
    }

    @Test
    fun `an explicit port is preserved`() {
        assertEquals("https://192.168.31.14:50317", normalizeBaseUrl("192.168.31.14:50317"))
        assertEquals("https://nas.local:8000", normalizeBaseUrl("nas.local:8000"))
    }

    @Test
    fun `a typed scheme is honoured`() {
        assertEquals("https://nas.example.com:5667", normalizeBaseUrl("https://nas.example.com"))
        assertEquals("http://nas.example.com:50316", normalizeBaseUrl("http://nas.example.com:50316"))
        assertEquals("http://10.0.2.2:5666", normalizeBaseUrl("http://10.0.2.2/"))
        assertEquals("http://10.0.2.2:9000", normalizeBaseUrl("http://10.0.2.2:9000/some/path"))
        assertEquals("https://10.0.2.2:9000", normalizeBaseUrl("https://10.0.2.2:9000/some/path"))
    }

    /**
     * 5666 is fnOS's cleartext port, so an address naming it can only have meant http —
     * the one case where a scheme-less address is not assumed secure.
     */
    @Test
    fun `the cleartext default port implies http even with no scheme typed`() {
        assertEquals("http://192.168.1.4:5666", normalizeBaseUrl("192.168.1.4:5666"))
        assertEquals("http://nas:5666", normalizeBaseUrl("nas:5666"))
    }

    /**
     * The regression this guards: with a Chinese IME, typing `10.0.2.2` can produce
     * ideographic full stops, which previously only worked because the URL stack's
     * IDN nameprep happened to fold them back.
     */
    @Test
    fun `full-width address typed by a Chinese IME is folded to ASCII`() {
        assertEquals("https://10.0.2.2:5667", normalizeBaseUrl("10\u30020\u30022\u30022"))
        assertEquals("https://10.0.2.2:5667", normalizeBaseUrl("10\uFF0E0\uFF0E2\uFF0E2"))
        assertEquals(
            "https://192.168.1.10:5667",
            normalizeBaseUrl("\uFF11\uFF19\uFF12\u3002\uFF11\uFF16\uFF18\u3002\uFF11\u3002\uFF11\uFF10"),
        )
    }

    @Test
    fun `full-width colon separates the port`() {
        assertEquals("https://10.0.2.2:50317", normalizeBaseUrl("10.0.2.2\uFF1A50317"))
    }

    @Test
    fun `surrounding whitespace is ignored`() {
        assertEquals("https://10.0.2.2:5667", normalizeBaseUrl("  10.0.2.2  "))
    }

    @Test
    fun `blank input yields an empty base url`() {
        assertEquals("", normalizeBaseUrl(""))
        assertEquals("", normalizeBaseUrl("   "))
        assertEquals("", normalizeBaseUrl("http://"))
        assertEquals("", normalizeBaseUrl("https://"))
        assertEquals("", normalizeBaseUrl("https:///p/api"))
    }

    @Test
    fun `ipv6 literal keeps its brackets`() {
        assertEquals("https://[fd00::1]:5667", normalizeBaseUrl("[fd00::1]"))
        assertEquals("https://[fd00::1]:8080", normalizeBaseUrl("[fd00::1]:8080"))
        assertEquals("http://[fd00::1]:5666", normalizeBaseUrl("http://[fd00::1]"))
    }

    @Test
    fun `displayHost drops the scheme`() {
        assertEquals("10.0.2.2:5667", displayHost("https://10.0.2.2:5667"))
        assertEquals("192.168.1.4:8080", displayHost("http://192.168.1.4:8080"))
        assertEquals("nas.example.com:50317", displayHost("https://nas.example.com:50317"))
    }

    @Test
    fun `only private addresses are local`() {
        assertTrue(isLocalAddress("https://192.168.1.4:8080"))
        assertTrue(isLocalAddress("https://10.0.2.2:5667"))
        assertTrue(isLocalAddress("https://172.16.5.9:5667"))
        assertTrue(isLocalAddress("https://169.254.10.1:5667"))
        assertTrue(isLocalAddress("https://nas.local:5667"))
        assertTrue(isLocalAddress("https://localhost:5667"))

        assertFalse(isLocalAddress("https://8.8.8.8:5667"))
        assertFalse(isLocalAddress("https://nas.example.com:5667"))
        assertFalse(isLocalAddress("https://172.32.0.1:5667"))
        assertFalse(isLocalAddress(""))
    }

    @Test
    fun `the cleartext variant swaps the secure port for the plain one`() {
        assertEquals("http://192.168.1.4:5666", cleartextVariantOf("https://192.168.1.4:5667"))
        assertEquals("http://nas:5666", cleartextVariantOf("https://nas:5667"))
        assertEquals("http://192.168.1.4:8080", cleartextVariantOf("https://192.168.1.4:8080"))
        assertNull(cleartextVariantOf("http://192.168.1.4:5666"))
    }
}