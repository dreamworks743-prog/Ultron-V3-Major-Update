package com.ultron.assistant.core.common

import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Qualifier

@Qualifier @Retention(AnnotationRetention.RUNTIME) annotation class IoDispatcher
@Qualifier @Retention(AnnotationRetention.RUNTIME) annotation class DefaultDispatcher
@Qualifier @Retention(AnnotationRetention.RUNTIME) annotation class MainDispatcher
@Qualifier @Retention(AnnotationRetention.RUNTIME) annotation class ApplicationScope

data class AppDispatchers(
    val io: CoroutineDispatcher,
    val defaultDispatcher: CoroutineDispatcher,
    val main: CoroutineDispatcher
)
