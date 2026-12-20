package org.fcitx.fcitx5.android.input.ai

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputConnection
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fcitx.fcitx5.android.input.dependency.inputMethodService
import org.fcitx.fcitx5.android.input.dependency.inputView
import org.fcitx.fcitx5.android.input.dependency.theme
import org.fcitx.fcitx5.android.input.keyboard.KeyboardWindow
import org.fcitx.fcitx5.android.input.wm.InputWindow
import org.fcitx.fcitx5.android.input.wm.InputWindowManager
import org.fcitx.fcitx5.android.utils.pressHighlightDrawable
import org.mechdancer.dependency.manager.must
import splitties.dimensions.dp

class AiWindow(private val idea: String? = null) : InputWindow.ExtendedInputWindow<AiWindow>() {
    override val title = "AI 写作"
    private val service by manager.inputMethodService()
    private val inputView by manager.inputView()
    private val windows: InputWindowManager by manager.must()
    private val theme by manager.theme()
    private lateinit var panel: LinearLayout
    private var job: Job? = null

    override fun onCreateView(): View {
        panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val inset = context.dp(8)
            setPadding(inset, inset, inset, inset)
            setBackgroundColor(theme.keyboardColor)
        }
        return panel
    }

    override fun onAttached() {
        if (idea == null) menu() else generate(AiAction.Draft)
    }

    override fun onDetached() {
        job?.cancel()
    }

    private fun row(expand: Boolean = false) = LinearLayout(context).also {
        val params = if (expand) LayoutParams(-1, 0, 1f) else LayoutParams(-1, context.dp(50))
        panel.addView(it, params)
    }

    private fun LinearLayout.action(label: String, primary: Boolean = false, click: () -> Unit) {
        val button = TextView(context).apply {
            text = label
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(if (primary) theme.accentKeyTextColor else theme.keyTextColor)
            background = GradientDrawable().apply {
                cornerRadius = context.dp(10).toFloat()
                setColor(if (primary) theme.accentKeyBackgroundColor else theme.keyBackgroundColor)
            }
            foreground = pressHighlightDrawable(theme.keyPressHighlightColor)
            setOnClickListener { click() }
        }
        val gap = context.dp(4)
        addView(button, LayoutParams(0, -1, 1f).apply { setMargins(gap, gap, gap, gap) })
    }

    private fun menu() {
        panel.removeAllViews()
        panel.addView(TextView(context).apply {
            text = "发送光标前最多 500 字至 AI · 帮写仅发送想法"
            gravity = Gravity.CENTER
            textSize = 12f
            setTextColor(theme.altKeyTextColor)
        })
        AiAction.entries.chunked(4).forEach { group ->
            val buttons = row(true)
            group.forEach { action ->
                buttons.action(action.label, action == AiAction.Draft) {
                    if (action == AiAction.Draft) {
                        inputView.draftRow.start()
                        windows.attachWindow(KeyboardWindow)
                    } else generate(action)
                }
            }
        }
    }

    private fun message(value: String): LinearLayout {
        panel.removeAllViews()
        val output = TextView(context).apply {
            textSize = 17f
            text = value
            setTextColor(theme.keyTextColor)
            val inset = context.dp(10)
            setPadding(inset, inset, inset, inset)
        }
        panel.addView(ScrollView(context).apply { addView(output) }, LayoutParams(-1, 0, 1f))
        return row()
    }

    private fun cancel() {
        job?.cancel()
        windows.attachWindow(KeyboardWindow)
    }

    private fun errorMessage(value: String) {
        message(value).apply {
            action("返回") { menu() }
            action("取消") { cancel() }
        }
    }

    private suspend fun readSource(connection: InputConnection) = withContext(Dispatchers.IO) {
        val text = connection.getTextBeforeCursor(500, 0)?.toString().orEmpty().takeLast(500)
        if (text.firstOrNull()?.isLowSurrogate() == true) text.drop(1) else text
    }

    private fun generate(task: AiAction) {
        val client = AiClient.load(context)
        if (client == null || client.key.isBlank()) return errorMessage("请先在虚拟键盘设置填写 API Key")
        val connection = service.currentInputConnection ?: return errorMessage("无法连接输入框")
        val position = service.aiCursor
        if (!service.aiAllowed || position == null || position < 0) return errorMessage("请将光标放在正文后再试")
        message("正在生成…").action("取消") { cancel() }
        job = service.lifecycleScope.launch {
            try {
                val source = readSource(connection)
                if (task != AiAction.Draft && source.isBlank()) {
                    return@launch errorMessage("光标前没有可处理的文字")
                }
                val prompt = if (task == AiAction.Draft) requireNotNull(idea) else source
                if (!service.aiAllowed || service.currentInputConnection !== connection ||
                    service.aiCursor != position
                ) return@launch errorMessage("输入框或光标已改变，请重新生成")
                val result = client.generate(task, prompt)
                message(result).apply {
                    action("替换", true) { applyResult(connection, position, source, result, true) }
                    action("插入") { applyResult(connection, position, source, result, false) }
                    action("取消") { cancel() }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errorMessage("生成失败，请检查网络、接口地址、模型和 API Key")
            }
        }
    }

    private fun applyResult(connection: InputConnection, position: Int, source: String, result: String, replace: Boolean) {
        message("正在确认原文…").action("取消") { cancel() }
        job = service.lifecycleScope.launch {
            try {
                if (readSource(connection) != source || service.aiCursor != position ||
                    position < source.length || !service.aiAllowed || service.currentInputConnection !== connection
                ) return@launch errorMessage("原文或光标已改变，请重新生成")
                connection.beginBatchEdit()
                val success = try {
                    (!replace || source.isEmpty() || connection.setSelection(position - source.length, position)) &&
                        connection.commitText(result, 1)
                } finally {
                    connection.endBatchEdit()
                }
                if (success) windows.attachWindow(KeyboardWindow) else errorMessage("输入框不支持此操作")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errorMessage("无法写入，请检查输入框状态")
            }
        }
    }
}
