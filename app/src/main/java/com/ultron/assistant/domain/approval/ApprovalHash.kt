package com.ultron.assistant.domain.approval

import com.ultron.assistant.core.common.CanonicalJson
import com.ultron.assistant.domain.tools.ToolCall
import java.security.MessageDigest

/**
 * Binds an approval to the exact action the user saw. The hash covers the tool
 * id, its version and the canonical JSON of the input. If the model later
 * proposes the same tool with one changed argument, the hash differs and the
 * old approval does not apply: you cannot approve "fetch example.com" and have
 * it execute "fetch evil.com".
 */
object ApprovalHash {

    fun of(toolId: String, toolVersion: String, input: kotlinx.serialization.json.JsonObject): String {
        val canonical = CanonicalJson.encode(input)
        val payload = "$toolId\u0000$toolVersion\u0000$canonical"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun of(call: ToolCall, toolVersion: String): String =
        of(call.toolId, toolVersion, call.input)
}
