package com.x.host

import java.util.concurrent.atomic.AtomicBoolean

/** 保存与重新打开准备完成后的单次进程重启。 */
internal class RestartAttempt {
    private val running = AtomicBoolean(false)

    fun run(save: () -> Boolean, schedule: () -> Boolean, beforeExit: () -> Unit, exit: () -> Unit): Boolean {
        if (!running.compareAndSet(false, true)) return false
        var completed = false
        try {
            if (!save() || !schedule()) return false
            beforeExit()
            exit()
            completed = true
            return true
        } finally {
            if (!completed) running.set(false)
        }
    }
}
