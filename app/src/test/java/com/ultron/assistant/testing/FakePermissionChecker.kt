package com.ultron.assistant.testing

import com.ultron.assistant.core.permission.PermissionGate

/** Unit tests cannot use ContextCompat, so they grant permissions by id here. */
class FakePermissionChecker(
    private val granted: Set<String> = emptySet()
) : PermissionGate {
    override fun isGrantedById(id: String): Boolean = id in granted
}
