package com.ultron.assistant.core.common

/**
 * A deliberately small result type. Kotlin's built-in Result is not used because
 * it boxes on every map and cannot carry a typed error without erasure games.
 */
sealed interface UltronResult<out T> {
    data class Ok<T>(val value: T) : UltronResult<T>
    data class Err(val error: UltronError) : UltronResult<Nothing>

    val isOk: Boolean get() = this is Ok

    fun getOrNull(): T? = (this as? Ok)?.value

    fun errorOrNull(): UltronError? = (this as? Err)?.error
}

inline fun <T, R> UltronResult<T>.map(transform: (T) -> R): UltronResult<R> = when (this) {
    is UltronResult.Ok -> UltronResult.Ok(transform(value))
    is UltronResult.Err -> this
}

inline fun <T, R> UltronResult<T>.flatMap(
    transform: (T) -> UltronResult<R>
): UltronResult<R> = when (this) {
    is UltronResult.Ok -> transform(value)
    is UltronResult.Err -> this
}

inline fun <T> UltronResult<T>.onOk(action: (T) -> Unit): UltronResult<T> {
    if (this is UltronResult.Ok) action(value)
    return this
}

inline fun <T> UltronResult<T>.onErr(action: (UltronError) -> Unit): UltronResult<T> {
    if (this is UltronResult.Err) action(error)
    return this
}

fun <T> T.ok(): UltronResult<T> = UltronResult.Ok(this)
fun UltronError.err(): UltronResult<Nothing> = UltronResult.Err(this)

/**
 * Runs [block], converting anything thrown into a typed error.
 * CancellationException is rethrown: coroutine cancellation must never be
 * swallowed into a result, or structured concurrency silently breaks.
 */
inline fun <T> runCatchingUltron(
    mapper: (Throwable) -> UltronError = ::defaultErrorMapper,
    block: () -> T
): UltronResult<T> = try {
    UltronResult.Ok(block())
} catch (c: kotlinx.coroutines.CancellationException) {
    throw c
} catch (t: Throwable) {
    UltronResult.Err(mapper(t))
}

fun defaultErrorMapper(t: Throwable): UltronError = when (t) {
    is UltronError -> t
    is java.net.UnknownHostException ->
        UltronError.Unreachable("Host not found", t)
    is java.net.ConnectException ->
        UltronError.Unreachable("Connection refused", t)
    is java.net.SocketTimeoutException ->
        UltronError.Timeout("Socket timed out", UltronError.Timeout.Phase.IDLE, t)
    is kotlinx.serialization.SerializationException ->
        UltronError.ProviderContract("Unexpected response shape: ${t.message}", t)
    else -> UltronError.Internal(t.message ?: t::class.java.simpleName, t)
}
