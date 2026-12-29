package io.github.leekin2.xhyperisland.utils

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal object RootShell {
    data class CommandResult(
        val stdout: ByteArray,
        val stderr: String,
        val exitCode: Int,
    )

    fun run(command: String): CommandResult {
        val process = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
        val stderr = StringBuilder()

        val stderrThread = thread(start = true, isDaemon = true, name = "root-shell-stderr") {
            runCatching {
                process.errorStream.bufferedReader().use { reader ->
                    stderr.append(reader.readText())
                }
            }
        }

        val stdout = process.inputStream.use { input ->
            input.readBytes()
        }
        val exitCode = process.waitFor()
        stderrThread.join()

        return CommandResult(
            stdout = stdout,
            stderr = stderr.toString(),
            exitCode = exitCode,
        )
    }

    /**
     * Runs [command] via `su -c` with a strict wall-clock timeout so missing/ungranted root never stalls callers.
     * Returns null if the command times out, fails to start, or exceeds [maxStdoutBytes].
     */
    fun run(
        command: String,
        timeoutMs: Long,
        maxStdoutBytes: Int = 16 * 1024 * 1024,
    ): CommandResult? {
        val process = runCatching { Runtime.getRuntime().exec(arrayOf("su", "-c", command)) }
            .getOrNull() ?: return null
        val stdoutBox = arrayOfNulls<ByteArray>(1)
        var overflow = false
        val stderr = StringBuilder()

        val stdoutThread = thread(start = true, isDaemon = true, name = "root-shell-stdout") {
            runCatching {
                process.inputStream.use { input ->
                    val bytes = readBounded(input, maxStdoutBytes)
                    if (bytes == null) overflow = true else stdoutBox[0] = bytes
                }
            }
        }
        val stderrThread = thread(start = true, isDaemon = true, name = "root-shell-stderr") {
            runCatching {
                process.errorStream.bufferedReader().use { reader ->
                    stderr.append(reader.readText())
                }
            }
        }

        val finished = runCatching { process.waitFor(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!finished) {
            runCatching { process.destroyForcibly() }
            stdoutThread.join(200L)
            stderrThread.join(200L)
            return null
        }
        stdoutThread.join(500L)
        stderrThread.join(500L)
        if (overflow) return null

        return CommandResult(
            stdout = stdoutBox[0] ?: ByteArray(0),
            stderr = stderr.toString(),
            exitCode = process.exitValue(),
        )
    }

    private fun readBounded(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read < 0) return out.toByteArray()
            total += read
            if (total > limit) return null
            out.write(buf, 0, read)
        }
    }
}
