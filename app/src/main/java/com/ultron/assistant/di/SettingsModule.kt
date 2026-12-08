package com.ultron.assistant.di

import com.ultron.assistant.core.settings.DataStoreSettingsRepository
import com.ultron.assistant.core.settings.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class SettingsModule {
    @Binds
    abstract fun settings(impl: DataStoreSettingsRepository): SettingsRepository
}
