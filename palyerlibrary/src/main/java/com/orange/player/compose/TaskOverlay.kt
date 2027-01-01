package com.orange.player.compose

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

internal data class CitrusConfirmation(val title: String, val text: String, val confirm: String, val action: Runnable)

/** 任务回调持有的轻量句柄，不创建新的播放器或原生窗口。 */
class CitrusTaskProgress internal constructor(private val player: CitrusPlayer) {
    private val handler = Handler(Looper.getMainLooper())
    internal var title by mutableStateOf("")
    internal var hint by mutableStateOf("")
    internal var progress by mutableIntStateOf(0)
    internal var failed by mutableStateOf(false)
    private var cancelable = false
    private var cancel: Runnable? = null
    @Volatile private var closed = false
    fun setCancelable(value: Boolean, callback: Runnable?) = update { cancelable = value; cancel = callback }
    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else handler.post { action() }
    }
    private fun update(action: () -> Unit) = onMain { if (!player.disposed && !closed) action() }
    fun show(title: String, hint: String?) = update {
        this.title = title; this.hint = hint.orEmpty()
        if (this !in player.tasks) player.tasks.add(this)
    }
    fun setProgress(value: Int, status: String?) = update {
        progress = value.coerceIn(0, 100)
        if (status != null) hint = status
    }
    fun complete(text: String) = update {
        progress = 100; hint = text
        handler.postDelayed({ dismiss() }, 500)
    }
    fun fail(title: String, error: String?) = update {
        this.title = title; hint = error.orEmpty(); failed = true
    }
    fun isShowing() = this in player.tasks
    internal fun requestClose() {
        if (failed || cancelable) { if (!failed) cancel?.run(); dismiss() }
    }
    fun dismiss() {
        closed = true
        onMain {
            handler.removeCallbacksAndMessages(null)
            player.tasks.remove(this)
            cancel = null
        }
    }
    internal val canClose get() = failed || cancelable
}

@Composable
internal fun TaskOverlay(p: CitrusPlayer) {
    val confirmation = p.confirmation
    val task = p.tasks.lastOrNull()
    if (p.inPip || p.disposed || (confirmation == null && task == null)) return
    Dialog(onDismissRequest = {
        if (confirmation != null) p.confirmation = null else task?.requestClose()
    }) {
        Column(Modifier.widthIn(max = 400.dp).fillMaxWidth()
            .background(Paper, RoundedCornerShape(24.dp)).verticalScroll(rememberScrollState()).padding(22.dp)) {
            if (confirmation != null) {
                Label(confirmation.title, 20, Night)
                Label(confirmation.text, 14, Ash, lines = 12, modifier = Modifier.padding(vertical = 14.dp))
                ActionButton(confirmation.confirm) { p.confirmation = null; confirmation.action.run() }
                ActionButton("取消") { p.confirmation = null }
            } else if (task != null) {
                Label(task.title, 20, Night)
                Label(if (task.failed) "未完成" else "${task.progress}%", 28, Tangerine, modifier = Modifier.padding(vertical = 12.dp))
                Label(task.hint, 14, Ash, lines = 12)
                if (task.canClose) ActionButton(if (task.failed) "关闭" else "收起 / 取消") { task.requestClose() }
            }
        }
    }
}
