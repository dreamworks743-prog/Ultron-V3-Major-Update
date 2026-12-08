package com.ultron.assistant.di

import com.ultron.assistant.core.network.HttpClientFactory
import com.ultron.assistant.core.network.OllamaApi
import com.ultron.assistant.core.settings.SettingsRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides @Singleton
    fun httpClient(): HttpClient = HttpClientFactory.create()

    /**
     * The base URL is resolved per call from settings. This is what lets the
     * user change the server address and have the very next request use it.
     */
    @Provides @Singleton
    fun baseUrlProvider(settings: SettingsRepository): OllamaApi.BaseUrlProvider =
        OllamaApi.BaseUrlProvider { settings.current().ollamaBaseUrl }
}
