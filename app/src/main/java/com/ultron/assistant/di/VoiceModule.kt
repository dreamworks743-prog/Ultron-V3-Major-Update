package com.ultron.assistant.di

import com.ultron.assistant.data.voice.AndroidSpeaker
import com.ultron.assistant.data.voice.AndroidSpeechRecogniser
import com.ultron.assistant.domain.voice.Speaker
import com.ultron.assistant.domain.voice.SpeechRecogniser
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class VoiceModule {
    @Binds abstract fun recogniser(impl: AndroidSpeechRecogniser): SpeechRecogniser
    @Binds abstract fun speaker(impl: AndroidSpeaker): Speaker
}
