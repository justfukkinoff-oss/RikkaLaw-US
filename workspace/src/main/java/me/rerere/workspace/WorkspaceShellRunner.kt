package me.rerere.workspace

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

interface WorkspaceShellRunner {
    fun execute(context: WorkspaceShellContext): WorkspaceCommandResult

    /**
     * Launch [context.command] as a live process for background use. The returned
     * Process is NOT waited on and NOT timed out; the caller owns draining and
     * lifecycle. [context.timeoutMillis] and [context.stdin] are ignored.
     * Throws IllegalStateException on setup failure (rootfs / proot / loader missing).
     */
    fun start(context: WorkspaceShellContext): Process
}

data class WorkspaceShellContext(
    val root: String,
    val command: String,
    val cwd: String,
    val filesDir: File,
    val linuxDir: File,
    val tempDir: File,
    val workingDir: File,
    val timeoutMillis: Long,
    val stdin: ByteArray? = null,
    val bindMounts: List<WorkspaceBindMount> = emptyList(),
    val shellCompatibilityMode: Boolean = false,
)

class HostShellRunner : WorkspaceShellRunner {
    override fun execute(context: WorkspaceShellContext): WorkspaceCommandResult {
        val process = newProcessBuilder(context).start()
        return process.readResult(context.timeoutMillis, context.stdin)
    }

    override fun start(context: WorkspaceShellContext): Process =
        newProcessBuilder(context).start()

    private fun newProcessBuilder(context: WorkspaceShellContext): ProcessBuilder =
        ProcessBuilder(defaultShell(), "-c", context.command)
            .directory(context.workingDir)
            .redirectErrorStream(false)

    private fun defaultShell(): String =
        if (File("/system/bin/sh").exists()) "/system/bin/sh" else "/bin/sh"
}

// The maximum number of characters retained by a single stream to prevent crazy command output from causing OOM or bursting the LLM context
const val MAX_OUTPUT_CHARS = 128 * 1024

fun Process.readResult(timeoutMillis: Long, stdin: ByteArray? = null): WorkspaceCommandResult {
    val stdout = StreamCollector(inputStream)
    val stderr = StreamCollector(errorStream)
    val stdinWriter = stdin?.let { bytes -> StreamWriter(outputStream, bytes) }
    if (stdinWriter == null) {
        // Close the pipe immediately when there is no stdin input and let the child process read EOF;
        // Otherwise, tools such as cat/gh/kubectl that are judged by isatty will treat this never-written pipe as a pending input stream and block it permanently.
        try {
            outputStream.close()
        } catch (_: IOException) {
            // The child process has exited early causing the pipe to be closed, ignored
        }
    }
    try {
        val finished = waitFor(timeoutMillis, TimeUnit.MILLISECONDS)
        if (!finished) {
            destroyForcibly()
        }
        stdinWriter?.join(1_000)
        stdout.join(1_000)
        stderr.join(1_000)
        return WorkspaceCommandResult(
            exitCode = if (finished) exitValue() else -1,
            stdout = stdout.text(),
            stderr = stderr.text(),
            timedOut = !finished,
            truncated = stdout.truncated || stderr.truncated,
        )
    } catch (e: InterruptedException) {
        // The caller thread is interrupted (such as runInterruptible when the coroutine is canceled), kill the process to avoid the command from continuing to execute.
        destroyForcibly()
        // stdout/stderr will be closed after the process is killed. Here join recycles two collection threads to avoid leaking a pair of threads every time it is cancelled.
        stdinWriter?.join(1_000)
        stdout.join(1_000)
        stderr.join(1_000)
        throw e
    }
}

private class StreamWriter(
    private val stream: java.io.OutputStream,
    private val bytes: ByteArray,
) {
    private val thread = Thread {
        try {
            stream.use { output ->
                output.write(bytes)
                output.flush()
            }
        } catch (_: IOException) {
            // When the child process exits early or is forcibly killed, stdin may be closed. Just ignore it. The exit status will be returned by the process itself.
        }
    }.apply {
        isDaemon = true
        start()
    }

    fun join(millis: Long) = thread.join(millis)
}

private class StreamCollector(
    stream: InputStream,
    private val maxChars: Int = MAX_OUTPUT_CHARS,
) {
    private val builder = StringBuilder()

    @Volatile
    var truncated = false
        private set

    private val thread = Thread {
        try {
            stream.bufferedReader().use { reader ->
                val buffer = CharArray(4096)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    // After the upper limit is exceeded, continue to read EOF and discard it. Otherwise, if the pipe is full, it will block the child process and prevent it from exiting.
                    synchronized(builder) {
                        val remaining = maxChars - builder.length
                        if (remaining > 0) {
                            builder.append(buffer, 0, minOf(read, remaining))
                        }
                        if (read > remaining) {
                            truncated = true
                        }
                    }
                }
            }
        } catch (_: IOException) {
            // When the process is forcibly killed (timeout/cancelled), the stream will be closed, and the blocked read will throw InterruptedIOException, etc.
            // Just keep the read content; don't let the exception escape, otherwise it will trigger the thread's default exception handling and cause the application to crash.
        }
    }.apply {
        // Set as daemon: Even if the proot grandchild residual fd causes read() to block permanently, it will not prevent the JVM from exiting
        isDaemon = true
        start()
    }

    fun join(millis: Long) = thread.join(millis)

    fun text(): String = synchronized(builder) { builder.toString() }
}
