package com.x.feature.wechat

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import com.x.core.Reflect
import com.x.compat.SnsStorageTargets
import com.x.data.XDataStore
import com.x.feature.FeatureContext
import java.lang.reflect.Method
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 朋友圈数据处理。 */
object SnsSupport {

    const val SOURCE_TYPE_TIMELINE = 2
    const val SOURCE_TYPE_NORMAL = 8
    const val SOURCE_TYPE_VISIBLE = SOURCE_TYPE_TIMELINE or SOURCE_TYPE_NORMAL
    const val TIMELINE_WINDOW_MIN = 1_000_000_000L

    private const val STATE_NAMESPACE = "moments_state"
    private const val KEY_TIMELINE_FLOOR = "timeline_floor"
    private const val KEY_TIMELINE_FLOOR_AT = "timeline_floor_at"

    /** 可见范围下界的有效期：超过这个时长没刷新过查询就不再拿它判定。 */
    private const val TIMELINE_FLOOR_TTL_MS = 15 * 60 * 1000L

    /** 落盘后允许沿用的时长，覆盖冷启动后没刷时间线就进详情页的情况。 */
    private const val TIMELINE_FLOOR_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    /** 两次落盘的最小间隔，避免每次查询都写一次。 */
    private const val TIMELINE_FLOOR_WRITE_GAP = 60 * 1000L

    /** 状态落盘位置，安装时绑定宿主上下文后可用。 */
    @Volatile
    private var statePrefs: SharedPreferences? = null

    /** 最近一次时间线查询的可见范围下界（秒）；0 表示还没拿到过。 */
    @Volatile
    private var timelineFloor = 0L

    /** 下界的记录时刻，超过有效期视为过期。 */
    @Volatile
    private var timelineFloorAt = 0L

    /** 上次落盘的下界，用来避免重复写。 */
    @Volatile
    private var timelineFloorWritten = 0L

    /** 个人主页查询的 snsId 下界；0 表示没有下界。 */
    @Volatile
    private var profileFloor = 0L

    /** 绑定宿主上下文，并把上次落盘的可见范围下界读回来。 */
    fun attach(context: Context?) {
        if (context == null || statePrefs != null) return
        val prefs = try {
            XDataStore.preferences(context, STATE_NAMESPACE)
        } catch (_: Throwable) {
            return
        }
        statePrefs = prefs
        if (timelineFloor > 0L) return
        val saved = try {
            prefs.getLong(KEY_TIMELINE_FLOOR, 0L)
        } catch (_: Throwable) {
            0L
        }
        val savedAt = try {
            prefs.getLong(KEY_TIMELINE_FLOOR_AT, 0L)
        } catch (_: Throwable) {
            0L
        }
        if (saved <= 0L || savedAt <= 0L) return
        if (System.currentTimeMillis() - savedAt > TIMELINE_FLOOR_MAX_AGE_MS) return
        timelineFloor = saved
        timelineFloorAt = SystemClock.elapsedRealtime()
        timelineFloorWritten = saved
    }

    /** 记录时间线查询的可见范围下界，0 表示取消限制。 */
    fun recordTimelineFloor(seconds: Long) {
        if (seconds != 0L && seconds < TIMELINE_WINDOW_MIN) return
        timelineFloor = seconds
        timelineFloorAt = SystemClock.elapsedRealtime()
        val prefs = statePrefs ?: return
        if (kotlin.math.abs(seconds - timelineFloorWritten) < TIMELINE_FLOOR_WRITE_GAP) return
        timelineFloorWritten = seconds
        try {
            prefs.edit()
                    .putLong(KEY_TIMELINE_FLOOR, seconds)
                    .putLong(KEY_TIMELINE_FLOOR_AT, System.currentTimeMillis())
                    .apply()
        } catch (_: Throwable) {
        }
    }

    /** 记录个人主页查询的 snsId 下界。 */
    fun recordProfileFloor(snsId: Long) {
        profileFloor = if (snsId > 0L) snsId else 0L
    }

    /** 动态是否已早于时间线的可见范围下界。 */
    fun beyondTimelineFloor(info: Any?): Boolean {
        val floor = timelineFloor
        if (floor <= 0L) return false
        if (SystemClock.elapsedRealtime() - timelineFloorAt > TIMELINE_FLOOR_TTL_MS) return false
        val createTime = readLong(info, "field_createTime") ?: return false
        val seconds = if (createTime > 100_000_000_000L) createTime / 1000L else createTime
        return seconds > 0L && seconds < floor
    }

    /** 动态是否早于个人主页查询的 snsId 下界。 */
    fun beyondProfileFloor(info: Any?): Boolean {
        val floor = profileFloor
        if (floor <= 0L) return false
        val snsId = readLong(info, "field_snsId") ?: return false
        // snsId 是无符号数，跨符号位比较要按无符号处理。
        return snsId > 0L && snsId < floor
    }

    /** 动态是否是广告/推荐位，不作为朋友圈动态判定。 */
    fun isAd(info: Any?): Boolean {
        if (info == null) return false
        return info.javaClass.simpleName.contains("Ad")
    }

    /** 是否本机账号发出的动态。 */
    fun isSelf(info: Any?, wxid: String): Boolean {
        if (wxid.isEmpty()) return false
        return readString(info, "field_userName") == wxid
    }

    /** 动态是否按部分可见分发；能拿到说明自己在可见名单里。 */
    fun isPartialVisible(info: Any?): Boolean {
        val extFlag = readLong(info, "field_serverExtFlag") ?: return false
        return extFlag and 0x20L != 0L || extFlag and 0x40L != 0L
    }

    /** 动态在时间线查询里是否通过可见位放行。 */
    fun isTimelineVisible(info: Any?): Boolean =
            sourceType(info) and SOURCE_TYPE_TIMELINE != 0

    /** 动态是否在个人主页查询的原始白名单里。 */
    fun isProfileVisible(info: Any?): Boolean =
            sourceType(info) and SOURCE_TYPE_NORMAL != 0

    /** 读动态字段。 */
    fun field(target: Any?, name: String): Any? =
            Reflect.read(target, Reflect.field(target?.javaClass, name))

    /** 读长整数字段。 */
    fun readLong(target: Any?, name: String): Long? =
            Reflect.longOf(field(target, name))

    /** 读字符串字段。 */
    fun readString(target: Any?, name: String): String =
            (field(target, name) as? String).orEmpty()

    /** 该类是否带朋友圈字段。 */
    fun hasSnsFields(type: Class<*>?): Boolean {
        if (type == null) return false
        var current: Class<*>? = type
        while (current != null && current != Any::class.java) {
            for (candidate in current.declaredFields) {
                if (candidate.name == "field_snsId") return true
            }
            current = current.superclass
        }
        return false
    }

    /** 读来源类型。 */
    fun sourceType(info: Any?): Int = Reflect.intOf(field(info, "field_sourceType")) ?: 0

    /** 格式化时间。 */
    fun formatTime(seconds: Long, pattern: String): String = try {
        SimpleDateFormat(pattern, Locale.getDefault()).format(Date(seconds * 1000L))
    } catch (_: Throwable) {
        ""
    }

    private val templateVariable = Regex("\\$\\{([^{}]+)\\}")
    private val detailVariables = setOf("originalText", "time", "deleted")

    /** 保留当前支持的模板变量，空白模板使用默认值。 */
    fun normalizeTemplate(text: String, fallback: String): String {
        val normalized = templateVariable.replace(text) {
            if (it.groupValues[1] in detailVariables) it.value else ""
        }.replace(Regex(" {2,}"), " ").trim()
        return normalized.ifEmpty { fallback }
    }

    /** 渲染朋友圈详情模板，变量缺省时折叠多余空格。 */
    fun template(text: String, vars: Map<String, String>): String =
            Regex("\\$\\{(originalText|time|deleted)\\}")
                    .replace(text) { vars[it.groupValues[1]] ?: it.value }
                    .replace(Regex(" {2,}"), " ")
                    .trim()

    /** 动态类型文案。 */
    fun typeLabel(type: Int): String = when (type) {
        1 -> "图片"
        2 -> "文字"
        3 -> "链接"
        4 -> "音乐"
        5 -> "视频链接"
        15 -> "视频"
        54 -> "实况"
        else -> type.toString()
    }

    /** 取朋友圈存储类。 */
    fun storageClass(context: FeatureContext): Class<*>? =
            context.target("sns_delete")?.declaringClass

    /** 旧版与 improve 版朋友圈菜单点击目标。 */
    fun menuClicks(context: FeatureContext): List<Method> = listOf(
            "sns_menu_click", "sns_menu_click_improve_2", "sns_menu_click_improve_3", "sns_menu_click_improve_4"
    ).flatMap { context.targetList(it) }.distinct()

    /** 取快照方法。 */
    fun snapshotMethod(clazz: Class<*>?): Method? = clazz?.let(SnsStorageTargets::snapshotMethod)

    /** 取更新方法。 */
    fun updateMethods(clazz: Class<*>?): List<Method> =
            clazz?.let(SnsStorageTargets::updateMethods).orEmpty()

    /** 取替换方法。 */
    fun replaceMethods(clazz: Class<*>?): List<Method> =
            clazz?.let(SnsStorageTargets::replaceMethods).orEmpty()
}
