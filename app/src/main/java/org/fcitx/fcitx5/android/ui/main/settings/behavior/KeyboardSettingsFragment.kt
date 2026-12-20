/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2023 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.ui.main.settings.behavior

import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import org.fcitx.fcitx5.android.data.prefs.AppPrefs
import org.fcitx.fcitx5.android.input.ai.AiClient
import splitties.dimensions.dp
import org.fcitx.fcitx5.android.data.prefs.ManagedPreferenceFragment

class KeyboardSettingsFragment : ManagedPreferenceFragment(AppPrefs.getInstance().keyboard) {
    override fun onPreferenceUiCreated(screen: PreferenceScreen) {
        screen.addPreference(Preference(screen.context).apply {
            title = "AI 写作设置"
            summary = "HTTPS 接口、模型与 API Key · 仅在主动生成时发送文字"
            order = -1
            setOnPreferenceClickListener {
                showAiSettings()
                true
            }
        })
    }

    private fun showAiSettings() {
        val context = requireContext()
        val config = AiClient.load(context) ?: return
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), 0, context.dp(20), 0)
        }
        fun field(label: String, value: String, variation: Int) = EditText(context).apply {
            hint = label
            inputType = InputType.TYPE_CLASS_TEXT or variation or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            setText(value)
            form.addView(this)
        }
        val base = field("HTTPS 接口地址", config.base, InputType.TYPE_TEXT_VARIATION_URI)
        val model = field("模型", config.model, InputType.TYPE_TEXT_VARIATION_NORMAL)
        val key = field("API Key", config.key, InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val dialog = AlertDialog.Builder(context).setTitle("AI 写作设置")
            .setMessage("请仅使用可信接口。生成时会向该地址发送密钥和光标前最多 500 字，帮写仅发送想法。")
            .setView(form).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val updated = AiClient(base.text.toString().trim(), model.text.toString().trim(), key.text.toString().trim())
            if (updated.save(context)) dialog.dismiss()
            else Toast.makeText(context, "请检查 HTTPS 地址、模型和密钥", Toast.LENGTH_SHORT).show()
        }
    }
}
