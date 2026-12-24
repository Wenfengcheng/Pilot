package io.github.rinceyuan.pilot

import io.github.rinceyuan.pilot.network.CmcApiClient
import io.github.rinceyuan.pilot.network.ResilientDns
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class ResilientDnsTest {

    @Test
    fun retriesOnceOnTransientUnknownHostException_andSucceeds() {
        var calls = 0
        val expected = listOf(InetAddress.getByAddress("api.github.com", byteArrayOf(140.toByte(), 82, 114, 6)))
        val delegate = Dns {
            calls += 1
            if (calls == 1) throw UnknownHostException("transient handoff miss")
            expected
        }
        val slept = mutableListOf<Long>()
        val dns = ResilientDns(
            delegate = delegate,
            sleeper = { slept.add(it) },
            retryDelayMs = 250L
        )

        assertEquals(expected, dns.lookup("api.github.com"))
        assertEquals(2, calls)
        assertEquals(listOf(250L), slept)
    }

    @Test
    fun fallsBackToCachedIpsWhenSystemDnsFailsRepeatedly_andRespectsStaleTtl() {
        var nowMs = 1_000L
        var shouldFail = false
        val expected = listOf(InetAddress.getByAddress("api.github.com", byteArrayOf(140.toByte(), 82, 114, 6)))
        val delegate = Dns {
            if (shouldFail) throw UnknownHostException("carrier DNS down")
            expected
        }
        val dns = ResilientDns(
            delegate = delegate,
            clockMs = { nowMs },
            sleeper = {},
            retryDelayMs = 0L,
            staleTtlMs = 60_000L
        )

        // Prime cache
        assertEquals(expected, dns.lookup("api.github.com"))

        // System DNS fails -> returns cached IPs within stale TTL
        shouldFail = true
        nowMs = 30_000L
        assertEquals(expected, dns.lookup("API.GITHUB.COM"))

        // After stale TTL expires -> propagates UnknownHostException
        nowMs = 100_000L
        var threw = false
        try {
            dns.lookup("api.github.com")
        } catch (_: UnknownHostException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun propagatesUnknownHostExceptionWhenCacheIsCold() {
        val dns = ResilientDns(
            delegate = Dns { throw UnknownHostException("offline") },
            sleeper = {},
            retryDelayMs = 0L
        )
        var threw = false
        try {
            dns.lookup("api.github.com")
        } catch (_: UnknownHostException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun isTransientRetryableIoException_matchesOnlyTransientNetworkErrors() {
        assertTrue(CmcApiClient.isTransientRetryableIoException(UnknownHostException("dns")))
        assertTrue(CmcApiClient.isTransientRetryableIoException(SocketTimeoutException("timeout")))
        assertTrue(CmcApiClient.isTransientRetryableIoException(ConnectException("refused")))
        assertTrue(CmcApiClient.isTransientRetryableIoException(EOFException("eof")))
        assertFalse(CmcApiClient.isTransientRetryableIoException(SSLHandshakeException("cert")))
        assertFalse(CmcApiClient.isTransientRetryableIoException(IOException("generic")))
    }
}
