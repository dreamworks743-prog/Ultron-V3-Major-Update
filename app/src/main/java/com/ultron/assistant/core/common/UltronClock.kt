package com.ultron.assistant.core.common

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Injected clock. Nothing in the app calls System.currentTimeMillis() directly
 * outside this file and Ids, so tests can freeze time without a global hook.
 */
interface UltronClock {
    fun nowMillis(): Long
}

@Singleton
class SystemClock @Inject constructor() : UltronClock {
    override fun nowMillis(): Long = System.currentTimeMillis()
}

class FixedClock(var fixed: Long) : UltronClock {
    override fun nowMillis(): Long = fixed
}
