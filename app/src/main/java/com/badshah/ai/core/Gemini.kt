package com.badshah.ai.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Online brain. User sirf API key daalta hai - model ka naam kabhi nahi poochha jaata.
 * Jo model chal jaaye usse yaad rakha jaata hai; na chale to agla model apne aap try hota hai.
 */
object Gemini {
    private val MODELS = listOf(
        "gemini-2.5-flash",
        "gemini-flash-latest",
        "gemini-2.0-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.0-flash-lite"
    )

    @Volatile private var working: String? = null

    private class Resp(val code: Int, val body: String)

    /** Pasted key ke aas-paas ke space / newline / quotes hata deta hai. */
    fun cleanKey(k: String): String = k.trim().trim('"', '\'', '`').filter { !it.isWhitespace() }

    /** [history] = (fromUser, text) purani baatein; [question] = abhi ka sawal. */
    fun ask(rawKey: String, history: List<Pair<Boolean, String>>, question: String, system: String): String {
        val key = cleanKey(rawKey)
        if (key.isEmpty()) return "Gemini key khali hai. Settings mein key daaliye."
        val contents = buildContents(history, question)
        val order = (listOfNotNull(working) + MODELS).distinct()
        var last = "Gemini se jawab nahi mila."
        for (model in order) {
            val r = try {
                call(key, model, contents, system)
            } catch (e: Exception) {
                last = "Internet ya Gemini connection mein dikkat (${e.javaClass.simpleName})."
                continue
            }
            if (r.code in 200..299) {
                val text = parse(r.body)
                if (text != null) { working = model; return text }
                last = "Gemini ne is sawal ka jawab nahi diya (blocked ya khali)."
                continue
            }
            val msg = errMessage(r.body)
            when {
                // key hi galat / band: koi bhi model chalega nahi, turant bata do
                r.code == 401 || r.code == 403 ||
                    (r.code == 400 && msg.contains("API key", true)) ->
                    return "Gemini key sahi nahi hai ya is key par Gemini API chalu nahi hai. Settings mein key dobara paste kijiye. ($msg)"
                r.code == 429 -> { last = "Gemini ki free limit abhi poori ho gayi hai, thodi der baad try kijiye."; continue }
                else -> { last = "Gemini error ${r.code}: $msg"; continue }
            }
        }
        return last
    }

    private fun buildContents(history: List<Pair<Boolean, String>>, question: String): JSONArray {
        // Gemini ko user/model ki baari-baari wali list chahiye, pehla user hona chahiye
        val turns = ArrayList<Pair<String, String>>()
        fun add(role: String, text: String) {
            if (text.isBlank()) return
            if (turns.isNotEmpty() && turns.last().first == role) {
                turns[turns.lastIndex] = role to (turns.last().second + "\n" + text)
            } else turns.add(role to text)
        }
        history.forEach { (user, t) -> add(if (user) "user" else "model", t.take(800)) }
        while (turns.isNotEmpty() && turns.first().first != "user") turns.removeAt(0)
        add("user", question)
        val arr = JSONArray()
        turns.forEach { (role, text) ->
            arr.put(JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", text))))
        }
        return arr
    }

    private fun call(key: String, model: String, contents: JSONArray, system: String): Resp {
        val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10000
            conn.readTimeout = 30000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("x-goog-api-key", key)
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", contents)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val txt = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return Resp(code, txt)
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(body: String): String? = try {
        val parts = JSONObject(body).optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts")
        val sb = StringBuilder()
        if (parts != null) for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            if (p.optBoolean("thought", false)) continue
            sb.append(p.optString("text", ""))
        }
        sb.toString().trim().ifEmpty { null }
    } catch (e: Exception) {
        null
    }

    private fun errMessage(body: String): String = try {
        JSONObject(body).optJSONObject("error")?.optString("message").orEmpty().take(160)
    } catch (e: Exception) {
        body.take(120)
    }
}
