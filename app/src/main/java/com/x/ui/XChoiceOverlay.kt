package com.x.ui

import android.annotation.SuppressLint
import android.app.Activity
import androidx.compose.runtime.*

object XChoiceOverlay {
    internal data class Choice(val id: String, val title: String, val summary: String = "", val group: String = "")

    private class Session(val mount: OverlayMount) {
        var visible by mutableStateOf(true)
        var after: (() -> Unit)? = null
    }

    @SuppressLint("StaticFieldLeak")
    private var showing: Session? = null
    internal fun isShowing(): Boolean = showing != null

    internal fun search(activity: Activity, title: String, choices: List<Choice>, selected: String = "", picker: (String) -> Unit) =
            select(activity, title, choices, setOf(selected), false, 1) { it.firstOrNull()?.let(picker) }

    private fun select(activity: Activity, title: String, choices: List<Choice>, selected: Set<String>, multiple: Boolean,
                       max: Int, picker: (Set<String>) -> Unit) {
        launch(activity) { session ->
            XSelectionDialog(session.visible, title, choices, selected, multiple, max,
                    onSelect = { value -> session.after = { picker(value) } },
                    onDismiss = { session.visible = false }, onDismissFinished = { finish(session) })
        }
    }

    fun interface Picker { fun onPick(index: Int) }

    @JvmStatic
    @JvmOverloads
    fun show(activity: Activity, title: String, choices: List<String>, selectedIndex: Int = -1, picker: Picker) {
        if (choices.isEmpty()) return
        launch(activity) { session ->
            XSelectionDialog(session.visible, title, choices.mapIndexed { index, label -> Choice(index.toString(), label) },
                    setOf(selectedIndex.toString()), searchable = false,
                    onSelect = { values -> values.firstOrNull()?.toIntOrNull()?.let { index -> session.after = { picker.onPick(index) } } },
                    onDismiss = { session.visible = false }, onDismissFinished = { finish(session) })
        }
    }

    private fun launch(activity: Activity, content: @Composable (Session) -> Unit) {
        showing?.let { current -> dismiss(current) { launch(activity, content) }; return }
        if (activity.isFinishing || activity.isDestroyed) return
        val mount = OverlayMount.create(activity) ?: return
        val session = Session(mount)
        showing = session
        mount.attach()
        mount.setThemedContent(activity) { content(session) }
    }

    @JvmStatic
    fun dismiss() { showing?.let { dismiss(it) } }

    private fun dismiss(session: Session, after: (() -> Unit)? = null) {
        if (showing !== session) return
        session.after = after
        session.visible = false
    }

    private fun finish(session: Session) {
        if (showing !== session || session.visible) return
        session.mount.postAfterDetach {
            if (showing !== session || session.visible) return@postAfterDetach
            showing = null
            session.mount.detach()
            if (!session.mount.activity.isFinishing && !session.mount.activity.isDestroyed) session.after?.invoke()
            com.x.diagnostics.AdaptationCheck.retryPending()
        }
    }
}
