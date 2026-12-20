package org.fcitx.fcitx5.android.input.ai

import android.content.Context
import android.os.Build
import android.os.UserManager
import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import javax.net.ssl.HttpsURLConnection

fun EditorInfo.allowsAi(): Boolean {
    val variation = inputType and InputType.TYPE_MASK_VARIATION
    return when (inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_TEXT -> variation != InputType.TYPE_TEXT_VARIATION_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        InputType.TYPE_CLASS_NUMBER -> variation != InputType.TYPE_NUMBER_VARIATION_PASSWORD
        InputType.TYPE_NULL -> false
        else -> true
    }
}

enum class AiAction(val label: String, val instruction: String) {
    Polish("润色", "润色原文，使表达自然流畅，保留原意与语气。"),
    Expand("扩写", "合理展开原文的要点，不编造事实。"),
    Shorten("缩写", "精简原文，保留关键信息。"),
    Translate("翻译", "将中文译成英文，其他语言译成简体中文。"),
    Continue("续写", "按原文风格续写一段，只输出新增内容。"),
    Formal("换正式", "改写为正式、得体的书面语。"),
    Classical("换文言", "保留原意，改写为自然凝练的文言文。"),
    Draft("帮写", "根据用户的一句话想法，写一段完整、自然、可以直接发送的正文，不虚构具体事实。")
}

class AiClient(val base: String, val model: String, val key: String) {
    companion object {
        private fun preferences(context: Context) =
            context.getSharedPreferences("naiwa_ai", Context.MODE_PRIVATE)

        fun load(context: Context): AiClient? {
            if (Build.VERSION.SDK_INT >= 24 &&
                context.getSystemService(UserManager::class.java)?.isUserUnlocked != true
            ) return null
            val prefs = preferences(context)
            return AiClient(
                prefs.getString("base", "https://api.minimaxi.com/v1").orEmpty(),
                prefs.getString("model", "MiniMax-M4").orEmpty(),
                prefs.getString("key", "").orEmpty()
            )
        }
    }

    private fun endpoint() = URI(base.trimEnd('/') + "/chat/completions").also {
        require(it.scheme.equals("https", true) && !it.host.isNullOrBlank() &&
            it.userInfo == null && it.rawQuery == null && it.rawFragment == null)
    }.toURL()

    fun save(context: Context): Boolean {
        if (runCatching { endpoint() }.isFailure || model.isBlank() || key.any { it.isISOControl() }) return false
        preferences(context).edit().putString("base", base).putString("model", model)
            .putString("key", key).apply()
        return true
    }

    suspend fun generate(action: AiAction, text: String): String = withContext(Dispatchers.IO) {
        fun message(role: String, content: String) = JSONObject().put("role", role).put("content", content)
        val prompt = "你是奶蛙输入法的写作助手。${action.instruction}仅输出结果正文，不加标题、解释、引号或思考过程。"
        val messages = JSONArray().put(message("system", prompt)).put(message("user", text))
        val body = JSONObject().put("model", model).put("messages", messages).toString()
        val connection = endpoint().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 45000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toByteArray()) }
            if (connection.responseCode !in 200..299) throw IOException()
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val result = JSONObject(response).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").get("content") as String
            result.substringAfterLast("</think>").trim().also { require(it.isNotEmpty()) }
        } finally {
            connection.disconnect()
        }
    }
}
