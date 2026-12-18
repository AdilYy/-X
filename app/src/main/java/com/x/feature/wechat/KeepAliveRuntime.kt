package com.x.feature.wechat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.x.BuildConfig
import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.core.XLog
import com.x.R

private const val TAG = "X/KeepAlive"
private const val WAKE_LOCK_TAG = "X:WeChatKeepAlive"

/** 微信强保活：前台服务、WakeLock、看门狗与 Root 白名单。 */
internal object KeepAliveRuntime {

    private var wakeLock: PowerManager.WakeLock? = null
    private var rootDozeApplied = false
    private var rootAppOpsApplied = false
    @Volatile private var hostPackage = ""

    /** 按当前配置启动或停止各项保活能力。 */
    fun apply(hostContext: Context?, config: ConfigSource) {
        if (hostContext == null) return
        val app = hostContext.applicationContext ?: hostContext
        if (app.packageName.isNotBlank()) hostPackage = app.packageName
        if (!FeatureSwitch.on(config, XConfig.KEY_WECHAT_KEEP_ALIVE, XConfig.DEFAULT_WECHAT_KEEP_ALIVE)) {
            stop(app)
            return
        }
        if (config.getBoolean(XConfig.KEY_KEEP_ALIVE_WAKE_LOCK, XConfig.DEFAULT_KEEP_ALIVE_WAKE_LOCK)) {
            acquireWakeLock(app)
        } else {
            releaseWakeLock()
        }
        val moduleContext = moduleContext(app)
        val context = moduleContext ?: app
        if (config.getBoolean(XConfig.KEY_KEEP_ALIVE_FOREGROUND, XConfig.DEFAULT_KEEP_ALIVE_FOREGROUND)) {
            val watchdog = config.getBoolean(XConfig.KEY_KEEP_ALIVE_WATCHDOG, XConfig.DEFAULT_KEEP_ALIVE_WATCHDOG)
            val heartbeat = config.getBoolean(XConfig.KEY_KEEP_ALIVE_HEARTBEAT, XConfig.DEFAULT_KEEP_ALIVE_HEARTBEAT)
            runCatching { WeChatKeepAliveService.start(context, hostPackage, watchdog, heartbeat) }
                    .onFailure { XLog.w(TAG, "启动前台保活服务失败：${it.message}") }
        } else {
            val stopped = runCatching { WeChatKeepAliveService.stop(context) }
            if (stopped.isFailure) XLog.w(TAG, "停止前台保活服务失败：${stopped.exceptionOrNull()?.message}")
        }
        if (config.getBoolean(XConfig.KEY_KEEP_ALIVE_ROOT_DOZE, XConfig.DEFAULT_KEEP_ALIVE_ROOT_DOZE)) {
            applyRootDozeWhitelistOnce()
        }
        if (config.getBoolean(XConfig.KEY_KEEP_ALIVE_ROOT_APP_OPS, XConfig.DEFAULT_KEEP_ALIVE_ROOT_APP_OPS)) {
            applyRootAppOpsOnce()
        }
    }

    /** 停止全部保活能力。 */
    fun stop(hostContext: Context? = null) {
        releaseWakeLock()
        if (hostContext != null) {
            val context = moduleContext(hostContext) ?: hostContext
            val stopped = runCatching { WeChatKeepAliveService.stop(context) }
            if (stopped.isFailure) XLog.w(TAG, "???????????${stopped.exceptionOrNull()?.message}")
        }
    }

    /** 看门狗：微信进程不在时尝试重新拉起。 */
    fun watchdogTick(context: Context?, enabled: Boolean, packageName: String = hostPackage) {
        if (context == null || !enabled || packageName.isBlank()) return
        val app = context.applicationContext ?: context
        runCatching {
            if (isHostProcessAlive(packageName)) return
            val intent = app.packageManager.getLaunchIntentForPackage(packageName) ?: return
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(intent)
        }.onFailure { XLog.w(TAG, "看门狗拉起微信失败：${it.message}") }
    }

    /** 网络心跳：保持进程活跃。 */
    fun heartbeatTick(enabled: Boolean) {
        if (!enabled) return
        Thread {
            runCatching {
                val connection = java.net.URL(HEARTBEAT_URL).openConnection() as java.net.HttpURLConnection
                connection.connectTimeout = HEARTBEAT_TIMEOUT_MS
                connection.readTimeout = HEARTBEAT_TIMEOUT_MS
                connection.useCaches = false
                connection.requestMethod = "GET"
                connection.responseCode
                connection.disconnect()
            }.onFailure { XLog.w(TAG, "网络心跳失败：${it.message}") }
        }.apply {
            name = "X-KeepAlive-Heartbeat"
            isDaemon = true
        }.start()
    }

    private fun moduleContext(context: Context): Context? = runCatching {
        context.createPackageContext(BuildConfig.APPLICATION_ID, Context.CONTEXT_IGNORE_SECURITY)
                .applicationContext
    }.getOrNull()

    private fun acquireWakeLock(context: Context) {
        val current = wakeLock
        if (current?.isHeld == true) return
        runCatching {
            val manager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            @Suppress("DEPRECATION")
            val lock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                setReferenceCounted(false)
                acquire()
            }
            wakeLock = lock
        }.onFailure { XLog.w(TAG, "获取 WakeLock 失败：${it.message}") }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.let {
            val released = runCatching { it.release() }
            if (released.isFailure) XLog.w(TAG, "?? WakeLock ???${released.exceptionOrNull()?.message}")
        }
        wakeLock = null
    }

    private fun applyRootDozeWhitelistOnce() {
        if (rootDozeApplied) return
        rootDozeApplied = true
        Thread {
            val target = hostPackage
            if (target.isBlank() || !runRootCommand("cmd deviceidle whitelist +$target")) {
                XLog.w(TAG, "Root Doze 白名单执行失败")
            }
        }.apply {
            name = "X-KeepAlive-RootWhitelist"
            isDaemon = true
        }.start()
    }

    private fun applyRootAppOpsOnce() {
        if (rootAppOpsApplied) return
        rootAppOpsApplied = true
        Thread {
            val target = hostPackage
            if (target.isBlank()) {
                XLog.w(TAG, "Root AppOps 放行缺少宿主包名")
                return@Thread
            }
            val commands = listOf(
                    "cmd appops set $target RUN_ANY_IN_BACKGROUND allow",
                    "cmd appops set $target RUN_IN_BACKGROUND allow",
                    "cmd appops set $target WAKE_LOCK allow",
                    "cmd appops set $target START_FOREGROUND allow"
            )
            if (!commands.all(::runRootCommand)) {
                XLog.w(TAG, "Root AppOps 放行执行不完整")
            }
        }.apply {
            name = "X-KeepAlive-RootAppOps"
            isDaemon = true
        }.start()
    }

    private fun runRootCommand(command: String): Boolean = runCatching {
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        process.waitFor() == 0
    }.getOrDefault(false)

    private fun isHostProcessAlive(packageName: String): Boolean = runCatching {
        val process = ProcessBuilder("sh", "-c", "pidof $packageName").redirectErrorStream(true).start()
        process.waitFor() == 0
    }.getOrDefault(false)

    private const val HEARTBEAT_URL = "https://connectivitycheck.gstatic.com/generate_204"
    private const val HEARTBEAT_TIMEOUT_MS = 3000
}

/** 模块内的保活前台服务。 */
class WeChatKeepAliveService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var watchdogEnabled = false
    private var networkHeartbeatEnabled = false
    private var hostPackage = ""

    private val keepAliveTask = object : Runnable {
        override fun run() {
            KeepAliveRuntime.watchdogTick(this@WeChatKeepAliveService, watchdogEnabled, hostPackage)
            KeepAliveRuntime.heartbeatTick(networkHeartbeatEnabled)
            handler.postDelayed(this, WATCHDOG_INTERVAL_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return runCatching {
            watchdogEnabled = intent?.getBooleanExtra(EXTRA_WATCHDOG, false) == true
            networkHeartbeatEnabled = intent?.getBooleanExtra(EXTRA_HEARTBEAT, false) == true
            intent?.getStringExtra(EXTRA_HOST_PACKAGE)?.takeIf { it.isNotBlank() }?.let { hostPackage = it }
            startForeground(NOTIFICATION_ID, buildNotification())
            handler.removeCallbacks(keepAliveTask)
            handler.postDelayed(keepAliveTask, WATCHDOG_INTERVAL_MS)
            START_STICKY
        }.onFailure {
            XLog.w(TAG, "保活前台服务启动失败：${it.message}")
        }.getOrDefault(START_NOT_STICKY)
    }

    override fun onDestroy() {
        handler.removeCallbacks(keepAliveTask)
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                    CHANNEL_ID, "微信强保活", NotificationManager.IMPORTANCE_MIN
            ).apply {
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }
            manager?.createNotificationChannel(channel)
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
                .setSmallIcon(R.mipmap.ic_launcher_foreground)
                .setContentTitle("X 微信强保活")
                .setContentText("正在尝试保持微信息屏运行")
                .setOngoing(true)
                .setShowWhen(false)
                .build()
    }

    companion object {
        private const val CHANNEL_ID = "x_wechat_keep_alive"
        private const val NOTIFICATION_ID = 520134
        private const val WATCHDOG_INTERVAL_MS = 60_000L
        private const val EXTRA_WATCHDOG = "com.x.extra.KEEPALIVE_WATCHDOG"
        private const val EXTRA_HEARTBEAT = "com.x.extra.KEEPALIVE_HEARTBEAT"
        private const val EXTRA_HOST_PACKAGE = "com.x.extra.KEEPALIVE_HOST_PACKAGE"

        /** 启动保活前台服务。 */
        fun start(context: Context, hostPackage: String, watchdog: Boolean, heartbeat: Boolean) {
            val intent = Intent().setClassName(BuildConfig.APPLICATION_ID, WeChatKeepAliveService::class.java.name).apply {
                putExtra(EXTRA_HOST_PACKAGE, hostPackage)
                putExtra(EXTRA_WATCHDOG, watchdog)
                putExtra(EXTRA_HEARTBEAT, heartbeat)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        /** 停止保活前台服务。 */
        fun stop(context: Context) {
            val intent = Intent().setClassName(BuildConfig.APPLICATION_ID, WeChatKeepAliveService::class.java.name)
            context.stopService(intent)
        }
    }
}
