package org.fcitx.fcitx5.android.input.ai

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.utils.pressHighlightDrawable
import splitties.dimensions.dp

class DraftRow(context: Context, theme: Theme, private val finish: (String?) -> Unit) : LinearLayout(context) {
    private var idea = ""
    private var composing = ""
    val active get() = visibility == VISIBLE

    private val line = TextView(context).apply {
        hint = "输入一句想法…"
        setHintTextColor(theme.altKeyTextColor)
        setTextColor(theme.keyTextColor)
        gravity = Gravity.CENTER_VERTICAL
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.START
    }

    init {
        id = View.generateViewId()
        visibility = GONE
        setBackgroundColor(theme.keyBackgroundColor)
        setPadding(context.dp(12), 0, 0, 0)
        addView(line, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        fun action(label: String, click: () -> Unit) {
            addView(TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                setTextColor(theme.keyTextColor)
                background = pressHighlightDrawable(theme.keyPressHighlightColor)
                setOnClickListener { click() }
            }, context.dp(56), LayoutParams.MATCH_PARENT)
        }
        action("取消") { clearDraft(); finish(null) }
        action("生成") { submit() }
    }

    fun start() {
        visibility = VISIBLE
    }

    fun clearDraft() {
        visibility = GONE
        idea = ""
        preedit("")
    }

    fun commit(value: String) {
        idea += value.replace('\n', ' ')
        preedit("")
    }

    fun preedit(value: String) {
        composing = value
        line.text = idea + composing
    }

    fun backspace(count: Int = 1) {
        val length = idea.codePointCount(0, idea.length)
        idea = idea.substring(0, idea.offsetByCodePoints(idea.length, -count.coerceIn(0, length)))
        line.text = idea + composing
    }

    fun submit() {
        if (composing.isNotEmpty() || idea.isBlank()) {
            Toast.makeText(context, "请输入想法并确认候选词", Toast.LENGTH_SHORT).show()
            return
        }
        val prompt = idea.trim()
        clearDraft()
        finish(prompt)
    }
}
