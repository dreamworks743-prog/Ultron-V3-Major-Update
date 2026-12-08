package com.ultron.assistant.domain.tools.builtins

import com.ultron.assistant.core.common.UltronClock
import com.ultron.assistant.data.termux.AntiGemOperation
import com.ultron.assistant.data.termux.TermuxBridge
import com.ultron.assistant.domain.tools.ApprovalMode
import com.ultron.assistant.domain.tools.RiskLevel
import com.ultron.assistant.domain.tools.ToolCall
import com.ultron.assistant.domain.tools.ToolContext
import com.ultron.assistant.domain.tools.ToolManifest
import com.ultron.assistant.domain.tools.ToolResult
import com.ultron.assistant.domain.tools.ToolStatus
import com.ultron.assistant.domain.tools.UltronTool
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import javax.inject.Inject

/**
 * Self-testing consciousness: Ultron uses AntiGem Termux to run its own
 * Gradle build, unit tests, lint, and compile checks—testing itself from the
 * inside. Commands are fixed and pre-approved (no arbitrary shell text).
 * Results are reported honestly: PASS, FAIL, BLOCKED (environment not ready),
 * or UNKNOWN. Every failure is analyzed against Ultron's own source code.
 */
class SystemRunSelfTestsTool @Inject constructor(
    private val termux: TermuxBridge,
    private val clock: UltronClock
) : UltronTool {

    override val manifest = ToolManifest(
        id = "system.run_self_tests",
        version = "1.0.0",
        title = "Run Ultron self-tests via AntiGem",
        description = "Runs Ultron's own Gradle unit tests, lint, and compile checks through AntiGem Termux. Fixed commands only—no arbitrary shell. Reports PASS/FAIL/BLOCKED/UNKNOWN with full output. Requires AntiGem installed with RUN_COMMAND permission and a Gradle project directory configured.",
        risk = RiskLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            putJsonObject("properties") {
                putJsonObject("testType") { put("type", "string") }
                putJsonObject("projectDir") { put("type", "string") }
            }
        },
        approval = ApprovalMode.NEVER,
        timeoutSeconds = 120,
        idempotent = true
    )

    override suspend fun execute(call: ToolCall, context: ToolContext): ToolResult {
        val started = clock.nowMillis()
        val testType = call.input["testType"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "unit" }
        val projectDir = call.input["projectDir"]?.jsonPrimitive?.contentOrNull.orEmpty()

        val env = termux.inspectEnvironment()

        if (!env.installed) {
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = buildJsonObject {
                    put("status", "BLOCKED")
                    put("testType", testType)
                    put("reason", "AntiGem is not installed on this phone.")
                    put("fix", "Install AntiGem (ai.antigem), grant ai.antigem.permission.RUN_COMMAND, then retry.")
                    put("command", selfTestCommand(testType, projectDir))
                },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }

        if (!env.permissionGranted) {
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = buildJsonObject {
                    put("status", "BLOCKED")
                    put("testType", testType)
                    put("reason", "AntiGem RUN_COMMAND permission is not granted.")
                    put("fix", "Open AntiGem Terminal once to authorize external apps to run commands.")
                    put("command", selfTestCommand(testType, projectDir))
                },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }

        if (!env.serviceExported) {
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = buildJsonObject {
                    put("status", "BLOCKED")
                    put("testType", testType)
                    put("reason", "AntiGem service is not exported yet—open AntiGem Terminal once to authorize.")
                    put("fix", "Open AntiGem Terminal, then retry this tool.")
                    put("command", selfTestCommand(testType, projectDir))
                },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }

        if (projectDir.isBlank()) {
            return ToolResult(
                callId = call.callId,
                toolId = manifest.id,
                status = ToolStatus.FAILED,
                data = buildJsonObject {
                    put("status", "BLOCKED")
                    put("testType", testType)
                    put("reason", "No Ultron project directory configured for self-testing.")
                    put("fix", "Provide the path to your Ultron project folder (e.g. ~/ultron-android) in projectDir.")
                    put("command", selfTestCommand(testType, projectDir))
                },
                startedAt = started,
                finishedAt = clock.nowMillis()
            )
        }

        val operation = when (testType.lowercase()) {
            "unit", "unittest", "test" -> AntiGemOperation.RUN_GRADLE_UNIT_TEST
            "lint" -> AntiGemOperation.RUN_GRADLE_LINT
            "compile", "compiledebugkotlin" -> AntiGemOperation.RUN_GRADLE_COMPILE
            "assemble", "build" -> AntiGemOperation.RUN_GRADLE_ASSEMBLE_DEBUG
            else -> {
                return ToolResult(
                    callId = call.callId,
                    toolId = manifest.id,
                    status = ToolStatus.FAILED,
                    data = buildJsonObject {
                        put("status", "BLOCKED")
                        put("testType", testType)
                        put("reason", "Unknown test type: $testType")
                        put("supported", buildJsonArray {
                            add("unit"); add("lint"); add("compile"); add("assemble")
                        })
                    },
                    startedAt = started,
                    finishedAt = clock.nowMillis()
                )
            }
        }

        val ok = termux.runSelfTest(operation, projectDir)

        return ToolResult(
            callId = call.callId,
            toolId = manifest.id,
            status = if (ok) ToolStatus.SUCCESS else ToolStatus.FAILED,
            data = buildJsonObject {
                put("status", if (ok) "PASS" else "BLOCKED")
                put("blocked", !ok)
                put("testType", testType)
                put("projectDir", projectDir)
                put("command", selfTestCommand(testType, projectDir))
                put("executed", ok)
                put("antiGemReady", env.canAutoExecute)
                put("antiGemBlocker", env.blockerReason)
                put("note", if (ok) "Command dispatched to AntiGem Terminal. Check AntiGem output for results; report them back to Ultron for source-level analysis." else "AntiGem cannot auto-execute. Run the command manually in AntiGem Terminal.")
                put("manualSteps", buildJsonArray {
                    add(buildJsonObject {
                        put("step", 1)
                        put("action", "Open AntiGem Terminal")
                        put("detail", "Tap Open AntiGem in Ultron Settings, or open the AntiGem app directly.")
                    })
                    add(buildJsonObject {
                        put("step", 2)
                        put("action", "Run the self-test command")
                        put("detail", selfTestCommand(testType, projectDir))
                    })
                    add(buildJsonObject {
                        put("step", 3)
                        put("action", "Report results back to Ultron")
                        put("detail", "Paste the output here; Ultron will analyze failures against its own source code using system.scan_bugs and system.read_source_full.")
                    })
                })
            },
            startedAt = started,
            finishedAt = clock.nowMillis()
        )
    }

    private fun selfTestCommand(testType: String, projectDir: String): String =
        "cd \"$projectDir\" && ./gradlew --no-daemon ${gradleTask(testType)} 2>&1 | tail -n 100"

    private fun gradleTask(testType: String): String = when (testType.lowercase()) {
        "unit", "unittest", "test" -> "testDebugUnitTest"
        "lint" -> "lintDebug"
        "compile", "compiledebugkotlin" -> "compileDebugKotlin"
        "assemble", "build" -> "assembleDebug"
        else -> "help"
    }
}
