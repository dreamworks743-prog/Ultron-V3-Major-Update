// di/PermissionModule.kt
package com.ultron.assistant.di

import com.ultron.assistant.core.permission.PermissionChecker
import com.ultron.assistant.core.permission.PermissionGate
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class PermissionModule {
    @Binds abstract fun permissionGate(checker: PermissionChecker): PermissionGate
}
