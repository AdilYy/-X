package com.x.ui

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.view.ViewGroup
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.BackEventCompat
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInput
import androidx.navigationevent.findViewTreeNavigationEventDispatcherOwner
import androidx.navigationevent.setViewTreeNavigationEventDispatcherOwner
import androidx.navigationevent.toNavigationEvent
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.x.config.XSettings
import com.x.core.XLog

/** 系统预测返回进度支持。 */
internal val supportsPredictiveBack: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

internal class OverlayMount private constructor(
        val activity: Activity,
        private val decor: ViewGroup,
        val container: FrameLayout,
        private val withBackPressed: Boolean,
        private val withNavigation: Boolean
) : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner,
        OnBackPressedDispatcherOwner, NavigationEventDispatcherOwner {

    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()
    private val backDispatcher = OnBackPressedDispatcher()
    private val navigationDispatcher = NavigationEventDispatcher()
    private var directBackInput: DirectNavigationEventInput? = null
    private var platformBackInput: PlatformOverlayBackInput? = null
    private var platformBackActivity: Activity? = null
    private var predictiveBackEnabled = false
    private var legacyPredictiveBackStarted = false
    private var legacyBackCallback: OnBackPressedCallback? = null

    private var previousLifecycle: LifecycleOwner? = null
    private var previousSavedState: SavedStateRegistryOwner? = null
    private var previousViewModel: ViewModelStoreOwner? = null
    private var previousNavigation: NavigationEventDispatcherOwner? = null
    private var previousBack: OnBackPressedDispatcherOwner? = null

    override val lifecycle: Lifecycle get() = registry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry
    override val onBackPressedDispatcher: OnBackPressedDispatcher get() = backDispatcher
    override val navigationEventDispatcher: NavigationEventDispatcher get() = navigationDispatcher

    val composeView = ComposeView(activity).apply {
        // composition 跟随 lifecycle 释放，不跟随视图 attach 状态。
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setViewTreeLifecycleOwner(this@OverlayMount)
        setViewTreeSavedStateRegistryOwner(this@OverlayMount)
        setViewTreeViewModelStoreOwner(this@OverlayMount)
        if (withNavigation) {
            setViewTreeNavigationEventDispatcherOwner(this@OverlayMount)
        }
        if (withBackPressed) {
            setViewTreeOnBackPressedDispatcherOwner(this@OverlayMount)
        }
    }

    fun attach() {
        if (container.parent != null) return
        container.addView(composeView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        // 记录宿主原有的 owner，只补空缺。
        previousLifecycle = decor.findViewTreeLifecycleOwner()
        previousSavedState = decor.findViewTreeSavedStateRegistryOwner()
        previousViewModel = decor.findViewTreeViewModelStoreOwner()
        previousNavigation = if (withNavigation) {
            decor.findViewTreeNavigationEventDispatcherOwner()
        } else {
            null
        }
        previousBack = if (withBackPressed) {
            decor.findViewTreeOnBackPressedDispatcherOwner()
        } else {
            null
        }
        if (previousLifecycle == null) decor.setViewTreeLifecycleOwner(this)
        if (previousSavedState == null) decor.setViewTreeSavedStateRegistryOwner(this)
        if (previousViewModel == null) decor.setViewTreeViewModelStoreOwner(this)
        if (withNavigation && previousNavigation == null) {
            decor.setViewTreeNavigationEventDispatcherOwner(this)
        }
        if (withBackPressed && previousBack == null) {
            decor.setViewTreeOnBackPressedDispatcherOwner(this)
        }
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
        registry.currentState = Lifecycle.State.RESUMED
        decor.addView(container, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    fun enableBackPipeline() {
        if (directBackInput != null) return
        val direct = DirectNavigationEventInput()
        navigationDispatcher.addInput(direct)
        directBackInput = direct
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackStarted(backEvent: BackEventCompat) {
                legacyPredictiveBackStarted = predictiveBackEnabled
                if (legacyPredictiveBackStarted) direct.backStarted(backEvent.toNavigationEvent())
            }

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                if (legacyPredictiveBackStarted) direct.backProgressed(backEvent.toNavigationEvent())
            }

            override fun handleOnBackCancelled() {
                if (legacyPredictiveBackStarted) direct.backCancelled()
                legacyPredictiveBackStarted = false
            }

            override fun handleOnBackPressed() {
                direct.backCompleted()
                legacyPredictiveBackStarted = false
            }
        }
        backDispatcher.addCallback(this, callback)
        legacyBackCallback = callback
    }

    fun setPredictiveBackEnabled(enabled: Boolean) {
        if (predictiveBackEnabled == enabled) return
        predictiveBackEnabled = enabled
        if (!enabled) {
            if (legacyPredictiveBackStarted) directBackInput?.backCancelled()
            legacyPredictiveBackStarted = false
            if (Build.VERSION.SDK_INT >= 33) platformBackInput?.cancelPrediction()
        }
    }

    fun setPlatformBackActivity(target: Activity?) {
        if (platformBackActivity === target && platformBackInput != null) {
            if (Build.VERSION.SDK_INT >= 33) platformBackInput?.retryRegistration()
            return
        }
        platformBackInput?.let(navigationDispatcher::removeInput)
        platformBackInput = null
        platformBackActivity = target
        if (Build.VERSION.SDK_INT < 33 || target == null || target.isFinishing || target.isDestroyed) return
        var input: PlatformOverlayBackInput? = null
        runCatching {
            val created = PlatformOverlayBackInput(target.onBackInvokedDispatcher) { predictiveBackEnabled }
            input = created
            navigationDispatcher.addInput(created)
            platformBackInput = created
        }.onFailure { failure ->
            input?.let { runCatching { navigationDispatcher.removeInput(it) } }
            XLog.e("X/OverlayBack", "注册返回输入失败：${target.javaClass.name}", failure)
        }
    }

    fun detach() {
        platformBackInput?.let(navigationDispatcher::removeInput)
        platformBackInput = null
        platformBackActivity = null
        directBackInput?.let(navigationDispatcher::removeInput)
        directBackInput = null
        legacyBackCallback?.remove()
        legacyBackCallback = null
        runCatching { composeView.disposeComposition() }
        runCatching { (container.parent as? ViewGroup)?.removeView(container) }
        container.removeAllViews()
        if (decor.findViewTreeLifecycleOwner() === this) {
            decor.setViewTreeLifecycleOwner(previousLifecycle)
        }
        if (decor.findViewTreeSavedStateRegistryOwner() === this) {
            decor.setViewTreeSavedStateRegistryOwner(previousSavedState)
        }
        if (decor.findViewTreeViewModelStoreOwner() === this) {
            decor.setViewTreeViewModelStoreOwner(previousViewModel)
        }
        if (withNavigation && decor.findViewTreeNavigationEventDispatcherOwner() === this) {
            decor.setViewTreeNavigationEventDispatcherOwner(previousNavigation)
        }
        if (withBackPressed && decor.findViewTreeOnBackPressedDispatcherOwner() === this) {
            if (previousBack != null) {
                decor.setViewTreeOnBackPressedDispatcherOwner(requireNotNull(previousBack))
            } else {
                decor.setTag(androidx.activity.R.id.view_tree_on_back_pressed_dispatcher_owner, null)
            }
        }
        previousLifecycle = null
        previousSavedState = null
        previousViewModel = null
        previousNavigation = null
        previousBack = null
        registry.currentState = Lifecycle.State.DESTROYED
        store.clear()
    }

    fun isAttachedTo(target: Activity): Boolean =
            container.parent != null && container.parent === target.window?.decorView

    fun postAfterDetach(action: Runnable) {
        main.post(action)
    }

    /** 系统返回输入与可选的手势预览。 */
    @RequiresApi(33)
    private class PlatformOverlayBackInput(
            private val dispatcher: OnBackInvokedDispatcher,
            private val predictiveEnabled: () -> Boolean
    ) : NavigationEventInput() {
        private var enabled = false
        private var registered = false
        private var predicting = false
        private var retryCount = 0
        private val retry = Runnable { updateRegistration() }
        private val callback = if (Build.VERSION.SDK_INT >= 34) animationCallback() else {
            OnBackInvokedCallback { dispatchOnBackCompleted() }
        }

        override fun onHasEnabledHandlersChanged(hasEnabledHandlers: Boolean) {
            enabled = hasEnabledHandlers
            updateRegistration()
        }

        override fun onRemoved() {
            enabled = false
            main.removeCallbacks(retry)
            updateRegistration()
        }

        fun retryRegistration() {
            if (registered) return
            retryCount = 0
            main.removeCallbacks(retry)
            updateRegistration()
        }

        fun cancelPrediction() {
            if (!predicting) return
            predicting = false
            dispatchOnBackCancelled()
        }

        private fun updateRegistration() {
            if (enabled == registered) return
            runCatching {
                if (enabled) {
                    dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
                } else {
                    dispatcher.unregisterOnBackInvokedCallback(callback)
                }
                registered = enabled
                retryCount = 0
                main.removeCallbacks(retry)
            }.onFailure { failure ->
                XLog.e("X/OverlayBack", "系统返回回调${if (enabled) "注册" else "注销"}失败", failure)
                if (enabled && retryCount < 3) {
                    retryCount++
                    main.removeCallbacks(retry)
                    main.postDelayed(retry, 250L)
                }
            }
        }

        @RequiresApi(34)
        private fun animationCallback(): OnBackInvokedCallback = object : OnBackAnimationCallback {
            override fun onBackStarted(backEvent: BackEvent) {
                predicting = predictiveEnabled()
                if (predicting) dispatchOnBackStarted(backEvent.toNavigationEvent())
            }

            override fun onBackProgressed(backEvent: BackEvent) {
                if (predicting) dispatchOnBackProgressed(backEvent.toNavigationEvent())
            }

            override fun onBackCancelled() = cancelPrediction()

            override fun onBackInvoked() {
                dispatchOnBackCompleted()
                predicting = false
            }
        }
    }

    companion object {
        private val main = Handler(Looper.getMainLooper())

        fun create(
                activity: Activity,
                container: FrameLayout? = null,
                backPressed: Boolean = false,
                navigationOwner: Boolean = true
        ): OverlayMount? {
            if (activity.isFinishing || activity.isDestroyed) {
                return null
            }
            val decor = activity.window?.decorView as? ViewGroup ?: return null
            return OverlayMount(
                    activity, decor, container ?: FrameLayout(activity), backPressed, navigationOwner
            )
        }

        private const val MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT
    }
}

internal fun OverlayMount.setThemedContent(
        activity: Activity,
        content: @Composable () -> Unit
) {
    val preferences = activity.getSharedPreferences(XSettings.FILE_NAME, Context.MODE_PRIVATE)
    val themeMode = ThemeMode.from(preferences.getString(XSettings.KEY_THEME, null))
    composeView.setContent {
        XTheme(themeMode) { content() }
    }
}
