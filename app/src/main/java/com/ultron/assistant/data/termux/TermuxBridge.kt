package com.ultron.assistant.data.termux

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Only fixed, pre-approved infrastructure operations may cross into AntiGem.
 * Arbitrary user text or shell interpolation is intentionally impossible.
 */
enum class AntiGemOperation {
    PREPARE_AND_START_OLLAMA,
    STOP_OLLAMA,
    RUN_GRADLE_UNIT_TEST,
    RUN_GRADLE_LINT,
    RUN_GRADLE_COMPILE,
    RUN_GRADLE_ASSEMBLE_DEBUG
}

data class AntiGemEnvironment(
    val installed: Boolean,
    val versionName: String?,
    val versionCode: Long,
    val supportedAbis: List<String>,
    val isArm64: Boolean,
    val permissionGranted: Boolean,
    val serviceExported: Boolean,
    val canAutoExecute: Boolean,
    val blockerReason: String?
)

/**
 * Bridge to AntiGem's built-in Termux environment (`ai.antigem`).
 *
 * Inspects package identity, CPU architecture, service export state, and permission
 * grants without assuming generic F-Droid Termux exists.
 */
@Singleton
class TermuxBridge @Inject constructor(
    @ApplicationContext private val context: Context
) {

    fun inspectEnvironment(): AntiGemEnvironment {
        val pkgInfo = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(PKG, 0)
        }.getOrNull()
        val installed = pkgInfo != null
        val versionCode = if (pkgInfo != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo?.versionCode?.toLong() ?: 0L
        }
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val isArm64 = abis.any { it.contains("arm64", ignoreCase = true) || it.contains("aarch64", ignoreCase = true) }
        val permissionGranted = hasPermission()
        val resolved = runCatching {
            context.packageManager.resolveService(buildRunIntent(":"), 0)
        }.getOrNull()
        val serviceExported = resolved?.serviceInfo?.exported == true

        val blocker = when {
            !installed -> "AntiGem is not installed on this phone."
            !isArm64 -> "This phone architecture does not support the local AI engine."
            !serviceExported -> "This AntiGem build requires opening AntiGem Terminal once to authorize or start the local engine."
            !permissionGranted -> "Background command permission is not granted yet; one-time authorization in AntiGem is required."
            else -> null
        }

        return AntiGemEnvironment(
            installed = installed,
            versionName = pkgInfo?.versionName,
            versionCode = versionCode,
            supportedAbis = abis,
            isArm64 = isArm64,
            permissionGranted = permissionGranted,
            serviceExported = serviceExported,
            canAutoExecute = installed && isArm64 && permissionGranted && serviceExported,
            blockerReason = blocker
        )
    }

    fun installed(): Boolean = inspectEnvironment().installed

    fun hasPermission(): Boolean =
        context.checkSelfPermission(PERM) == PackageManager.PERMISSION_GRANTED

    fun canRunDirect(): Boolean = inspectEnvironment().canAutoExecute

    /**
     * Executes only one of the fixed [AntiGemOperation] scripts via [RUN_COMMAND_SERVICE].
     * Never accepts arbitrary user shell commands.
     */
    fun runOperation(operation: AntiGemOperation): Boolean {
        if (!canRunDirect()) return false
        val script = when (operation) {
            AntiGemOperation.PREPARE_AND_START_OLLAMA -> loadVerifiedSetupScript()
            AntiGemOperation.STOP_OLLAMA -> STOP_SCRIPT
            AntiGemOperation.RUN_GRADLE_UNIT_TEST -> GRADLE_UNIT_TEST_SCRIPT
            AntiGemOperation.RUN_GRADLE_LINT -> GRADLE_LINT_SCRIPT
            AntiGemOperation.RUN_GRADLE_COMPILE -> GRADLE_COMPILE_SCRIPT
            AntiGemOperation.RUN_GRADLE_ASSEMBLE_DEBUG -> GRADLE_ASSEMBLE_DEBUG_SCRIPT
        }
        return runCatching {
            context.startService(buildRunIntent(script))
            true
        }.getOrDefault(false)
    }

    /** Runs a self-test operation in a specific project directory. */
    fun runSelfTest(operation: AntiGemOperation, projectDir: String): Boolean {
        if (!canRunDirect()) return false
        val safeDir = if (projectDir.startsWith("/data/data/") || projectDir.startsWith("/sdcard/") || projectDir.startsWith("~/")) {
            projectDir
        } else {
            return false
        }
        val script = when (operation) {
            AntiGemOperation.RUN_GRADLE_UNIT_TEST -> "cd \"$safeDir\" && ./gradlew --no-daemon testDebugUnitTest 2>&1 | tail -n 100"
            AntiGemOperation.RUN_GRADLE_LINT -> "cd \"$safeDir\" && ./gradlew --no-daemon lintDebug 2>&1 | tail -n 100"
            AntiGemOperation.RUN_GRADLE_COMPILE -> "cd \"$safeDir\" && ./gradlew --no-daemon compileDebugKotlin 2>&1 | tail -n 100"
            AntiGemOperation.RUN_GRADLE_ASSEMBLE_DEBUG -> "cd \"$safeDir\" && ./gradlew --no-daemon assembleDebug 2>&1 | tail -n 100"
            else -> return false
        }
        return runCatching {
            context.startService(buildRunIntent(script))
            true
        }.getOrDefault(false)
    }

    fun copyCommandToClipboard(command: String = ONE_TIME_COMMAND) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("AntiGem Ollama Setup", command))
    }

    /** Opens AntiGem Terminal activity, falling back safely to its launcher intent. */
    fun openTerminal(): Boolean {
        val explicit = Intent()
            .setClassName(PKG, ACTIVITY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val resolved = runCatching { context.packageManager.resolveActivity(explicit, 0) }.getOrNull()
        if (resolved?.activityInfo?.exported == true) {
            val started = runCatching {
                context.startActivity(explicit)
                true
            }.getOrDefault(false)
            if (started) return true
        }
        return runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage(PKG)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launch != null) {
                context.startActivity(launch)
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    private fun loadVerifiedSetupScript(): String =
        context.assets.open("termux-setup.sh").bufferedReader().use { it.readText() }

    private fun buildRunIntent(script: String): Intent =
        Intent(ACTION_RUN_COMMAND)
            .setClassName(PKG, RUN_COMMAND_SERVICE)
            .putExtra("${PKG}.RUN_COMMAND_PATH", BASH)
            .putExtra("${PKG}.RUN_COMMAND_ARGUMENTS", arrayOf("-c", script))
            .putExtra("${PKG}.RUN_COMMAND_WORKDIR", HOME)
            .putExtra("${PKG}.RUN_COMMAND_BACKGROUND", true)

    companion object {
        const val PKG = "ai.antigem"
        const val ACTIVITY = "ai.antigem.TerminalActivity"
        const val RUN_COMMAND_SERVICE = "ai.antigem.app.RunCommandService"
        const val ACTION_RUN_COMMAND = "ai.antigem.RUN_COMMAND"
        const val PERM = "ai.antigem.permission.RUN_COMMAND"
        private const val BASH = "/data/data/ai.antigem/files/usr/bin/bash"
        private const val HOME = "/data/data/ai.antigem/files/home"

        private const val STOP_SCRIPT = "pkill -f 'ollama serve' >/dev/null 2>&1 || true"

        /**
         * Only ever typed by the user in AntiGem Terminal for Ollama Cloud access.
         * Ultron copies it to the clipboard and opens the terminal; it never runs it.
         */
        const val OLLAMA_SIGNIN_COMMAND = "ollama signin"

        /** Fixed gradle self-test scripts—no arbitrary user text, only predefined commands. */
        private const val GRADLE_UNIT_TEST_SCRIPT = "./gradlew --no-daemon testDebugUnitTest 2>&1 | tail -n 100"
        private const val GRADLE_LINT_SCRIPT = "./gradlew --no-daemon lintDebug 2>&1 | tail -n 100"
        private const val GRADLE_COMPILE_SCRIPT = "./gradlew --no-daemon compileDebugKotlin 2>&1 | tail -n 100"
        private const val GRADLE_ASSEMBLE_DEBUG_SCRIPT = "./gradlew --no-daemon assembleDebug 2>&1 | tail -n 100"

        /**
         * One-step setup command for AntiGem Terminal: enables external-app integration,
         * checks/installs only the Ollama server runtime (never downloads AI model weights),
         * and starts `ollama serve` bound to loopback 127.0.0.1:11434.
         */
        const val ONE_TIME_COMMAND =
            "mkdir -p ~/.termux && grep -qs '^allow-external-apps' ~/.termux/termux.properties || " +
                "echo 'allow-external-apps=true' >> ~/.termux/termux.properties; termux-reload-settings; " +
                "(command -v ollama >/dev/null 2>&1 || " +
                "(DEBIAN_FRONTEND=noninteractive pkg update -y -o Dpkg::Options::=--force-confnew && " +
                "DEBIAN_FRONTEND=noninteractive pkg install -y -o Dpkg::Options::=--force-confnew ollama curl)) && " +
                "(command -v curl >/dev/null 2>&1 || DEBIAN_FRONTEND=noninteractive pkg install -y -o Dpkg::Options::=--force-confnew curl) && " +
                "(curl -fsS --max-time 2 http://127.0.0.1:11434/api/tags >/dev/null 2>&1 || " +
                "(OLLAMA_HOST=127.0.0.1:11434 OLLAMA_KEEP_ALIVE=30m OLLAMA_FLASH_ATTENTION=1 " +
                "OLLAMA_NUM_PARALLEL=1 nohup ollama serve >> ~/ollama-serve.log 2>&1 &)) && " +
                "for i in \$(seq 1 15); do curl -fsS --max-time 2 http://127.0.0.1:11434/api/tags >/dev/null 2>&1 && " +
                "echo 'Ollama ready in AntiGem Terminal' && break; sleep 1; done"
    }
}
