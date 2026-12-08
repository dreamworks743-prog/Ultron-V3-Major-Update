package com.ultron.assistant.di

import com.ultron.assistant.core.common.AppDispatchers
import com.ultron.assistant.core.common.ApplicationScope
import com.ultron.assistant.core.common.DefaultDispatcher
import com.ultron.assistant.core.common.IoDispatcher
import com.ultron.assistant.core.common.MainDispatcher
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CoroutinesModule {

    @Provides @IoDispatcher
    fun io(): CoroutineDispatcher = Dispatchers.IO

    @Provides @DefaultDispatcher
    fun defaultDispatcher(): CoroutineDispatcher = Dispatchers.Default

    @Provides @MainDispatcher
    fun main(): CoroutineDispatcher = Dispatchers.Main.immediate

    @Provides @Singleton
    fun dispatchers(
        @IoDispatcher io: CoroutineDispatcher,
        @DefaultDispatcher defaultDispatcher: CoroutineDispatcher,
        @MainDispatcher main: CoroutineDispatcher
    ): AppDispatchers = AppDispatchers(io, defaultDispatcher, main)

    /**
     * Process-lifetime scope for work that must outlive any screen: streaming a
     * reply after the user navigates away, flushing the outbox, cache refresh.
     * SupervisorJob so one failed child never cancels the others.
     */
    @Provides @Singleton @ApplicationScope
    fun applicationScope(@DefaultDispatcher defaultDispatcher: CoroutineDispatcher): CoroutineScope =
        CoroutineScope(SupervisorJob() + defaultDispatcher)
}
