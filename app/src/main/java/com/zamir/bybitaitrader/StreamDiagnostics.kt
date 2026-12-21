package com.zamir.bybitaitrader

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil

/** Device-side rolling diagnostics. Durations use monotonic time; event lag uses an estimated
 * Bybit-server clock offset and reports the offset uncertainty separately. */
object StreamDiagnostics {
    private const val WINDOW_MS = 5 * 60_000L
    private data class Sample(val at: Long, val value: Double)
    private val lock = Any()
    private val rtt = ArrayDeque<Sample>()
    private val eventLag = ArrayDeque<Sample>()
    private val processing = ArrayDeque<Sample>()
    private val queueDelay = ArrayDeque<Sample>()
    private val messageTimes = ArrayDeque<Long>()
    private val lastPingId = AtomicLong(0L)
    private val pendingPings = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    private var received = 0L
    private var malformed = 0L
    private var reconnects = 0L
    private var disconnectStarted = 0L
    private var disconnectedMs = 0L
    private var sessionStartedAt = 0L
    private var lastReceiveAt = 0L
    private var lastRtt = -1.0
    private var serverClockOffsetMs = 0.0
    private var clockUncertaintyMs = -1.0

    fun pingSent(): Long {
        val id = lastPingId.incrementAndGet()
        val now = SystemClock.elapsedRealtimeNanos()
        pendingPings[id] = now
        pendingPings.entries.removeIf { now - it.value > 60_000_000_000L }
        return id
    }

    fun pongReceived(requestId: String?) {
        val id = requestId?.toLongOrNull()
        val started = if (id != null) pendingPings.remove(id) else {
            val first = pendingPings.entries.minByOrNull { it.value }
            first?.let { pendingPings.remove(it.key) }
        } ?: return
        val ms = (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000.0
        synchronized(lock) {
            lastRtt = ms
            add(rtt, ms)
        }
    }

    fun setServerClockOffset(offsetMs: Double, uncertaintyMs: Double) {
        synchronized(lock) {
            if (offsetMs.isFinite() && uncertaintyMs.isFinite() && uncertaintyMs >= 0.0) {
                serverClockOffsetMs = offsetMs
                clockUncertaintyMs = uncertaintyMs
                eventLag.clear()
            }
        }
    }

    fun messageReceived(exchangeTimestampMs: Long, receivedAtMs: Long) {
        synchronized(lock) {
            received++
            lastReceiveAt = receivedAtMs
            val monotonicNow = SystemClock.elapsedRealtime()
            messageTimes.addLast(monotonicNow)
            while (messageTimes.isNotEmpty() && monotonicNow - messageTimes.peekFirst() > WINDOW_MS) messageTimes.removeFirst()
            if (exchangeTimestampMs > 0L) {
                val lag = (receivedAtMs + serverClockOffsetMs - exchangeTimestampMs).toDouble()
                if (lag >= -60_000.0 && lag <= 300_000.0) add(eventLag, lag)
            }
        }
    }

    fun queueDelayFinished(receivedAtNanos: Long) {
        val ms = (SystemClock.elapsedRealtimeNanos() - receivedAtNanos) / 1_000_000.0
        synchronized(lock) { add(queueDelay, ms) }
    }

    fun processingFinished(startNanos: Long) {
        val ms = (SystemClock.elapsedRealtimeNanos() - startNanos) / 1_000_000.0
        synchronized(lock) { add(processing, ms) }
    }

    fun malformedMessage() { synchronized(lock) { malformed++ } }

    fun disconnected(nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            if (disconnectStarted == 0L) {
                disconnectStarted = nowMs
                reconnects++
            }
        }
    }

    fun connected(nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            if (sessionStartedAt == 0L) sessionStartedAt = nowMs
            if (disconnectStarted > 0L) {
                disconnectedMs += (nowMs - disconnectStarted).coerceAtLeast(0L)
                disconnectStarted = 0L
            }
        }
    }

    private fun add(queue: ArrayDeque<Sample>, value: Double) {
        val now = SystemClock.elapsedRealtime()
        queue.addLast(Sample(now, value))
        trim(queue, now)
    }

    private fun trim(queue: ArrayDeque<Sample>, now: Long) {
        while (queue.isNotEmpty() && now - queue.peekFirst().at > WINDOW_MS) queue.removeFirst()
    }

    private fun stats(queue: ArrayDeque<Sample>, now: Long): JSONObject {
        trim(queue, now)
        val values = queue.map { it.value }.sorted()
        fun percentile(p: Double): Double =
            if (values.isEmpty()) -1.0 else values[(ceil(p * values.size).toInt() - 1).coerceIn(0, values.lastIndex)]
        return JSONObject()
            .put("count", values.size)
            .put("avg", if (values.isEmpty()) -1.0 else values.average())
            .put("p95", percentile(0.95))
            .put("max", values.lastOrNull() ?: -1.0)
    }

    fun snapshot(connected: Boolean, nowMs: Long = System.currentTimeMillis()): JSONObject = synchronized(lock) {
        val now = SystemClock.elapsedRealtime()
        while (messageTimes.isNotEmpty() && now - messageTimes.peekFirst() > WINDOW_MS) messageTimes.removeFirst()
        val down = disconnectedMs + if (disconnectStarted > 0L) (nowMs - disconnectStarted).coerceAtLeast(0L) else 0L
        val elapsed = if (sessionStartedAt > 0L) (nowMs - sessionStartedAt).coerceAtLeast(1L) else 0L
        val uptimePct = if (elapsed > 0L) (100.0 * (1.0 - down.toDouble() / elapsed)).coerceIn(0.0, 100.0) else -1.0
        JSONObject()
            .put("connected", connected)
            .put("snapshotAtMs", nowMs)
            .put("lastMessageAgeMs", if (lastReceiveAt > 0L) (nowMs - lastReceiveAt).coerceAtLeast(0L) else -1L)
            .put("messages", received)
            .put("messagesPerSecond", if (messageTimes.size >= 2) messageTimes.size * 1000.0 / (messageTimes.peekLast() - messageTimes.peekFirst()).coerceAtLeast(1L) else 0.0)
            .put("malformed", malformed)
            .put("reconnects", reconnects)
            .put("disconnectSeconds", down / 1000.0)
            .put("uptimePercent", uptimePct)
            .put("lastRttMs", lastRtt)
            .put("serverClockOffsetMs", serverClockOffsetMs)
            .put("clockUncertaintyMs", clockUncertaintyMs)
            .put("clockSynced", clockUncertaintyMs >= 0.0)
            .put("rtt", stats(rtt, now))
            .put("eventLagApprox", stats(eventLag, now))
            .put("queueDelay", stats(queueDelay, now))
            .put("processing", stats(processing, now))
            .put("windowSeconds", WINDOW_MS / 1000)
    }

    fun persist(context: Context, connected: Boolean) {
        context.applicationContext.getSharedPreferences("paper", Context.MODE_PRIVATE).edit()
            .putString("streamDiagnostics", snapshot(connected).toString()).apply()
    }
}
