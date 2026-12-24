package io.github.rinceyuan.pilot.network

import android.util.Log
import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * Resilient OkHttp [Dns] wrapper that rides out transient Android cellular / Wi-Fi handoff
 * `UnknownHostException` spikes:
 * 1. Performs a normal [delegate] lookup and caches resolved IPs on success (bounded LRU).
 * 2. On [UnknownHostException], retries [delegate] once after a brief backoff ([retryDelayMs]) to
 *    absorb Android interface-switch DNS settling races.
 * 3. If the retry still fails and a previously resolved IP list exists within [staleTtlMs], returns
 *    the cached addresses as an emergency fallback (TLS SNI + certificate validation still verify
 *    the endpoint cryptographically).
 */
class ResilientDns internal constructor(
    private val delegate: Dns = Dns.SYSTEM,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val sleeper: (Long) -> Unit = Thread::sleep,
    private val retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS,
    private val staleTtlMs: Long = DEFAULT_STALE_TTL_MS,
    private val maxEntries: Int = MAX_CACHE_ENTRIES
) : Dns {

    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val resolvedAtMs: Long
    )

    private val lock = Any()
    private val cache = object : LinkedHashMap<String, CacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean =
            size > maxEntries
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val key = hostname.trim().lowercase()
        try {
            return lookupAndCache(hostname, key)
        } catch (firstErr: UnknownHostException) {
            if (retryDelayMs > 0L) {
                try {
                    sleeper(retryDelayMs)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw firstErr
                }
            }
            try {
                return lookupAndCache(hostname, key)
            } catch (secondErr: UnknownHostException) {
                val fallback = getStaleFallback(key)
                if (fallback != null) {
                    runCatching {
                        Log.w(TAG, "System DNS failed for $hostname (${secondErr.message}); using ${fallback.size} cached IP(s)")
                    }
                    return fallback
                }
                throw secondErr
            }
        }
    }

    private fun lookupAndCache(hostname: String, key: String): List<InetAddress> {
        val resolved = delegate.lookup(hostname)
        if (resolved.isNotEmpty()) {
            synchronized(lock) {
                cache[key] = CacheEntry(addresses = resolved.toList(), resolvedAtMs = clockMs())
            }
        }
        return resolved
    }

    private fun getStaleFallback(key: String): List<InetAddress>? {
        val now = clockMs()
        return synchronized(lock) {
            val entry = cache[key] ?: return@synchronized null
            if (now - entry.resolvedAtMs <= staleTtlMs && entry.addresses.isNotEmpty()) {
                entry.addresses
            } else {
                cache.remove(key)
                null
            }
        }
    }

    companion object {
        private const val TAG = "ResilientDns"
        internal const val DEFAULT_RETRY_DELAY_MS = 250L
        internal const val DEFAULT_STALE_TTL_MS = 24L * 60L * 60L * 1000L
        internal const val MAX_CACHE_ENTRIES = 32
    }
}
