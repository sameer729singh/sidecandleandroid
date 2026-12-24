package com.sidecandle.app.broker

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * OrderManager — generates deterministic Side Candle order IDs and enforces
 * duplicate-order idempotency protection.
 */
class OrderManager {

    private val sequence = AtomicLong(System.currentTimeMillis() % 900_000L + 100_000L)
    private val seenIdempotencyKeys = ConcurrentHashMap<String, Long>()

    fun nextOrderId(prefix: String = "SC"): String = "$prefix-${sequence.incrementAndGet()}"

    fun isDuplicate(idempotencyKey: String): Boolean {
        if (idempotencyKey.isBlank()) return false
        return seenIdempotencyKeys.containsKey(idempotencyKey)
    }

    fun registerIdempotencyKey(idempotencyKey: String): Boolean {
        if (idempotencyKey.isBlank()) return true
        return seenIdempotencyKeys.putIfAbsent(idempotencyKey, System.currentTimeMillis()) == null
    }
}
