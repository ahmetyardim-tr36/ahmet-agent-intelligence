package com.ahmet.agentintelligence

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object GeminiRouter {
    val MODELS = listOf(
        "gemini-4-hydrogen",
        "gemini-3.5-flash-lite",
        "gemini-3.8-flash",
        "gemini-3.6-flash",
        "gemini-4-neon",
        "gemini-4-carbon"
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    data class RouteResult(val keyIndex: Int, val model: String, val json: JSONObject)

    fun callWithFallback(
        apiKeys: List<String>,
        systemPrompt: String,
        userPrompt: String,
        imageBase64: String? = null,
        temperature: Double = 0.65
    ): Result<RouteResult> {
        if (apiKeys.isEmpty()) return Result.failure(Exception("API anahtarı yok."))
        val errors = mutableListOf<String>()
        apiKeys.forEachIndexed { keyIdx, apiKey ->
            for (model in MODELS) {
                try {
                    val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
                    val parts = JSONArray().apply {
                        put(JSONObject().put("text", userPrompt))
                        if (!imageBase64.isNullOrBlank()) {
                            put(JSONObject().apply {
                                put("inlineData", JSONObject().apply {
                                    put("mimeType", "image/jpeg")
                                    put("data", imageBase64)
                                })
                            })
                        }
                    }
                    val payload = JSONObject().apply {
                        put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
                        put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
                        put("generationConfig", JSONObject().apply {
                            put("responseMimeType", "application/json")
                            put("temperature", temperature)
                            put("maxOutputTokens", 8192)
                        })
                    }
                    val req = Request.Builder().url(url).post(payload.toString().toRequestBody("application/json".toMediaType())).build()
                    client.newCall(req).execute().use { resp ->
                        val bodyStr = resp.body?.string() ?: ""
                        if (!resp.isSuccessful) { errors.add("K${keyIdx + 1}/$model:${resp.code}"); return@use }
                        val text = JSONObject(bodyStr).getJSONArray("candidates").getJSONObject(0)
                            .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                            .trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
                        return Result.success(RouteResult(keyIdx + 1, model, JSONObject(text)))
                    }
                } catch (e: Exception) {
                    errors.add("K${keyIdx + 1}/$model:${e.message}")
                }
            }
        }
        return Result.failure(Exception("Tüm anahtar ve modeller başarısız:\n" + errors.takeLast(6).joinToString("\n")))
    }
}
