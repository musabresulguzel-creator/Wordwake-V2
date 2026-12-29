package com.wordwake.app

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/** Lightweight MyMemory client with a local response cache. */
object TranslatorEngine {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun translate(
        context: android.content.Context,
        text: String,
        sourceLanguage: String,
        targetLanguage: String,
        callback: (Result<String>) -> Unit
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) {
            callback(Result.failure(IllegalArgumentException("Çevrilecek metin boş.")))
            return
        }
        if (cleanText.length > 450) {
            callback(Result.failure(IllegalArgumentException("Şimdilik en fazla 450 karakter çevirebilirsin.")))
            return
        }

        val prefs = context.applicationContext.getSharedPreferences("wordwake_translate_cache", android.content.Context.MODE_PRIVATE)
        val cacheKey = "${sourceLanguage}_${targetLanguage}_${cleanText.lowercase().hashCode()}"
        prefs.getString(cacheKey, null)?.takeIf { it.isNotBlank() }?.let {
            callback(Result.success(it))
            return
        }

        executor.execute {
            val result = try {
                val query = URLEncoder.encode(cleanText, "UTF-8")
                val pair = URLEncoder.encode("$sourceLanguage|$targetLanguage", "UTF-8")
                val connection = (URL("https://api.mymemory.translated.net/get?q=$query&langpair=$pair").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12000
                    readTimeout = 15000
                    setRequestProperty("User-Agent", "WordWake-Android")
                }
                try {
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    if (code !in 200..299) error("Çeviri sunucusu HTTP $code")
                    val json = JSONObject(body)
                    val translated = json.optJSONObject("responseData")?.optString("translatedText").orEmpty().trim()
                    if (translated.isBlank()) error("Çeviri alınamadı. Biraz sonra tekrar dene.")
                    prefs.edit().putString(cacheKey, translated).apply()
                    Result.success(translated)
                } finally {
                    connection.disconnect()
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
            mainHandler.post { callback(result) }
        }
    }
}
