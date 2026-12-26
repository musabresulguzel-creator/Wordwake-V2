
package com.wordwake.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object WordStore {
    private const val PREFS = "wordwake_data"
    private const val KEY_SEEN = "seen_ids"
    private const val KEY_CURRENT = "current_id"
    private const val KEY_HISTORY = "history"
    private const val KEY_TRACKING = "tracking_enabled"
    private const val KEY_NOTIFICATION_ASKED = "notification_asked"
    private const val KEY_ONLINE_WORDS = "online_words"
    private const val KEY_LEVEL_FILTER = "level_filter"
    private val lock = Any()
    @Volatile private var cachedBaseWords: List<VocabWord>? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isTrackingEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TRACKING, true)

    fun setTrackingEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TRACKING, enabled).apply()
    }

    fun hasAskedNotificationPermission(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIFICATION_ASKED, false)

    fun setAskedNotificationPermission(context: Context) {
        prefs(context).edit().putBoolean(KEY_NOTIFICATION_ASKED, true).apply()
    }

    fun seenCount(context: Context): Int =
        prefs(context).getStringSet(KEY_SEEN, emptySet())?.size ?: 0

    private fun baseWords(context: Context): List<VocabWord> {
        cachedBaseWords?.let { return it }
        return synchronized(lock) {
            cachedBaseWords?.let { return@synchronized it }
            val unique = LinkedHashMap<String, VocabWord>()
            val starterPronunciations = OfflineWordCatalog.starterPronunciations(context)
            WordBank.words.forEach { word ->
                val key = word.word.lowercase(Locale.ROOT)
                val enriched = word.copy(
                    pronunciation = word.pronunciation.ifBlank { starterPronunciations[key].orEmpty() },
                    example = word.example.ifBlank { "I learned the word “${word.word}” in English class." }
                )
                unique.putIfAbsent(key, enriched)
            }
            OfflineWordCatalog.words(context).forEach { word ->
                unique.putIfAbsent(word.word.lowercase(Locale.ROOT), word)
            }
            val result = unique.values.toList()
            cachedBaseWords = result
            result
        }
    }

    private fun hasMeaning(value: String): Boolean =
        value.isNotBlank() &&
            !value.startsWith("Çevrimdışı Türkçe anlam kaydı yok")

    private fun withSavedDetails(context: Context, word: VocabWord): VocabWord {
        val raw = prefs(context).getString("details_${word.id}", null)
            ?: return word
        return try {
            val obj = JSONObject(raw)
            word.copy(
                meaning = obj.optString("meaning").ifBlank { word.meaning },
                example = obj.optString("example").ifBlank { word.example },
                pronunciation = obj.optString("ipa").ifBlank { word.pronunciation }
            )
        } catch (_: Exception) {
            word
        }
    }

    fun allWords(context: Context): List<VocabWord> =
        (baseWords(context) + readOnlineWords(context)).map {
            withSavedDetails(context, it)
        }

    fun saveWordDetails(
        context: Context,
        word: VocabWord,
        example: String,
        ipa: String,
        meaning: String
    ) {
        synchronized(lock) {
            val p = prefs(context)
            val key = "details_${word.id}"
            val obj = try {
                JSONObject(p.getString(key, "{}") ?: "{}")
            } catch (_: Exception) {
                JSONObject()
            }
            if (example.isNotBlank()) obj.put("example", example)
            if (ipa.isNotBlank()) obj.put("ipa", ipa)
            if (hasMeaning(meaning)) obj.put("meaning", meaning)
            p.edit().putString(key, obj.toString()).apply()
        }
        WordWidgetProvider.updateAll(context.applicationContext)
    }

    fun selectedLevel(context: Context): String =
        prefs(context).getString(KEY_LEVEL_FILTER, "All") ?: "All"

    fun setSelectedLevel(context: Context, level: String) {
        prefs(context).edit().putString(KEY_LEVEL_FILTER, level).apply()
    }

    fun remainingCount(context: Context): Int =
        remainingCount(context, selectedLevel(context))

    fun remainingCount(context: Context, level: String): Int {
        val seen = prefs(context).getStringSet(KEY_SEEN, emptySet()) ?: emptySet()
        return allWords(context).count {
            (level == "All" || it.level == level) && it.id !in seen
        }
    }

    private fun getWordById(context: Context, id: String?): VocabWord? {
        if (id.isNullOrBlank()) return null
        return allWords(context).firstOrNull { it.id == id }
    }

    fun addOnlineWord(context: Context, word: VocabWord): Boolean {
        synchronized(lock) {
            val words = readOnlineWords(context).toMutableList()
            if (allWords(context).any { it.word.equals(word.word, true) }) return false
            words.add(word)
            val array = JSONArray()
            words.forEach { item ->
                array.put(JSONObject().apply {
                    put("id", item.id)
                    put("word", item.word)
                    put("meaning", item.meaning)
                    put("level", item.level)
                    put("example", item.example)
                    put("pronunciation", item.pronunciation)
                })
            }
            prefs(context).edit().putString(KEY_ONLINE_WORDS, array.toString()).apply()
            return true
        }
    }

    private fun readOnlineWords(context: Context): List<VocabWord> {
        val raw = prefs(context).getString(KEY_ONLINE_WORDS, "[]") ?: "[]"
        val result = mutableListOf<VocabWord>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString("id")
                val word = item.optString("word")
                val meaning = item.optString("meaning")
                if (id.isNotBlank() && word.isNotBlank() && meaning.isNotBlank()) {
                    result.add(VocabWord(
                        id, word, meaning,
                        item.optString("level", WordLevels.levelFor(word)),
                        item.optString("example"),
                        item.optString("pronunciation")
                    ))
                }
            }
        } catch (_: Exception) { }
        return result
    }

    fun currentWord(context: Context): VocabWord? =
        getWordById(context, prefs(context).getString(KEY_CURRENT, null))

    fun ensureCurrentWord(context: Context): VocabWord? {
        synchronized(lock) {
            currentWord(context)?.takeIf {
                selectedLevel(context) == "All" || it.level == selectedLevel(context)
            }?.let { return it }
            return nextWordLocked(context)
        }
    }

    fun nextWord(context: Context): VocabWord? =
        synchronized(lock) { nextWordLocked(context, selectedLevel(context)) }

    fun nextWord(context: Context, level: String): VocabWord? =
        synchronized(lock) { nextWordLocked(context, level) }

    private fun nextWordLocked(context: Context, level: String = selectedLevel(context)): VocabWord? {
        val p = prefs(context)
        val seen = (p.getStringSet(KEY_SEEN, emptySet()) ?: emptySet()).toMutableSet()
        val pool = allWords(context).filter { level == "All" || it.level == level }
        val unseen = pool.filterNot { it.id in seen }
        val candidates = if (unseen.isNotEmpty()) unseen else {
            val current = p.getString(KEY_CURRENT, null)
            pool.filter { it.id != current }.ifEmpty { pool }
        }
        if (candidates.isEmpty()) {
            p.edit().putString(KEY_CURRENT, "").apply()
            return null
        }
        val chosen = candidates.random()
        val timestamp = System.currentTimeMillis()
        seen.add(chosen.id)
        val history = try {
            JSONArray(p.getString(KEY_HISTORY, "[]"))
        } catch (_: Exception) {
            JSONArray()
        }
        val updatedHistory = JSONArray()
        for (i in 0 until history.length()) {
            val entry = history.optJSONObject(i) ?: continue
            if (entry.optString("id") != chosen.id) updatedHistory.put(entry)
        }
        updatedHistory.put(JSONObject().apply {
            put("id", chosen.id)
            put("time", timestamp)
        })
        p.edit()
            .putStringSet(KEY_SEEN, seen)
            .putString(KEY_CURRENT, chosen.id)
            .putString(KEY_HISTORY, updatedHistory.toString())
            .apply()
        return chosen
    }

    fun history(context: Context): List<Pair<VocabWord, Long>> {
        val raw = prefs(context).getString(KEY_HISTORY, "[]") ?: "[]"
        val result = mutableListOf<Pair<VocabWord, Long>>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val word = getWordById(context, item.optString("id")) ?: continue
                result.add(word to item.optLong("time"))
            }
        } catch (_: Exception) { }
        return result.reversed()
    }

    fun formatTime(timestamp: Long): String =
        SimpleDateFormat("dd.MM.yyyy  HH:mm", Locale("tr", "TR")).format(Date(timestamp))
}
