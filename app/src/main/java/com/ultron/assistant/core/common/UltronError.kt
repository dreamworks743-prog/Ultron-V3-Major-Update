package com.ultron.assistant.core.common

/**
 * The complete failure taxonomy for the app. Every failure anywhere resolves to
 * exactly one of these classes. The class decides three things that must never
 * be decided ad hoc at a call site:
 *
 *  - whether a retry is allowed,
 *  - what the user is told,
 *  - which metric bucket it lands in.
 *
 * [retryable] is about the *transport*, not about the user's intent. A model
 * that produced invalid JSON twice is not retryable even though the socket was
 * fine.
 */
sealed class UltronError(
    val code: String,
    val retryable: Boolean,
    override val message: String,
    override val cause: Throwable? = null
) : Throwable(message, cause) {

    /** Network reachable but the server is unhappy in a way that usually passes. */
    class TransientProvider(
        message: String,
        val httpStatus: Int? = null,
        cause: Throwable? = null
    ) : UltronError("transient_provider", true, message, cause)

    /** No route to the server at all: wrong address, server down, Wi-Fi off. */
    class Unreachable(
        message: String,
        cause: Throwable? = null
    ) : UltronError("unreachable", true, message, cause)

    /** Server answered, but not in the shape the contract promises. */
    class ProviderContract(
        message: String,
        cause: Throwable? = null
    ) : UltronError("provider_contract", true, message, cause)

    /** The stream stalled: no first token, or no chunk for too long. */
    class Timeout(
        message: String,
        val phase: Phase,
        cause: Throwable? = null
    ) : UltronError("timeout", true, message, cause) {
        enum class Phase { CONNECT, FIRST_TOKEN, IDLE, TOTAL }
    }

    /** The model misbehaved: unparseable tool arguments, schema violation, loop. */
    class ModelBehaviour(
        message: String,
        val detail: String? = null
    ) : UltronError("model_behaviour", false, message)

    /** Input did not satisfy a schema or an enum. A bug or a hallucination. */
    class Validation(
        message: String,
        val field: String? = null
    ) : UltronError("validation", false, message)

    /** Permission missing, grant revoked, approval expired. */
    class Authorisation(
        message: String
    ) : UltronError("authorisation", false, message)

    /** A run hit one of its ceilings. */
    class Budget(
        message: String,
        val dimension: Dimension
    ) : UltronError("budget", false, message) {
        enum class Dimension { MODEL_CALLS, TOOL_CALLS, TOKENS, WALL_CLOCK }
    }

    /** A device capability refused: no mic permission, exact alarms disallowed. */
    class Device(
        message: String,
        val remediation: String? = null
    ) : UltronError("device", false, message)

    /** The user stopped it. Not a failure, but it travels the same channel. */
    class Cancelled(
        message: String = "Cancelled"
    ) : UltronError("cancelled", false, message)

    /** An invariant broke. Always a bug; never shown verbatim to the user. */
    class Internal(
        message: String,
        cause: Throwable? = null
    ) : UltronError("internal", false, message, cause)
}
