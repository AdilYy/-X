package com.x.host

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import com.x.core.XLog
import java.util.concurrent.Executors

/** 保存设置、安排重新打开并结束当前进程。 */
object XRestart {
    private const val TAG = "X/Restart"
    private const val DELAY_MS = 400L

    /** 计划重启时间落在这个窗口内算自动重开成功，只用于诊断。 */
    private const val RECOVER_WINDOW_MS = 60_000L
    private const val KEY_RESTART_AT = "restart_at"
    private val attempt = RestartAttempt()
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "X-Restart").apply { isDaemon = true }
    }

    fun request(
            context: Context,
            preferences: SharedPreferences?,
            beforeExit: () -> Unit,
            onFailure: (String) -> Unit
    ) {
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        worker.execute {
            var reason = "未能安排自动重新打开，请手动关闭并重新打开。"
            val restarted = try {
                attempt.run(
                        save = {
                            reason = "设置尚未保存，请稍后重试。"
                            val saved = preferences?.edit()?.commit() != false
                            if (!saved) reason = "设置保存失败，尚未重启，请重试。"
                            saved
                        },
                        schedule = {
                            reason = "未能安排自动重新打开，请手动关闭并重新打开。"
                            schedule(app, preferences)
                        },
                        beforeExit = beforeExit,
                        exit = {
                            XLog.i(TAG, "重新打开已安排，结束当前进程")
                            Process.killProcess(Process.myPid())
                        }
                )
            } catch (t: Throwable) {
                XLog.w(TAG, "重启准备失败：${t.message}")
                false
            }
            if (!restarted) main.post { onFailure(reason) }
        }
    }

    /** 读取并清除上一次的计划重启时间，记录宿主有没有按计划重新打开。 */
    fun consumeScheduled(preferences: SharedPreferences?) {
        val prefs = preferences ?: return
        val at = try {
            prefs.getLong(KEY_RESTART_AT, 0L)
        } catch (t: Throwable) {
            0L
        }
        if (at <= 0L) return
        prefs.edit().remove(KEY_RESTART_AT).apply()
        val delta = System.currentTimeMillis() - at
        if (delta in 0..RECOVER_WINDOW_MS) {
            XLog.i(TAG, "自动重开成功：计划后 ${delta}ms")
        } else {
            XLog.w(TAG, "自动重开未按计划完成：偏差 ${delta}ms")
        }
    }

    private fun schedule(app: Context, preferences: SharedPreferences?): Boolean {
        val launch = app.packageManager.getLaunchIntentForPackage(app.packageName) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val at = System.currentTimeMillis() + DELAY_MS
        markScheduled(preferences, at)
        // 宿主还活着时先把启动请求交给系统，进程结束后由系统拉起新进程。
        try {
            app.startActivity(launch)
            XLog.i(TAG, "已直接发起重新打开请求")
            return true
        } catch (t: Throwable) {
            XLog.w(TAG, "直接重新打开失败：${t.message}")
        }
        val alarm = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (alarm == null) {
            clearScheduled(preferences)
            return false
        }
        val pending = PendingIntent.getActivity(
                app, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val scheduled = setAlarmClock(alarm, at, pending) ||
                setExact(alarm, at, pending) ||
                setFallback(alarm, at, pending)
        if (!scheduled) clearScheduled(preferences)
        return scheduled
    }

    /** 闹钟类唤醒不受后台启动限制，代价是状态栏会出现闹钟标记。 */
    private fun setAlarmClock(alarm: AlarmManager, at: Long, pending: PendingIntent): Boolean = try {
        alarm.setAlarmClock(AlarmManager.AlarmClockInfo(at, pending), pending)
        XLog.i(TAG, "已安排闹钟类唤醒")
        true
    } catch (t: Throwable) {
        XLog.w(TAG, "闹钟类唤醒不可用：${t.message}")
        false
    }

    private fun setExact(alarm: AlarmManager, at: Long, pending: PendingIntent): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarm.canScheduleExactAlarms()) {
            XLog.w(TAG, "精确闹钟权限不足")
            false
        } else {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            XLog.i(TAG, "已安排精确闹钟")
            true
        }
    } catch (t: Throwable) {
        XLog.w(TAG, "精确闹钟不可用：${t.message}")
        false
    }

    private fun setFallback(alarm: AlarmManager, at: Long, pending: PendingIntent): Boolean = try {
        alarm.set(AlarmManager.RTC_WAKEUP, at, pending)
        XLog.i(TAG, "已安排普通闹钟")
        true
    } catch (t: Throwable) {
        XLog.w(TAG, "普通闹钟不可用：${t.message}")
        false
    }

    private fun markScheduled(preferences: SharedPreferences?, at: Long) {
        val prefs = preferences ?: return
        try {
            prefs.edit().putLong(KEY_RESTART_AT, at).commit()
        } catch (t: Throwable) {
            XLog.w(TAG, "重启时间记录失败：${t.message}")
        }
    }

    private fun clearScheduled(preferences: SharedPreferences?) {
        val prefs = preferences ?: return
        try {
            prefs.edit().remove(KEY_RESTART_AT).commit()
        } catch (t: Throwable) {
            XLog.w(TAG, "重启时间清理失败：${t.message}")
        }
    }
}
