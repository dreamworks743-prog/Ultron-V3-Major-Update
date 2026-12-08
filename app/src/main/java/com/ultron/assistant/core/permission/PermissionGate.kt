package com.ultron.assistant.core.permission

/**
 * The narrow question the tool pipeline asks: is this manifest permission id
 * granted right now? Kept as an interface so unit tests need no Android
 * Context.
 */
fun interface PermissionGate {
    fun isGrantedById(id: String): Boolean
}
