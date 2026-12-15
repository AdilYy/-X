package com.x.dex

import java.io.File

/** 补丁合并状态。 */
enum class PatchLoadState {
    /** 没有补丁目录。 */
    NONE,

    /** 补丁 dex 已在 ClassLoader 里。 */
    LOADED,

    /** 有补丁目录，dex 还没并进来。 */
    PENDING;

    /** 日志用短名。 */
    fun label(): String = when (this) {
        NONE -> "none"
        LOADED -> "loaded"
        PENDING -> "pending"
    }
}

/** 探测补丁 dex 是否已并入宿主 ClassLoader。 */
object PatchReadiness {

    private const val POLL_MS = 50L
    private const val TINKER_PATH = "/tinker/"

    /** 当前状态。 */
    fun state(loader: ClassLoader?, tinker: File?): PatchLoadState {
        return stateOf(loader?.let(LoadedDexInputs::capture), tinker)
    }

    internal fun stateOf(inputs: LoadedDexInputs?, tinker: File?): PatchLoadState {
        if (inputs?.paths?.any { it.replace('\\', '/').contains(TINKER_PATH) } == true) return PatchLoadState.LOADED
        return if (hasPatchDir(tinker)) PatchLoadState.PENDING else PatchLoadState.NONE
    }

    /** 有补丁目录时等待 dex 并入，超时返回当时的真实状态。 */
    fun await(loader: ClassLoader?, tinker: File?, timeoutMs: Long): PatchLoadState {
        var current = state(loader, tinker)
        if (current != PatchLoadState.PENDING) return current
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(POLL_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return current
            }
            current = state(loader, tinker)
            if (current != PatchLoadState.PENDING) return current
        }
        return current
    }

    /** 宿主 tinker 目录下是否有补丁目录。 */
    fun hasPatchDir(tinker: File?): Boolean {
        val entries = tinker?.listFiles() ?: return false
        return entries.any { it.isDirectory && it.name.startsWith("patch-") }
    }

    /** ClassLoader 的 dex 列表里是否有补丁 dex。 */
    fun hasPatchDex(loader: ClassLoader?): Boolean = state(loader, null) == PatchLoadState.LOADED
}
