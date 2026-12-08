package com.ultron.assistant.domain.health

/**
 * Why Ultron cannot talk to a model right now, stated precisely.
 *
 * "Offline" as a single state is useless: the user cannot act on it. These five
 * states each map to one different action, and the UI shows that action.
 */
sealed interface ServerStatus {

    /** Never probed in this process. */
    data object Unknown : ServerStatus

    /** The device itself has no network. Nothing to do with the server. */
    data object DeviceOffline : ServerStatus

    /** Network is up, the address did not answer. */
    data class Unreachable(val url: String, val detail: String) : ServerStatus

    /** The server answered but returned something that is not Ollama. */
    data class WrongService(val url: String, val detail: String) : ServerStatus

    /** Server is healthy but has no models pulled. */
    data class NoModels(val version: String) : ServerStatus

    /** Everything is fine. */
    data class Ready(val version: String, val modelCount: Int) : ServerStatus

    val isUsable: Boolean get() = this is Ready

    val headline: String
        get() = when (this) {
            Unknown -> "Checking the server…"
            DeviceOffline -> "This device is offline"
            is Unreachable -> "Cannot reach the server"
            is WrongService -> "That address is not an Ollama server"
            is NoModels -> "No models on the server"
            is Ready -> "Connected"
        }

    val action: String?
        get() = when (this) {
            Unknown -> null
            DeviceOffline -> "Turn on Wi-Fi, then retry."
            is Unreachable ->
                "Check that Ollama is running in AntiGem Termux at $url (127.0.0.1:11434)."
            is WrongService -> "Check the address and port in Settings."
            is NoModels -> "Ollama server connected, but no locally installed model is available."
            is Ready -> null
        }
}
