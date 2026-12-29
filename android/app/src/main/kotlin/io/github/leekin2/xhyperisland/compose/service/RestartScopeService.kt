package io.github.leekin2.xhyperisland.compose.service

import io.github.leekin2.xhyperisland.data.LsposedSafeMode
import io.github.leekin2.xhyperisland.data.SystemUiAge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataOutputStream

internal object RestartScopeService {
    suspend fun restart(commands: List<String>): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { asRoot(commands) }.map { }
    }

    /** See [SystemUiAge]; without root this is 0 and [restart] reports the missing permission. */
    suspend fun secondsUntilSystemUiMayRestart(): Int = withContext(Dispatchers.IO) {
        runCatching { SystemUiAge.secondsToWait(asRoot(listOf(SystemUiAge.COMMAND))) }.getOrDefault(0)
    }

    /** See [LsposedSafeMode]; null without root. */
    suspend fun lsposedSafeMode(): Boolean? = withContext(Dispatchers.IO) {
        runCatching { LsposedSafeMode.isOn(asRoot(listOf(LsposedSafeMode.COMMAND))) }.getOrNull()
    }

    private fun asRoot(commands: List<String>): String {
        val process = Runtime.getRuntime().exec("su")
        DataOutputStream(process.outputStream).use { writer ->
            commands.forEach { command -> writer.writeBytes("$command\n") }
            writer.writeBytes("exit\n")
            writer.flush()
        }
        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        check(exitCode == 0) { "Root permission denied (exit $exitCode)" }
        return output
    }
}
