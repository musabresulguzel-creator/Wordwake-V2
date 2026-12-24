package com.wordwake.app

import android.content.Context
import org.json.JSONArray

/** Loads the bundled vocabulary once, so the core deck is available without a network. */
object OfflineWordCatalog {
    @Volatile private var cachedWords: List<VocabWord>? = null
    @Volatile private var cachedStarterPronunciations: Map<String, String>? = null

    fun starterPronunciations(context: Context): Map<String, String> {
        cachedStarterPronunciations?.let { return it }
        return synchronized(this) {
            cachedStarterPronunciations?.let { return@synchronized it }
            val raw = context.applicationContext.assets.open("starter_pronunciations.json")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = org.json.JSONObject(raw)
            val result = LinkedHashMap<String, String>(json.length())
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                result[key] = json.optString(key)
            }
            cachedStarterPronunciations = result
            result
        }
    }

    fun words(context: Context): List<VocabWord> {
        cachedWords?.let { return it }
        return synchronized(this) {
            cachedWords?.let { return@synchronized it }
            val loaded = context.applicationContext.assets.open("vocab.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val array = JSONArray(loaded)
            val result = ArrayList<VocabWord>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString("id")
                val word = item.optString("word")
                val level = item.optString("level")
                if (id.isBlank() || word.isBlank() || level.isBlank()) continue
                result.add(
                    VocabWord(
                        id = id,
                        word = word,
                        meaning = item.optString("meaning"),
                        level = level,
                        example = item.optString("example"),
                        pronunciation = item.optString("pronunciation")
                    )
                )
            }
            cachedWords = result
            result
        }
    }
}
