package com.ultron.assistant.core.network

import kotlinx.serialization.json.Json

/**
 * One Json instance for the whole app.
 *
 * ignoreUnknownKeys is on because Ollama adds fields between releases and an
 * unknown field must never break a reply. explicitNulls is off so optional
 * request fields are omitted rather than sent as null, which some runtimes
 * reject.
 */
val UltronJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    isLenient = false
    coerceInputValues = true
    prettyPrint = false
}

/** Strict parser used where a contract violation must be loud, e.g. tool args. */
val StrictJson: Json = Json {
    ignoreUnknownKeys = false
    isLenient = false
    coerceInputValues = false
    explicitNulls = true
}
