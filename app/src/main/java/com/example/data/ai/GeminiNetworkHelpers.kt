package com.example.data.ai

import com.example.data.preferences.GeminiModelOptions
import okhttp3.Call
import okhttp3.Connection
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException

internal const val GEMINI_API_HOST = "generativelanguage.googleapis.com"

internal enum class RequestPhase {
    INITIALIZING,
    DNS,
    CONNECT,
    TLS,
    SENDING_REQUEST,
    WAITING_RESPONSE,
    READING_BODY,
    DONE
}

internal class RequestPhaseTracker(
    initialPhase: RequestPhase = RequestPhase.INITIALIZING,
    private val startedAtNanos: Long = System.nanoTime()
) {
    private val phase = AtomicReference(initialPhase)
    private val connected = AtomicBoolean(false)
    val resolvedFamilies = AtomicReference<String?>(null)
    val lastAddressFamily = AtomicReference<String?>(null)

    val currentPhase: RequestPhase
        get() = phase.get()

    val isConnected: Boolean
        get() = connected.get()

    fun updatePhase(next: RequestPhase) {
        phase.set(next)
    }

    fun markConnected() {
        connected.set(true)
    }

    fun recordDns(addresses: List<InetAddress>) {
        val hasV4 = addresses.any { it is Inet4Address }
        val hasV6 = addresses.any { it is Inet6Address }
        resolvedFamilies.set(
            when {
                hasV4 && hasV6 -> "IPv4+IPv6"
                hasV4 -> "IPv4"
                hasV6 -> "IPv6"
                else -> null
            }
        )
    }

    fun recordAddress(address: InetAddress?) {
        val family = when (address) {
            is Inet4Address -> "IPv4"
            is Inet6Address -> "IPv6"
            else -> null
        }
        if (family != null) {
            lastAddressFamily.set(family)
        }
    }

    fun elapsedMillis(): Long = ((System.nanoTime() - startedAtNanos).coerceAtLeast(0L)) / 1_000_000L

    fun elapsedLabel(): String {
        val ms = elapsedMillis()
        return if (ms < 1000L) {
            "${ms}ms"
        } else {
            val sec = ((ms + 500L) / 1000L).coerceAtLeast(1L)
            "${sec}s"
        }
    }
}

/**
 * OkHttp 4.10.0 does not implement Happy Eyeballs (fastFallback). Sorting IPv4 records ahead of
 * IPv6 avoids multi-second stalls on dual-stack networks with broken/blackholed IPv6 routes, while
 * keeping every IPv6 record as fallback so IPv6-only NAT64/DNS64 carriers continue to work.
 */
internal object Ipv4PreferredDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        return sortAddressesIpv4First(Dns.SYSTEM.lookup(hostname))
    }
}

internal fun sortAddressesIpv4First(addresses: List<InetAddress>): List<InetAddress> {
    val (ipv4, other) = addresses.partition { it is Inet4Address }
    return ipv4 + other
}

internal object PhaseTrackingEventListenerFactory : EventListener.Factory {
    override fun create(call: Call): EventListener {
        val tracker = call.request().tag(RequestPhaseTracker::class.java) ?: return EventListener.NONE
        return object : EventListener() {
            override fun dnsStart(call: Call, domainName: String) {
                tracker.updatePhase(RequestPhase.DNS)
            }

            override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) {
                tracker.recordDns(inetAddressList)
            }

            override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
                tracker.updatePhase(RequestPhase.CONNECT)
                tracker.recordAddress(inetSocketAddress.address)
            }

            override fun secureConnectStart(call: Call) {
                tracker.updatePhase(RequestPhase.TLS)
            }

            override fun connectEnd(
                call: Call,
                inetSocketAddress: InetSocketAddress,
                proxy: Proxy,
                protocol: Protocol?
            ) {
                tracker.markConnected()
            }

            override fun connectionAcquired(call: Call, connection: Connection) {
                tracker.markConnected()
                tracker.recordAddress(connection.route().socketAddress.address)
            }

            override fun secureConnectEnd(call: Call, handshake: Handshake?) {
                tracker.markConnected()
            }

            override fun requestHeadersStart(call: Call) {
                tracker.updatePhase(RequestPhase.SENDING_REQUEST)
            }

            override fun requestHeadersEnd(call: Call, request: Request) {
                if (request.body == null) {
                    tracker.updatePhase(RequestPhase.WAITING_RESPONSE)
                }
            }

            override fun requestBodyStart(call: Call) {
                tracker.updatePhase(RequestPhase.SENDING_REQUEST)
            }

            override fun requestBodyEnd(call: Call, byteCount: Long) {
                tracker.updatePhase(RequestPhase.WAITING_RESPONSE)
            }

            override fun responseHeadersStart(call: Call) {
                tracker.updatePhase(RequestPhase.WAITING_RESPONSE)
            }

            override fun responseHeadersEnd(call: Call, response: Response) {
                tracker.updatePhase(RequestPhase.READING_BODY)
            }

            override fun responseBodyStart(call: Call) {
                tracker.updatePhase(RequestPhase.READING_BODY)
            }

            override fun callEnd(call: Call) {
                tracker.updatePhase(RequestPhase.DONE)
            }
        }
    }
}

internal fun sanitizeApiKey(raw: String): String = raw.filterNot { it.isWhitespace() }

internal fun isAsciiHeaderSafe(value: String): Boolean =
    value.isNotEmpty() && value.all { it.code in 0x21..0x7E }

internal fun fallbackModelFor(primaryModel: String): String =
    if (primaryModel == GeminiModelOptions.MODEL_3_5_FLASH_LITE) {
        GeminiModelOptions.MODEL_3_6_FLASH
    } else {
        GeminiModelOptions.MODEL_3_5_FLASH_LITE
    }

/**
 * Extracts the outermost balanced JSON object from a Gemini text response, stripping optional
 * markdown code fences and ignoring braces inside quoted string literals.
 */
internal fun extractJsonObject(rawText: String): String {
    var trimmed = rawText.trim()
    if (trimmed.startsWith("```")) {
        val firstNewline = trimmed.indexOf('\n')
        if (firstNewline != -1) {
            trimmed = trimmed.substring(firstNewline + 1)
        }
        val closingFence = trimmed.lastIndexOf("```")
        if (closingFence != -1) {
            trimmed = trimmed.substring(0, closingFence)
        }
        trimmed = trimmed.trim()
    }

    val start = trimmed.indexOf('{')
    if (start == -1) return trimmed

    var depth = 0
    var inString = false
    var escaped = false
    for (i in start until trimmed.length) {
        val ch = trimmed[i]
        if (inString) {
            when {
                escaped -> escaped = false
                ch == '\\' -> escaped = true
                ch == '"' -> inString = false
            }
            continue
        }
        when (ch) {
            '"' -> inString = true
            '{' -> depth++
            '}' -> {
                depth--
                if (depth == 0) {
                    return trimmed.substring(start, i + 1)
                }
            }
        }
    }
    return trimmed
}

internal data class NetworkFailureInfo(
    val userMessage: String,
    val shortReason: String,
    val isRetryableWithFallbackModel: Boolean,
    val phase: RequestPhase
)

internal fun isTimeoutException(error: Throwable): Boolean =
    error is SocketTimeoutException || error is InterruptedIOException

internal fun classifyNetworkFailure(
    error: IOException,
    tracker: RequestPhaseTracker,
    modelId: String,
    operationLabel: String,
    connectTimeoutSec: Long,
    writeTimeoutSec: Long,
    readTimeoutSec: Long
): NetworkFailureInfo {
    val phase = tracker.currentPhase
    val elapsed = tracker.elapsedLabel()
    val familyHint = tracker.lastAddressFamily.get()?.let { " via $it" }.orEmpty()

    if (error is UnknownHostException) {
        return NetworkFailureInfo(
            userMessage = "Could not look up $GEMINI_API_HOST ($elapsed). Check your internet connection, VPN, or Private DNS/ad-blocker, or switch to On-Device Mode.",
            shortReason = "DNS lookup failed",
            isRetryableWithFallbackModel = false,
            phase = RequestPhase.DNS
        )
    }
    if (error is SSLException) {
        return NetworkFailureInfo(
            userMessage = "Secure (TLS) connection to $GEMINI_API_HOST failed after $elapsed$familyHint. Check device date/time, VPN, or firewall, or try another network.",
            shortReason = "TLS handshake failed",
            isRetryableWithFallbackModel = false,
            phase = RequestPhase.TLS
        )
    }
    if (error is ConnectException) {
        return NetworkFailureInfo(
            userMessage = "Could not connect to $GEMINI_API_HOST after $elapsed$familyHint. Your network, VPN, or firewall may be blocking Gemini — try Wi-Fi/cellular or On-Device Mode.",
            shortReason = "connection refused",
            isRetryableWithFallbackModel = false,
            phase = RequestPhase.CONNECT
        )
    }

    if (isTimeoutException(error)) {
        return when (phase) {
            RequestPhase.INITIALIZING, RequestPhase.DNS -> NetworkFailureInfo(
                userMessage = "Timed out looking up $GEMINI_API_HOST after $elapsed. Check your internet connection, VPN, or Private DNS/ad-blocker.",
                shortReason = "DNS timed out",
                isRetryableWithFallbackModel = false,
                phase = RequestPhase.DNS
            )
            RequestPhase.CONNECT -> NetworkFailureInfo(
                userMessage = "Timed out connecting to $GEMINI_API_HOST after $elapsed (limit ${connectTimeoutSec}s$familyHint). Your network, VPN, or firewall may be blocking Gemini — try switching networks or using On-Device Mode.",
                shortReason = "connection timed out",
                isRetryableWithFallbackModel = false,
                phase = RequestPhase.CONNECT
            )
            RequestPhase.TLS -> NetworkFailureInfo(
                userMessage = "Timed out during TLS handshake with $GEMINI_API_HOST after $elapsed$familyHint. A VPN, proxy, or firewall may be blocking Gemini.",
                shortReason = "TLS timed out",
                isRetryableWithFallbackModel = false,
                phase = RequestPhase.TLS
            )
            RequestPhase.SENDING_REQUEST -> NetworkFailureInfo(
                userMessage = "Timed out uploading photo(s) to Gemini after $elapsed (limit ${writeTimeoutSec}s). Try fewer photos or a faster connection.",
                shortReason = "upload timed out",
                isRetryableWithFallbackModel = false,
                phase = RequestPhase.SENDING_REQUEST
            )
            RequestPhase.WAITING_RESPONSE, RequestPhase.READING_BODY, RequestPhase.DONE -> NetworkFailureInfo(
                userMessage = "Connected to Gemini, but $modelId timed out waiting for a response after $elapsed (limit ${readTimeoutSec}s) during $operationLabel. The model may be temporarily slow or overloaded — retry, pick another model in Settings, or switch to On-Device Mode.",
                shortReason = "timed out after $elapsed",
                isRetryableWithFallbackModel = true,
                phase = phase
            )
        }
    }

    val detail = error.message?.takeIf { it.isNotBlank() } ?: "connection interrupted"
    val droppedMidResponse = error is EOFException || detail.contains("unexpected end of stream", ignoreCase = true)
    return if (phase in setOf(RequestPhase.INITIALIZING, RequestPhase.DNS, RequestPhase.CONNECT, RequestPhase.TLS)) {
        NetworkFailureInfo(
            userMessage = "Could not reach $GEMINI_API_HOST during ${phase.name.lowercase()} ($elapsed$familyHint): $detail.",
            shortReason = "connection error",
            isRetryableWithFallbackModel = false,
            phase = phase
        )
    } else {
        NetworkFailureInfo(
            userMessage = "Connection dropped while waiting on $modelId ($elapsed): $detail.",
            shortReason = "connection dropped",
            isRetryableWithFallbackModel = droppedMidResponse,
            phase = phase
        )
    }
}
