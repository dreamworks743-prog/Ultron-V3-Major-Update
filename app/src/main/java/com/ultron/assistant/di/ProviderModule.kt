package com.ultron.assistant.di

import com.ultron.assistant.data.provider.CompositeModelAdapter
import com.ultron.assistant.domain.provider.ModelAdapter
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Callers inject [ModelAdapter] and never learn which backend answered. The
 * composite fronts Ollama, Gemini and NVIDIA; each of those is injectable by
 * its own class for the pieces that need one specific backend (the Termux
 * setup talks to Ollama directly).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class ProviderModule {
    @Binds
    abstract fun modelAdapter(impl: CompositeModelAdapter): ModelAdapter
}
