package com.ultron.assistant.core.common

import java.security.SecureRandom

/**
 * Identifier generation.
 *
 * Ids are time-ordered so that database indexes stay dense and a plain string
 * sort equals chronological order. Format: 13 hex chars of epoch millis,
 * then 14 hex chars of randomness, then an optional prefix for readability
 * in logs. Collisions are not a practical concern on a single device.
 */
object Ids {
    private val random = SecureRandom()

    fun generate(prefix: String? = null): String {
        val millis = System.currentTimeMillis()
        val bytes = ByteArray(7)
        random.nextBytes(bytes)
        val rand = bytes.joinToString("") { "%02x".format(it) }
        val body = "%013x".format(millis) + rand
        return if (prefix == null) body else "${prefix}_$body"
    }

    /** Reads as a prefix in logs, e.g. att_18f... */
    fun prefixed(prefix: String): String = generate(prefix)

    fun conversation(): String = generate("cnv")
    fun message(): String = generate("msg")
    fun run(): String = generate("run")
    fun outbox(): String = generate("obx")
    fun idempotencyKey(): String = generate("idm")
}
