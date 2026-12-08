package com.ultron.assistant.domain.tools.builtins

import android.content.Context
import android.os.Environment
import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolError
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Canonicalized sandbox for every file tool.
 *
 * Two roots are allowed: the app's private `filesDir/workspace`, always, and
 * the public Downloads folder only when the user has switched on the file
 * manager. Every requested path is resolved and canonicalized and must sit
 * inside one root, which blocks `../` traversal and symlink escapes.
 */
@Singleton
class StorageSandbox @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository
) {
    val workspace: File get() = File(context.filesDir, "workspace").apply { mkdirs() }

    suspend fun roots(): List<File> {
        val list = mutableListOf(workspace)
        if (settings.current().fileManagerEnabled) {
            @Suppress("DEPRECATION")
            list.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
        }
        return list
    }

    suspend fun resolve(input: String): File? {
        if (input.isBlank()) return null
        val candidate = runCatching {
            val file = File(input)
            if (file.isAbsolute) file else File(workspace, input)
        }.getOrNull() ?: return null
        val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        val allowed = roots().mapNotNull { runCatching { it.canonicalFile }.getOrNull() }
        return canonical.takeIf { c ->
            allowed.any { root -> c == root || c.path.startsWith(root.path + File.separator) }
        }
    }

    suspend fun displayRoots(): String = roots().joinToString(", ") { it.absolutePath }
}

private fun schema(properties: Map<String, String>, required: List<String>): JsonObject = buildJsonObject {
    put("type", "object")
    put("additionalProperties", false)
    putJsonObject("properties") {
        properties.forEach { (name, type) -> putJsonObject(name) { put("type", type) } }
    }
    put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
}

private fun str(call: ToolCall, key: String): String =
    (call.input[key] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()

private fun fail(call: ToolCall, id: String, started: Long, code: String, message: String) = ToolResult(
    callId = call.callId,
    toolId = id,
    status = ToolStatus.FAILED,
    data = JsonObject(emptyMap()),
    error = ToolError(code, message, "execute"),
    startedAt = started,
    finishedAt = started
)

private fun ok(call: ToolCall, id: String, started: Long, clock: UltronClock, evidence: JsonObject = JsonObject(emptyMap()), data: JsonObject) =
    ToolResult(
        callId = call.callId,
        toolId = id,
        status = ToolStatus.SUCCESS,
        data = data,
        evidence = evidence,
        startedAt = started,
        finishedAt = clock.nowMillis()
    )

class ListFilesTool @Inject constructor(
    private val sandbox: StorageSandbox,
    private val clock: UltronClock
) : UltronTool {
    override val manifest = ToolManifest(
        id = "storage.list_files",
        version = "1.0.0",
        title = "List files",
        description = "Lists files and folders inside Ultron's sandbox (workspace and, when enabled, Downloads).",
        risk = RiskLevel.READ_ONLY,
        inputSchema = schema(mapOf("path" to "string"), emptyList()),
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 20,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val dir = sandbox.resolve(str(call, "path").ifBlank { sandbox.workspace.absolutePath })
            ?: return fail(call, manifest.id, started, "storage.outside_sandbox", "Path is outside the allowed roots: ${sandbox.displayRoots()}")
        if (!dir.exists()) return fail(call, manifest.id, started, "storage.not_found", "No such path: ${dir.absolutePath}")
        val entries = (dir.listFiles() ?: emptyArray()).sortedBy { it.name }.map {
            buildJsonObject {
                put("name", it.name)
                put("path", it.absolutePath)
                put("directory", it.isDirectory)
                put("size", if (it.isFile) it.length() else 0L)
            }
        }
        return ok(call, manifest.id, started, clock, data = buildJsonObject {
            put("path", dir.absolutePath)
            put("entries", JsonArray(entries))
        })
    }
}

class ReadFileTool @Inject constructor(
    private val sandbox: StorageSandbox,
    private val clock: UltronClock
) : UltronTool {
    override val manifest = ToolManifest(
        id = "storage.read_file",
        version = "1.0.0",
        title = "Read a file",
        description = "Reads a UTF-8 text file inside the sandbox, up to 64 KB.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = schema(mapOf("path" to "string"), listOf("path")),
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 20,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val file = sandbox.resolve(str(call, "path"))
            ?: return fail(call, manifest.id, started, "storage.outside_sandbox", "Path is outside the allowed roots")
        if (!file.isFile) return fail(call, manifest.id, started, "storage.not_found", "Not a file: ${file.absolutePath}")
        if (file.length() > MAX_BYTES) return fail(call, manifest.id, started, "storage.too_large", "File is larger than 64 KB")
        val text = runCatching { file.readText() }.getOrElse {
            return fail(call, manifest.id, started, "storage.read_failed", it.message ?: "Read failed")
        }
        return ok(call, manifest.id, started, clock, data = buildJsonObject {
            put("path", file.absolutePath)
            put("content", text)
            put("bytes", file.length())
        })
    }

    companion object { private const val MAX_BYTES = 64 * 1024 }
}

class WriteFileTool @Inject constructor(
    private val sandbox: StorageSandbox,
    private val clock: UltronClock
) : UltronTool {
    override val manifest = ToolManifest(
        id = "storage.write_file",
        version = "1.0.0",
        title = "Write a file",
        description = "Writes or overwrites a UTF-8 text file inside the sandbox.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = schema(mapOf("path" to "string", "content" to "string"), listOf("path", "content")),
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 20,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val file = sandbox.resolve(str(call, "path"))
            ?: return fail(call, manifest.id, started, "storage.outside_sandbox", "Path is outside the allowed roots")
        file.parentFile?.mkdirs()
        val content = (call.input["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        runCatching { file.writeText(content) }.onFailure {
            return fail(call, manifest.id, started, "storage.write_failed", it.message ?: "Write failed")
        }
        return ok(call, manifest.id, started, clock,
            evidence = buildJsonObject { put("path", file.absolutePath); put("bytes", file.length()) },
            data = buildJsonObject { put("path", file.absolutePath); put("bytes", file.length()) })
    }
}

class CreateFolderTool @Inject constructor(
    private val sandbox: StorageSandbox,
    private val clock: UltronClock
) : UltronTool {
    override val manifest = ToolManifest(
        id = "storage.create_folder",
        version = "1.0.0",
        title = "Create a folder",
        description = "Creates a directory (and parents) inside the sandbox.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = schema(mapOf("path" to "string"), listOf("path")),
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 15,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val dir = sandbox.resolve(str(call, "path"))
            ?: return fail(call, manifest.id, started, "storage.outside_sandbox", "Path is outside the allowed roots")
        val created = dir.mkdirs() || dir.isDirectory
        if (!created) return fail(call, manifest.id, started, "storage.mkdir_failed", "Could not create ${dir.absolutePath}")
        return ok(call, manifest.id, started, clock, data = buildJsonObject { put("path", dir.absolutePath) })
    }
}

class MoveFileTool @Inject constructor(
    private val sandbox: StorageSandbox,
    private val clock: UltronClock
) : UltronTool {
    override val manifest = ToolManifest(
        id = "storage.move_file",
        version = "1.0.0",
        title = "Move a file",
        description = "Moves or renames a file or folder within the sandbox.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = schema(mapOf("from" to "string", "to" to "string"), listOf("from", "to")),
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 30,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val from = sandbox.resolve(str(call, "from"))
            ?: return fail(call, manifest.id, started, "storage.outside_sandbox", "Source is outside the allowed roots")
        val to = sandbox.resolve(str(call, "to"))
            ?: return fail(call, manifest.id, started, "storage.outside_sandbox", "Destination is outside the allowed roots")
        if (!from.exists()) return fail(call, manifest.id, started, "storage.not_found", "Source does not exist")
        to.parentFile?.mkdirs()
        if (!from.renameTo(to)) return fail(call, manifest.id, started, "storage.move_failed", "Could not move to ${to.absolutePath}")
        return ok(call, manifest.id, started, clock, data = buildJsonObject {
            put("from", from.absolutePath)
            put("to", to.absolutePath)
        })
    }
}

class BatchMoveFilesTool @Inject constructor(
    private val sandbox: StorageSandbox,
    private val clock: UltronClock
) : UltronTool {
    override val manifest = ToolManifest(
        id = "storage.batch_move_files",
        version = "1.0.0",
        title = "Batch move files",
        description = "Moves several files into one destination folder inside the sandbox.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("destination") { put("type", "string") }
                putJsonObject("files") {
                    put("type", "array")
                    putJsonObject("items") { put("type", "string") }
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("destination")); add(JsonPrimitive("files")) })
        },
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 60,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val destination = sandbox.resolve(str(call, "destination"))
            ?: return fail(call, manifest.id, started, "storage.outside_sandbox", "Destination is outside the allowed roots")
        destination.mkdirs()
        val files = (call.input["files"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
        val moved = mutableListOf<String>()
        val failed = mutableListOf<String>()
        files.forEach { raw ->
            val src = sandbox.resolve(raw)
            if (src == null || !src.exists()) {
                failed.add(raw)
                return@forEach
            }
            val target = File(destination, src.name)
            if (src.renameTo(target)) moved.add(target.absolutePath) else failed.add(raw)
        }
        return ok(call, manifest.id, started, clock, data = buildJsonObject {
            put("moved", JsonArray(moved.map { JsonPrimitive(it) }))
            put("failed", JsonArray(failed.map { JsonPrimitive(it) }))
        })
    }
}

class SearchFilesTool @Inject constructor(
    private val sandbox: StorageSandbox,
    private val clock: UltronClock
) : UltronTool {
    override val manifest = ToolManifest(
        id = "storage.search_files",
        version = "1.0.0",
        title = "Search files",
        description = "Recursively finds files whose name contains a query, inside the sandbox.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = schema(mapOf("query" to "string", "path" to "string"), listOf("query")),
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 30,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val root = sandbox.resolve(str(call, "path").ifBlank { sandbox.workspace.absolutePath })
            ?: return fail(call, manifest.id, started, "storage.outside_sandbox", "Path is outside the allowed roots")
        val query = str(call, "query").lowercase()
        if (query.isBlank()) return fail(call, manifest.id, started, "storage.empty_query", "query is empty")
        val matches = mutableListOf<JsonObject>()
        runCatching {
            root.walkTopDown().maxDepth(6).forEach { file ->
                if (matches.size >= 100) return@forEach
                if (file.name.lowercase().contains(query)) {
                    matches.add(buildJsonObject {
                        put("name", file.name)
                        put("path", file.absolutePath)
                        put("directory", file.isDirectory)
                    })
                }
            }
        }
        return ok(call, manifest.id, started, clock, data = buildJsonObject {
            put("matches", JsonArray(matches))
        })
    }
}

class OrganizeDirectoryTool @Inject constructor(
    private val sandbox: StorageSandbox,
    private val clock: UltronClock
) : UltronTool {
    override val manifest = ToolManifest(
        id = "storage.organize_directory",
        version = "1.0.0",
        title = "Organize a directory",
        description = "Sorts files into Images, Documents, Videos, Audio, Archives and APKs subfolders by extension.",
        risk = RiskLevel.REVERSIBLE_WRITE,
        inputSchema = schema(mapOf("path" to "string"), listOf("path")),
        approval = ApprovalMode.ONCE_PER_CONVERSATION,
        timeoutSeconds = 120,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val dir = sandbox.resolve(str(call, "path"))
            ?: return fail(call, manifest.id, started, "storage.outside_sandbox", "Path is outside the allowed roots")
        if (!dir.isDirectory) return fail(call, manifest.id, started, "storage.not_found", "Not a directory")
        val moved = mutableListOf<String>()
        dir.listFiles()?.filter { it.isFile }?.forEach { file ->
            val category = categoryOf(file.extension.lowercase())
            val targetDir = File(dir, category).apply { mkdirs() }
            if (file.renameTo(File(targetDir, file.name))) moved.add("$category/${file.name}")
        }
        return ok(call, manifest.id, started, clock, data = buildJsonObject {
            put("directory", dir.absolutePath)
            put("moved", JsonArray(moved.map { JsonPrimitive(it) }))
        })
    }

    private fun categoryOf(ext: String): String = when (ext) {
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic" -> "Images"
        "pdf", "doc", "docx", "txt", "md", "rtf", "odt", "epub" -> "Documents"
        "mp4", "mkv", "mov", "avi", "webm", "3gp" -> "Videos"
        "mp3", "wav", "ogg", "flac", "m4a", "aac" -> "Audio"
        "zip", "rar", "7z", "tar", "gz", "bz2" -> "Archives"
        "apk", "xapk", "apks" -> "APKs"
        else -> "Other"
    }
}

class DeleteFileTool @Inject constructor(
    private val sandbox: StorageSandbox,
    private val clock: UltronClock
) : UltronTool {
    override val manifest = ToolManifest(
        id = "storage.delete_file",
        version = "1.0.0",
        title = "Delete a file",
        description = "Deletes a file or empty folder inside the sandbox. Irreversible.",
        risk = RiskLevel.DESTRUCTIVE,
        inputSchema = schema(mapOf("path" to "string"), listOf("path")),
        approval = ApprovalMode.ALWAYS,
        timeoutSeconds = 20,
        idempotent = false
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val file = sandbox.resolve(str(call, "path"))
            ?: return fail(call, manifest.id, started, "storage.outside_sandbox", "Path is outside the allowed roots")
        if (!file.exists()) return fail(call, manifest.id, started, "storage.not_found", "No such path")
        if (context.dryRun) {
            return ok(call, manifest.id, started, clock, data = buildJsonObject {
                put("dry_run", true)
                put("would_delete", file.absolutePath)
            })
        }
        val deleted = file.deleteRecursively()
        if (!deleted) return fail(call, manifest.id, started, "storage.delete_failed", "Could not delete ${file.absolutePath}")
        return ok(call, manifest.id, started, clock,
            evidence = buildJsonObject { put("deleted", file.absolutePath) },
            data = buildJsonObject { put("deleted", file.absolutePath) })
    }
}

class ExtractTextTool @Inject constructor(
    private val sandbox: StorageSandbox,
    private val clock: UltronClock
) : UltronTool {
    override val manifest = ToolManifest(
        id = "document.extract_text",
        version = "1.0.0",
        title = "Extract text",
        description = "Extracts readable text from a plain-text, Markdown, CSV or JSON file inside the sandbox.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = schema(mapOf("path" to "string"), listOf("path")),
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 30,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val file = sandbox.resolve(str(call, "path"))
            ?: return fail(call, manifest.id, started, "storage.outside_sandbox", "Path is outside the allowed roots")
        if (!file.isFile) return fail(call, manifest.id, started, "storage.not_found", "Not a file")
        val ext = file.extension.lowercase()
        if (ext !in setOf("txt", "md", "csv", "json", "log", "kt", "xml", "html", "htm")) {
            return fail(call, manifest.id, started, "document.unsupported", "Unsupported text format: .$ext")
        }
        val text = runCatching { file.readText().take(200_000) }.getOrElse {
            return fail(call, manifest.id, started, "document.read_failed", it.message ?: "Read failed")
        }
        return ok(call, manifest.id, started, clock, data = buildJsonObject {
            put("path", file.absolutePath)
            put("text", text)
        })
    }
}
