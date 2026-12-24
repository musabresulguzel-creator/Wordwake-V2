
package com.wordwake.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors

object OnlineWordSource {

    private val detailsExecutor = Executors.newFixedThreadPool(2)
    private val replenishExecutor = Executors.newSingleThreadExecutor()

    @Volatile private var lastReplenishAttemptAt = 0L
    @Volatile private var lastError = "Henüz bağlantı testi yapılmadı."
    @Volatile private var lastStatus = "Bekleniyor"

    private val translationLock = Any()

    @Volatile private var lastTranslationRequestAt = 0L
    @Volatile private var translationCooldownUntil = 0L

    fun getLastError(): String = lastError
    fun getLastStatus(): String = lastStatus

    private fun report(service: String, error: Exception) {
        lastError = "$service: ${error.message ?: error.javaClass.simpleName}"
        lastStatus = "Bağlantı hatası"
    }

    private fun success(service: String) {
        lastStatus = "$service bağlantısı başarılı"
        lastError = "Son başarılı servis: $service"
    }

    private val blockedVocabulary = setOf(
        "weapon", "weapons", "weaponry", "gun", "guns", "rifle", "pistol",
        "knife", "knives", "dagger", "sword", "ammo", "ammunition",
        "explosive", "bomb", "grenade", "shoot", "shooting", "stab",
        "murder", "kill", "assault", "poison", "toxin", "pesticide",
        "heroin", "cocaine", "opioid", "fentanyl", "methamphetamine",
        "marijuana", "cannabis", "nicotine", "vape", "cigarette",
        "tobacco", "vodka", "whiskey", "whisky", "rum", "tequila",
        "gin", "beer", "wine", "alcohol", "gambling", "casino",
        "betting", "bet", "lottery", "jackpot", "roulette",
        "poker", "blackjack", "slots"
    )

    private val seeds = listOf(
        "home", "food", "family", "school", "daily life",
        "travel", "weather", "academic writing", "critical thinking",
        "science", "technology", "society", "environment",
        "economics", "psychology", "politics", "research",
        "engineering", "communication", "education",
        "business", "culture", "law", "health"
    )

    fun testConnections(callback: (String) -> Unit) {
        detailsExecutor.execute {
            val results = mutableListOf<String>()

            val tests = listOf(
                "Datamuse" to "https://api.datamuse.com/words?ml=home&max=1",
                "Dictionary" to "https://api.dictionaryapi.dev/api/v2/entries/en/hello",
                "MyMemory" to "https://api.mymemory.translated.net/get?q=hello&langpair=en|tr"
            )

            for ((name, address) in tests) {
                try {
                    request(address)
                    results.add("$name: BAŞARILI")
                } catch (e: Exception) {
                    results.add("$name: HATA - ${e.message}")
                }
            }

            val result = results.joinToString("\n")
            lastError = result
            lastStatus = "Bağlantı testi tamamlandı"

            callback(result)
        }
    }

    fun details(
        context: Context,
        word: VocabWord,
        callback: (String, String, String) -> Unit
    ) {
        val app = context.applicationContext

        val prefs = app.getSharedPreferences(
            "wordwake_details",
            Context.MODE_PRIVATE
        )

        val key = word.word.lowercase(Locale.ROOT)
        val cached = prefs.getString(key, null)

        if (cached != null) {
            try {
                val obj = JSONObject(cached)
                val example = obj.optString("example").ifBlank { word.example }
                val ipa = obj.optString("ipa").ifBlank { word.pronunciation }
                val meaning = obj.optString("meaning").ifBlank { word.meaning }

                if (example.isNotBlank() && ipa.isNotBlank() && meaning.isNotBlank()) {
                    callback(example, ipa, meaning)
                    return
                }
            } catch (_: Exception) { }
        }

        detailsExecutor.execute {
            var example = word.example
            var ipa = word.pronunciation
            var meaning = word.meaning

            try {
                val encoded = URLEncoder.encode(key, "UTF-8")

                val entries = JSONArray(
                    request("https://api.dictionaryapi.dev/api/v2/entries/en/$encoded")
                )

                var definition = ""

                for (i in 0 until entries.length()) {
                    val entry = entries.optJSONObject(i) ?: continue

                    if (ipa.isBlank()) ipa = entry.optString("phonetic")

                    val phonetics = entry.optJSONArray("phonetics")

                    if (ipa.isBlank() && phonetics != null) {
                        for (j in 0 until phonetics.length()) {
                            ipa = phonetics.optJSONObject(j)
                                ?.optString("text").orEmpty()

                            if (ipa.isNotBlank()) break
                        }
                    }

                    val meanings = entry.optJSONArray("meanings") ?: continue

                    for (j in 0 until meanings.length()) {
                        val defs = meanings.optJSONObject(j)
                            ?.optJSONArray("definitions") ?: continue

                        for (k in 0 until defs.length()) {
                            val item = defs.optJSONObject(k) ?: continue

                            if (example == word.example || example.isBlank()) {
                                val candidate = item.optString("example").trim()
                                if (candidate.isNotBlank()) example = candidate
                            }

                            if (definition.isBlank()) {
                                definition = item.optString("definition").trim()
                            }
                        }
                    }
                }

                if (
                    meaning.isBlank() ||
                    meaning.startsWith("Çevrimdışı Türkçe anlam kaydı yok")
                ) {
                    if (definition.isNotBlank()) {
                        meaning = translate(app, key, definition).ifBlank { meaning }
                    }
                }

                if (example.isNotBlank() || ipa.isNotBlank() || meaning.isNotBlank()) {
                    prefs.edit().putString(
                        key,
                        JSONObject()
                            .put("example", example)
                            .put("ipa", ipa)
                            .put("meaning", meaning)
                            .toString()
                    ).apply()
                }

            } catch (e: Exception) {
                report("Dictionary / Details", e)
            }

            callback(example, ipa, meaning)
        }
    }

    fun replenish(context: Context, onComplete: (() -> Unit)? = null) {
        val now = System.currentTimeMillis()

        synchronized(this) {
            if (now - lastReplenishAttemptAt < 60_000L) {
                onComplete?.invoke()
                return
            }

            lastReplenishAttemptAt = now
        }

        replenishExecutor.execute {
            try {
                val app = context.applicationContext

                val existing = WordStore.allWords(app)
                    .map { it.word.lowercase(Locale.ROOT) }
                    .toMutableSet()

                val candidates = linkedMapOf<String, String>()
                var datamuseWorked = false

                for (seed in seeds.shuffled().take(7)) {
                    try {
                        val q = URLEncoder.encode(seed, "UTF-8")

                        val json = request(
                            "https://api.datamuse.com/words?ml=$q&md=f&max=100"
                        )

                        datamuseWorked = true

                        val array = JSONArray(json)

                        for (i in 0 until array.length()) {
                            val obj = array.optJSONObject(i) ?: continue
                            val word = obj.optString("word", "").trim()

                            if (
                                word.matches(Regex("[A-Za-z][A-Za-z'-]{2,24}") ) &&
                                word.lowercase(Locale.ROOT) !in existing &&
                                word.lowercase(Locale.ROOT) !in blockedVocabulary
                            ) {
                                val tags = obj.optJSONArray("tags")
                                var freq = 0.0

                                if (tags != null) {
                                    for (j in 0 until tags.length()) {
                                        val tag = tags.optString(j)

                                        if (tag.startsWith("f:")) {
                                            freq = tag.substringAfter(":")
                                                .toDoubleOrNull() ?: 0.0
                                        }
                                    }
                                }

                                candidates[word] = when {
                                    freq >= 100 -> "A1"
                                    freq >= 30 -> "A2"
                                    freq >= 10 -> "B1"
                                    freq >= 2 -> "B2"
                                    freq > 0 -> "C1"
                                    else -> "Diğer"
                                }
                            }
                        }

                    } catch (e: Exception) {
                        report("Datamuse", e)
                    }
                }

                if (!datamuseWorked) {
                    throw IllegalStateException(lastError)
                }

                var added = 0
                var dictionaryWorked = false
                var translationWorked = false

                for ((candidate, estimatedLevel) in candidates.entries.shuffled()
                    .map { it.key to it.value }
                ) {
                    if (added >= 25) break

                    if (
                        candidate.lowercase(Locale.ROOT) in existing ||
                        estimatedLevel == "Diğer"
                    ) continue

                    try {
                        val encoded = URLEncoder.encode(candidate, "UTF-8")

                        val dictionary = JSONArray(
                            request(
                                "https://api.dictionaryapi.dev/api/v2/entries/en/$encoded"
                            )
                        )

                        dictionaryWorked = true

                        if (dictionary.length() == 0) continue

                        val first = dictionary.optJSONObject(0) ?: continue
                        val meanings = first.optJSONArray("meanings") ?: continue
                        val definition = findDefinition(meanings) ?: continue

                        val translated = translate(app, candidate, definition)

                        if (translated.isNotBlank()) {
                            translationWorked = true
                        }

                        if (translated.isBlank()) {
                            if (isTranslationCoolingDown()) break
                            continue
                        }

                        val item = VocabWord(
                            id = "online_" + candidate.lowercase(Locale.ROOT)
                                .replace(Regex("[^a-z0-9]+"), "_"),
                            word = candidate.lowercase(Locale.ROOT),
                            meaning = translated,
                            level = WordLevels.levelFor(candidate)
                                .takeUnless { it == "Diğer" } ?: estimatedLevel,
                            example = "I learned the word “${candidate.lowercase(Locale.ROOT)}” in English class."
                        )

                        if (WordStore.addOnlineWord(app, item)) {
                            existing.add(item.word)
                            added++
                        }

                    } catch (e: Exception) {
                        report("Dictionary", e)
                    }
                }

                lastStatus = "İşlem tamamlandı. Eklenen kelime: $added"

                if (added == 0) {
                    lastError = when {
                        isTranslationCoolingDown() ->
                            "MyMemory: Çeviri servisi geçici olarak sınır koydu. Bir süre sonra tekrar dene."

                        !dictionaryWorked ->
                            "Dictionary API: Kelime doğrulanamadı."

                        !translationWorked ->
                            "MyMemory: Çeviri alınamadı."

                        else ->
                            "Yeni kelime eklenemedi. Aday kelimeler kontrol edilmeli."
                    }
                }

            } catch (e: Exception) {
                report("Kelime yükleme", e)
            } finally {
                onComplete?.invoke()
            }
        }
    }

    private fun isTranslationCoolingDown(): Boolean {
        return System.currentTimeMillis() < translationCooldownUntil
    }

    private fun findDefinition(meanings: JSONArray): String? {
        for (i in 0 until meanings.length()) {
            val defs = meanings.optJSONObject(i)
                ?.optJSONArray("definitions") ?: continue

            for (j in 0 until defs.length()) {
                val text = defs.optJSONObject(j)
                    ?.optString("definition", "")
                    ?.trim().orEmpty()

                if (
                    text.length in 12..220 &&
                    !text.contains(Regex("\\[[^]]*]"))
                ) return text
            }
        }

        return null
    }

    private fun translate(
        context: Context,
        word: String,
        definition: String
    ): String {

        val app = context.applicationContext

        val cache = app.getSharedPreferences(
            "wordwake_translation_cache",
            Context.MODE_PRIVATE
        )

        val normalizedWord = word.lowercase(Locale.ROOT)
        val cacheKey = normalizedWord + "_" + definition.hashCode()

        val savedTranslation = cache.getString(cacheKey, null)

        if (!savedTranslation.isNullOrBlank()) {
            return savedTranslation
        }

        synchronized(translationLock) {

            val cachedAgain = cache.getString(cacheKey, null)

            if (!cachedAgain.isNullOrBlank()) {
                return cachedAgain
            }

            if (isTranslationCoolingDown()) {
                return ""
            }

            val waitTime = 1500L -
                (System.currentTimeMillis() - lastTranslationRequestAt)

            if (waitTime > 0) {
                try {
                    Thread.sleep(waitTime)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return ""
                }
            }

            if (isTranslationCoolingDown()) {
                return ""
            }

            lastTranslationRequestAt = System.currentTimeMillis()

            try {
                val text = URLEncoder.encode(
                    "$word: $definition",
                    "UTF-8"
                )

                val json = JSONObject(
                    request(
                        "https://api.mymemory.translated.net/get?q=$text&langpair=en|tr"
                    )
                )

                val translated = json.optJSONObject("responseData")
                    ?.optString("translatedText", "")
                    ?.trim().orEmpty()

                if (
                    translated.isNotBlank() &&
                    !translated.equals("$word: $definition", true)
                ) {
                    cache.edit()
                        .putString(cacheKey, translated)
                        .apply()

                    return translated
                }

                return ""

            } catch (e: Exception) {

                if (e.message?.contains("HTTP 429") == true) {
                    translationCooldownUntil =
                        System.currentTimeMillis() + 5 * 60 * 1000L

                    report("MyMemory", e)
                    return ""
                }

                throw e
            }
        }
    }

    private fun request(address: String): String {
        val connection =
            (URL(address).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 15000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "WordWake-Android/2.0")
                setRequestProperty("Accept", "application/json")
            }

        return try {
            val responseCode = connection.responseCode

            if (responseCode !in 200..299) {
                throw IllegalStateException("HTTP $responseCode")
            }

            connection.inputStream.bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }

        } finally {
            connection.disconnect()
        }
    }
}
package com.wordwake.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Executors

object OnlineWordSource {

    private val detailsExecutor = Executors.newFixedThreadPool(2)
    private val replenishExecutor = Executors.newSingleThreadExecutor()

    @Volatile private var lastReplenishAttemptAt = 0L
    @Volatile private var lastError = "Henüz bağlantı testi yapılmadı."
    @Volatile private var lastStatus = "Bekleniyor"

    fun getLastError(): String = lastError
    fun getLastStatus(): String = lastStatus

    private fun report(service: String, error: Exception) {
        lastError = "$service: ${error.message ?: error.javaClass.simpleName}"
        lastStatus = "Bağlantı hatası"
    }

    private fun success(service: String) {
        lastStatus = "$service bağlantısı başarılı"
        lastError = "Son başarılı servis: $service"
    }

    private val blockedVocabulary = setOf(
        "weapon", "weapons", "weaponry", "gun", "guns", "rifle", "pistol",
        "knife", "knives", "dagger", "sword", "ammo", "ammunition",
        "explosive", "bomb", "grenade", "shoot", "shooting", "stab",
        "murder", "kill", "assault", "poison", "toxin", "pesticide",
        "heroin", "cocaine", "opioid", "fentanyl", "methamphetamine",
        "marijuana", "cannabis", "nicotine", "vape", "cigarette",
        "tobacco", "vodka", "whiskey", "whisky", "rum", "tequila",
        "gin", "beer", "wine", "alcohol", "gambling", "casino",
        "betting", "bet", "lottery", "jackpot", "roulette",
        "poker", "blackjack", "slots"
    )

    private val seeds = listOf(
        "home", "food", "family", "school", "daily life",
        "travel", "weather", "academic writing", "critical thinking",
        "science", "technology", "society", "environment",
        "economics", "psychology", "politics", "research",
        "engineering", "communication", "education",
        "business", "culture", "law", "health"
    )

    fun testConnections(callback: (String) -> Unit) {
        detailsExecutor.execute {
            val results = mutableListOf<String>()

            val tests = listOf(
                "Datamuse" to "https://api.datamuse.com/words?ml=home&max=1",
                "Dictionary" to "https://api.dictionaryapi.dev/api/v2/entries/en/hello",
                "MyMemory" to "https://api.mymemory.translated.net/get?q=hello&langpair=en|tr"
            )

            for ((name, address) in tests) {
                try {
                    request(address)
                    results.add("$name: BAŞARILI")
                } catch (e: Exception) {
                    results.add("$name: HATA - ${e.message}")
                }
            }

            val result = results.joinToString("\n")
            lastError = result
            lastStatus = "Bağlantı testi tamamlandı"

            callback(result)
        }
    }

    fun details(
        context: Context,
        word: VocabWord,
        callback: (String, String, String) -> Unit
    ) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(
            "wordwake_details",
            Context.MODE_PRIVATE
        )

        val key = word.word.lowercase(Locale.ROOT)
        val cached = prefs.getString(key, null)

        if (cached != null) {
            try {
                val obj = JSONObject(cached)
                val example = obj.optString("example").ifBlank { word.example }
                val ipa = obj.optString("ipa").ifBlank { word.pronunciation }
                val meaning = obj.optString("meaning").ifBlank { word.meaning }

                if (example.isNotBlank() && ipa.isNotBlank() && meaning.isNotBlank()) {
                    callback(example, ipa, meaning)
                    return
                }
            } catch (_: Exception) { }
        }

        detailsExecutor.execute {
            var example = word.example
            var ipa = word.pronunciation
            var meaning = word.meaning

            try {
                val encoded = URLEncoder.encode(key, "UTF-8")
                val entries = JSONArray(
                    request("https://api.dictionaryapi.dev/api/v2/entries/en/$encoded")
                )

                var definition = ""

                for (i in 0 until entries.length()) {
                    val entry = entries.optJSONObject(i) ?: continue

                    if (ipa.isBlank()) ipa = entry.optString("phonetic")

                    val phonetics = entry.optJSONArray("phonetics")

                    if (ipa.isBlank() && phonetics != null) {
                        for (j in 0 until phonetics.length()) {
                            ipa = phonetics.optJSONObject(j)?.optString("text").orEmpty()
                            if (ipa.isNotBlank()) break
                        }
                    }

                    val meanings = entry.optJSONArray("meanings") ?: continue

                    for (j in 0 until meanings.length()) {
                        val defs = meanings.optJSONObject(j)?.optJSONArray("definitions") ?: continue

                        for (k in 0 until defs.length()) {
                            val item = defs.optJSONObject(k) ?: continue

                            if (example == word.example || example.isBlank()) {
                                val candidate = item.optString("example").trim()
                                if (candidate.isNotBlank()) example = candidate
                            }

                            if (definition.isBlank()) {
                                definition = item.optString("definition").trim()
                            }
                        }
                    }
                }

                if (meaning.isBlank() ||
                    meaning.startsWith("Çevrimdışı Türkçe anlam kaydı yok")
                ) {
                    if (definition.isNotBlank()) {
                        meaning = translate(key, definition).ifBlank { meaning }
                    }
                }

                if (example.isNotBlank() || ipa.isNotBlank() || meaning.isNotBlank()) {
                    prefs.edit().putString(
                        key,
                        JSONObject()
                            .put("example", example)
                            .put("ipa", ipa)
                            .put("meaning", meaning)
                            .toString()
                    ).apply()
                }

            } catch (e: Exception) {
                report("Dictionary / Details", e)
            }

            callback(example, ipa, meaning)
        }
    }

    fun replenish(context: Context, onComplete: (() -> Unit)? = null) {
        val now = System.currentTimeMillis()

        synchronized(this) {
            if (now - lastReplenishAttemptAt < 60_000L) {
                onComplete?.invoke()
                return
            }
            lastReplenishAttemptAt = now
        }

        replenishExecutor.execute {
            try {
                val existing = WordStore.allWords(context)
                    .map { it.word.lowercase(Locale.ROOT) }
                    .toMutableSet()

                val candidates = linkedMapOf<String, String>()
                var datamuseWorked = false

                for (seed in seeds.shuffled().take(7)) {
                    try {
                        val q = URLEncoder.encode(seed, "UTF-8")
                        val json = request(
                            "https://api.datamuse.com/words?ml=$q&md=f&max=100"
                        )

                        datamuseWorked = true
                        val array = JSONArray(json)

                        for (i in 0 until array.length()) {
                            val obj = array.optJSONObject(i) ?: continue
                            val word = obj.optString("word", "").trim()

                            if (
                                word.matches(Regex("[A-Za-z][A-Za-z'-]{2,24}")) &&
                                word.lowercase(Locale.ROOT) !in existing &&
                                word.lowercase(Locale.ROOT) !in blockedVocabulary
                            ) {
                                val tags = obj.optJSONArray("tags")
                                var freq = 0.0

                                if (tags != null) {
                                    for (j in 0 until tags.length()) {
                                        val tag = tags.optString(j)
                                        if (tag.startsWith("f:")) {
                                            freq = tag.substringAfter(":").toDoubleOrNull() ?: 0.0
                                        }
                                    }
                                }

                                candidates[word] = when {
                                    freq >= 100 -> "A1"
                                    freq >= 30 -> "A2"
                                    freq >= 10 -> "B1"
                                    freq >= 2 -> "B2"
                                    freq > 0 -> "C1"
                                    else -> "Diğer"
                                }
                            }
                        }
                    } catch (e: Exception) {
                        report("Datamuse", e)
                    }
                }

                if (!datamuseWorked) {
                    throw IllegalStateException(lastError)
                }

                var added = 0
                var dictionaryWorked = false
                var translationWorked = false

                for ((candidate, estimatedLevel) in candidates.entries.shuffled()
                    .map { it.key to it.value }
                ) {
                    if (added >= 25) break
                    if (candidate.lowercase(Locale.ROOT) in existing ||
                        estimatedLevel == "Diğer"
                    ) continue

                    try {
                        val encoded = URLEncoder.encode(candidate, "UTF-8")
                        val dictionary = JSONArray(
                            request("https://api.dictionaryapi.dev/api/v2/entries/en/$encoded")
                        )

                        dictionaryWorked = true

                        if (dictionary.length() == 0) continue

                        val first = dictionary.optJSONObject(0) ?: continue
                        val meanings = first.optJSONArray("meanings") ?: continue
                        val definition = findDefinition(meanings) ?: continue

                        val translated = try {
                            translate(candidate, definition).also {
                                if (it.isNotBlank()) translationWorked = true
                            }
                        } catch (e: Exception) {
                            report("MyMemory", e)
                            ""
                        }

                        if (translated.isBlank()) continue

                        val item = VocabWord(
                            id = "online_" + candidate.lowercase(Locale.ROOT)
                                .replace(Regex("[^a-z0-9]+"), "_"),
                            word = candidate.lowercase(Locale.ROOT),
                            meaning = translated,
                            level = WordLevels.levelFor(candidate)
                                .takeUnless { it == "Diğer" } ?: estimatedLevel,
                            example = "I learned the word “${candidate.lowercase(Locale.ROOT)}” in English class."
                        )

                        if (WordStore.addOnlineWord(context, item)) {
                            existing.add(item.word)
                            added++
                        }

                    } catch (e: Exception) {
                        report("Dictionary", e)
                    }
                }

                lastStatus = "İşlem tamamlandı. Eklenen kelime: $added"

                if (added == 0) {
                    lastError = when {
                        !dictionaryWorked -> "Dictionary API: Kelime doğrulanamadı."
                        !translationWorked -> "MyMemory: Çeviri alınamadı."
                        else -> "Yeni kelime eklenemedi. Aday kelimeler kontrol edilmeli."
                    }
                }

            } catch (e: Exception) {
                report("Kelime yükleme", e)
            } finally {
                onComplete?.invoke()
            }
        }
    }

    private fun findDefinition(meanings: JSONArray): String? {
        for (i in 0 until meanings.length()) {
            val defs = meanings.optJSONObject(i)?.optJSONArray("definitions") ?: continue

            for (j in 0 until defs.length()) {
                val text = defs.optJSONObject(j)
                    ?.optString("definition", "")
                    ?.trim().orEmpty()

                if (text.length in 12..220 &&
                    !text.contains(Regex("\\[[^]]*]"))
                ) return text
            }
        }
        return null
    }

    private fun translate(word: String, definition: String): String {
        val text = URLEncoder.encode("$word: $definition", "UTF-8")
        val json = JSONObject(
            request("https://api.mymemory.translated.net/get?q=$text&langpair=en|tr")
        )

        val translated = json.optJSONObject("responseData")
            ?.optString("translatedText", "")
            ?.trim().orEmpty()

        return if (translated.isNotBlank() &&
            !translated.equals("$word: $definition", true)
        ) translated else ""
    }

    private fun request(address: String): String {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 15000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "WordWake-Android/2.0")
            setRequestProperty("Accept", "application/json")
        }

        return try {
            val responseCode = connection.responseCode

            if (responseCode !in 200..299) {
                throw IllegalStateException("HTTP $responseCode")
            }

            connection.inputStream.bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
        } finally {
            connection.disconnect()
        }
    }
}
