package com.x.feature.wechat

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.view.animation.DecelerateInterpolator
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import com.x.config.ConfigSource
import com.x.config.XConfig
import com.x.config.XSettings
import com.x.core.Reflect
import com.x.core.XLog
import com.x.diagnostics.XDiagnostics
import com.x.feature.FeatureContext
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import kotlin.math.abs

internal enum class SwipeAction(val key: String) {
    QUOTE(XSettings.KEY_SWIPE_QUOTE), REPEAT(XSettings.KEY_SWIPE_REPEAT);

    fun enabled(config: ConfigSource) = FeatureSwitch.on(config, XConfig.KEY_REPEAT_MESSAGE, false) &&
            config.getBoolean(key, false)
}

/** 单指横滑的方向锁定和松手判定，距离单位为 dp。 */
internal class SwipeGesture(private val quote: Boolean, private val repeat: Boolean) {
    private var direction: SwipeAction? = null
    var canceled = false
        private set
    val captured get() = direction != null

    fun cancel() { canceled = true }

    companion object {
        const val THRESHOLD = 72f
        private const val SLOP = 12f

        /** 起滑扣除方向锁定距离，越过触发点后逐渐增加阻力。 */
        fun displacement(dx: Float): Float {
            val distance = abs(dx)
            val beyond = (distance - THRESHOLD).coerceAtLeast(0f)
            val travel = (minOf(distance, THRESHOLD) - SLOP).coerceAtLeast(0f) +
                    28f * (beyond / (28f + beyond))
            return if (dx < 0) -travel else travel
        }
    }

    fun move(dx: Float, dy: Float): Boolean {
        if (canceled) return captured
        if (!captured) {
            if (abs(dx) < SLOP && abs(dy) < 8) return false
            direction = when {
                abs(dx) < 1.6f * abs(dy) -> null
                dx <= -SLOP && quote -> SwipeAction.QUOTE
                dx >= SLOP && repeat -> SwipeAction.REPEAT
                else -> null
            }
            if (!captured) cancel()
        }
        if (abs(dy) > 36 || (direction == SwipeAction.QUOTE && dx > 0) ||
                (direction == SwipeAction.REPEAT && dx < 0)) cancel()
        return captured
    }

    fun release(dx: Float, dy: Float): SwipeAction? {
        if (!captured || !move(dx, dy) || canceled || abs(dx) < THRESHOLD) return null
        return direction
    }
}

/** 微信聊天列表的消息手势。 */
internal class MessageSwipe(private val context: FeatureContext) {
    private val binding get() = ChatMenuHost.binding
    private val config get() = context.config
    private var active: Drag? = null
    private val quoteMethod = context.target("chat_quote_input")

    private class Drag(parent: ViewGroup, view: View, val info: ChatBinding.MessageInfo, event: MotionEvent,
                       val gesture: SwipeGesture) {
        val list = WeakReference(parent)
        val row = WeakReference(view)
        val x = event.x
        val y = event.y
        val origin = view.translationX
        val density = view.resources.displayMetrics.density
        var ready = false

        private var released = false

        fun reset(animated: Boolean = false) {
            if (!gesture.captured || released) return
            released = true
            list.get()?.parent?.requestDisallowInterceptTouchEvent(false)
            val view = row.get() ?: return
            val distance = abs(view.translationX - origin) / density
            if (!animated || !view.isAttachedToWindow || distance < 1f) {
                view.translationX = origin
                return
            }
            val animation = ObjectAnimator.ofFloat(view, View.TRANSLATION_X, origin)
            animation.duration = 110L + distance.coerceAtMost(88f).toLong()
            animation.interpolator = DecelerateInterpolator(1.6f)
            animation.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (view.getTag(RETURN_TAG) === animation) view.setTag(RETURN_TAG, null)
                }
            })
            view.setTag(RETURN_TAG, animation)
            animation.start()
        }
    }

    fun install() {
        if (context.has("ai_chat_talker")) runCatching { ChatFooterBinding.install(context) }
                .onFailure { XLog.w("X/Swipe", "输入栏绑定未就绪") }
        ChatMenuHost.onBind(context) { row, _ ->
            (row?.getTag(RETURN_TAG) as? ObjectAnimator)?.end()
            active?.takeIf { it.row.get() === row }?.let { it.gesture.cancel(); it.reset() }
        }
        for (name in listOf("androidx.recyclerview.widget.RecyclerView", "android.support.v7.widget.RecyclerView")) {
            val type = Reflect.classOf(name, context.loader) ?: continue
            val intercept = Reflect.methodOrNull(type, "onInterceptTouchEvent", MotionEvent::class.java) ?: continue
            val touch = Reflect.methodOrNull(type, "onTouchEvent", MotionEvent::class.java) ?: continue
            val handler = XposedInterface.Hooker { chain ->
                val list = chain.getThisObject() as? ViewGroup
                val event = chain.getArgs().firstOrNull() as? MotionEvent
                val consumed = list != null && event != null && runCatching { dispatch(list, event) }.getOrElse {
                    clear()
                    XLog.w("X/Swipe", "手势已取消：${XLog.errorType(it)}")
                    false
                }
                if (consumed) true else chain.proceed()
            }
            if (context.hooks.optionalHook(touch, handler, "x.repeat.touch.$name") != null) {
                context.hooks.optionalHook(intercept, handler, "x.repeat.intercept.$name")
            }
        }
    }

    private fun clear(animated: Boolean = false) {
        val previous = active
        active = null
        previous?.reset(animated)
    }

    private fun begin(list: ViewGroup, event: MotionEvent) {
        if (active?.list?.get() === list) clear()
        val edge = 24 * list.resources.displayMetrics.density
        if (event.x < edge || event.x > list.width - edge || event.pointerCount != 1) return
        for (index in list.childCount - 1 downTo 0) {
            val row = list.getChildAt(index)
            if (row.visibility != View.VISIBLE || event.x < row.x || event.x >= row.x + row.width ||
                    event.y < row.y || event.y >= row.y + row.height) continue
            val raw = binding.boundMessage(row) ?: return
            val quote = SwipeAction.QUOTE.enabled(config)
            val repeat = SwipeAction.REPEAT.enabled(config)
            if (!quote && !repeat) return
            val info = binding.read(raw) ?: return
            if (info.msgId <= 0 || info.talker.isNullOrBlank() || (info.type and 65535) !in 1..9998) return
            val canRepeat = repeat && RepeatLogic.accepts(info)
            if (!quote && !canRepeat) return
            clear()
            (row.getTag(RETURN_TAG) as? ObjectAnimator)?.end()
            active = Drag(list, row, info, event, SwipeGesture(quote, canRepeat))
            return
        }
    }

    private fun dispatch(list: ViewGroup, event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            begin(list, event)
            return false
        }
        val drag = active?.takeIf { it.list.get() === list } ?: return false
        val gesture = drag.gesture
        val row = drag.row.get()
        if (event.actionMasked == MotionEvent.ACTION_CANCEL || row == null || row.parent !== list) {
            clear(animated = row?.parent === list)
            return gesture.captured
        }
        if (event.pointerCount != 1 || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN ||
                !gesture.captured && event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()) {
            gesture.cancel()
        }
        val dx = (event.x - drag.x) / drag.density
        val dy = (event.y - drag.y) / drag.density
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val action = gesture.release(dx, dy)
            clear(animated = true)
            if (action != null) perform(row, drag.info, action)
            return gesture.captured
        }
        if (event.actionMasked == MotionEvent.ACTION_MOVE && !gesture.canceled) {
            val starting = !gesture.captured
            if (gesture.move(dx, dy) && !gesture.canceled) {
                if (starting) list.parent?.requestDisallowInterceptTouchEvent(true)
                row.translationX = drag.origin + SwipeGesture.displacement(dx) * drag.density
                val ready = abs(dx) >= SwipeGesture.THRESHOLD
                if (ready && !drag.ready) row.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                drag.ready = ready
            }
        }
        if (gesture.canceled) {
            if (gesture.captured) drag.reset(animated = true) else clear()
        }
        return gesture.captured
    }

    private fun perform(row: View, start: ChatBinding.MessageInfo, action: SwipeAction) {
        if (!action.enabled(config) || !row.isShown || !row.hasWindowFocus()) return
        val raw = binding.boundMessage(row) ?: return
        val info = binding.read(raw) ?: return
        if (raw !== start.raw || info.msgId != start.msgId || info.talker != start.talker ||
                info.type != start.type || info.content != start.content) return
        val root = row.rootView
        val known = ChatFooterBinding.visible(root)
        val footer = if (known.isEmpty()) findView(root) { it.javaClass.name == FOOTER }
                else known.singleOrNull { ChatFooterBinding.room(it) == info.talker }
        if (footer == null) {
            UiSupport.toast(row.context, "无法确认当前会话，已取消操作")
            return
        }
        val success = when (action) {
            SwipeAction.REPEAT -> RepeatLogic.perform(row, info, config)
            SwipeAction.QUOTE -> quote(footer, info)
        }
        if (success) XDiagnostics.hit(context.diagnostics, WeChatFeatures.REPEAT_MESSAGE.id)
        else UiSupport.toast(row.context, if (action == SwipeAction.QUOTE) "当前消息无法引用" else "当前消息无法复读")
    }

    private fun findView(view: View, matches: (View) -> Boolean): View? {
        if (view.visibility != View.VISIBLE) return null
        if (matches(view)) return view
        if (view is ViewGroup) for (i in view.childCount - 1 downTo 0) {
            findView(view.getChildAt(i), matches)?.let { return it }
        }
        return null
    }

    private fun quote(footer: View, info: ChatBinding.MessageInfo): Boolean {
        if (!NativeQuote.apply(footer, info, quoteMethod)) return false
        Reflect.invoke(footer, Reflect.methodUp(footer.javaClass, "setMsgQuoteRlVisibility", Integer.TYPE), View.VISIBLE)
        footer.requestLayout()
        footer.invalidate()
        footer.post {
            if (!footer.isShown || !footer.hasWindowFocus() ||
                    ChatFooterBinding.room(footer)?.let { it != info.talker } == true) return@post
            val current = Reflect.invoke(footer, Reflect.methodUp(footer.javaClass, "getLastQuoteMsgId")) as? Number
            if (current != null && current.toLong() != info.msgId) return@post
            val input = findView(footer) { it is EditText && it.isEnabled && it.isShown } as? EditText
                    ?: return@post
            runCatching {
                input.requestFocus()
                footer.requestLayout()
                footer.invalidate()
                if (input.hasFocus() && input.showSoftInputOnFocus) {
                    input.context.getSystemService(InputMethodManager::class.java)?.showSoftInput(input, 0)
                }
            }.onFailure { XLog.w("X/Swipe", "引用输入栏刷新失败：${XLog.errorType(it)}") }
        }
        return true
    }

    private companion object {
        const val RETURN_TAG = 0x7F0EFF06
        const val FOOTER = "com.tencent.mm.pluginsdk.ui.chat.ChatFooter"
    }
}

internal object NativeQuote {
    fun apply(footer: Any, info: ChatBinding.MessageInfo, method: Method?): Boolean {
        val setId = Reflect.methodUp(footer.javaClass, "setLastQuoteMsgId", java.lang.Long.TYPE)
        if (setId != null && !Reflect.isStatic(setId)) {
            val setInfo = Reflect.methodUp(footer.javaClass, "setLastQuoteMsgInfo", info.raw.javaClass)
                    ?: Reflect.methodByCount(footer.javaClass, "setLastQuoteMsgInfo", 1)
            if (setInfo != null && !Reflect.isStatic(setInfo) && setInfo.parameterTypes[0].isInstance(info.raw)) {
                val bound = runCatching {
                    setInfo.invoke(footer, info.raw)
                    setId.invoke(footer, info.msgId)
                }.isSuccess
                if (bound) return true
            }
        }
        if (method != null && method.declaringClass.isInstance(footer) && !Reflect.isStatic(method) &&
                method.returnType == Void.TYPE && method.parameterTypes.let {
                    it.size == 3 && it[0] == String::class.java && it[1] == java.lang.Long.TYPE && !it[2].isPrimitive
                }) {
            return runCatching {
                method.isAccessible = true
                val type = method.parameterTypes[2]
                val message = info.raw.takeIf { type != Any::class.java && type.isInstance(it) }
                method.invoke(footer, info.talker, info.msgId, message)
            }.isSuccess
        }
        return false
    }
}
