package com.x.feature.wechat

import java.util.concurrent.TimeUnit

internal data class RootAccessResult(val granted: Boolean, val detail: String)

internal object KeepAliveRootAccess {
    fun check(): RootAccessResult {
        val result = execute("id", 8_000L)
        val granted = isRootIdentity(result.output, result.exitCode)
        return when {
            result.timedOut -> RootAccessResult(false, "SU 授权检测超时")
            result.error != null -> RootAccessResult(false, "SU 启动失败：${result.error}")
            granted -> RootAccessResult(true, "已获得 UID 0 Root 授权")
            result.exitCode == 0 -> RootAccessResult(false, "SU 已运行，但未获得 UID 0 授权")
            else -> RootAccessResult(false, "未获得 Root 授权（拒绝、未安装 SU 或命令失败）")
        }
    }

    fun run(command: String, timeoutMillis: Long = 10_000L): RootAccessResult {
        val result = execute(command, timeoutMillis)
        return when {
            result.timedOut -> RootAccessResult(false, "Root 命令超时")
            result.error != null -> RootAccessResult(false, "SU 启动失败：${result.error}")
            result.exitCode == 0 -> RootAccessResult(true, "Root 命令执行成功")
            else -> RootAccessResult(false, "Root 命令退出码 ${result.exitCode}${result.output.takeIf(String::isNotBlank)?.let { "：${it.take(180)}" }.orEmpty()}")
        }
    }

    internal fun isRootIdentity(output: String, exitCode: Int): Boolean =
            exitCode == 0 && Regex("(?:^|\\s)uid=0(?:\\(|\\s|$)").containsMatchIn(output)

    private data class ProcessResult(
            val exitCode: Int = -1,
            val output: String = "",
            val timedOut: Boolean = false,
            val error: String? = null
    )

    private fun execute(command: String, timeoutMillis: Long): ProcessResult = try {
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        if (!process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly()
            ProcessResult(timedOut = true)
        } else {
            val output = process.inputStream.bufferedReader().use { it.readText().take(2048) }
            ProcessResult(process.exitValue(), output)
        }
    } catch (error: Exception) {
        ProcessResult(error = error.javaClass.simpleName)
    }
}
