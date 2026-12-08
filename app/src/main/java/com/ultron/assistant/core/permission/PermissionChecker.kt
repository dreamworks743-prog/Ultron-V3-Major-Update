package com.ultron.assistant.core.permission

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single source of truth for "is this granted right now". It is queried at
 * the moment of use, never cached, because the user can revoke a permission
 * from system settings while Ultron is running.
 */
@Singleton
class PermissionChecker @Inject constructor(
    @ApplicationContext private val context: Context
) : PermissionGate {
    fun isGranted(permission: UltronPermission): Boolean {
        // POST_NOTIFICATIONS does not exist below API 33; treat it as granted.
        if (permission == UltronPermission.NOTIFICATIONS &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        ) {
            return true
        }

        return ContextCompat.checkSelfPermission(
            context,
            permission.androidPermission
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Resolves a tool manifest permission id. An unknown id is NOT granted:
     * a manifest that names a permission Ultron does not model must fail
     * closed, not open.
     */
    override fun isGrantedById(id: String): Boolean =
        UltronPermission.byId(id)?.let(::isGranted) ?: false
}
