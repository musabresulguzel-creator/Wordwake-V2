package com.wordwake.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.*
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var homeSection: LinearLayout
    private lateinit var translateSection: LinearLayout
    private lateinit var quizSection: LinearLayout
    private lateinit var currentWordView: TextView
    private lateinit var currentMeaningView: TextView
    private lateinit var progressView: TextView
    private lateinit var historyContainer: LinearLayout
    private lateinit var historyEmpty: TextView
    private lateinit var trackingSwitch: Switch
    private lateinit var currentLevelView: TextView
    private lateinit var quizContent: LinearLayout
    private lateinit var quizProgress: TextView
    private lateinit var themeButton: Button

    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var permissionRequestInProgress = false
    private var darkTheme = false

    private var quizWords: List<VocabWord> = emptyList()
    private var quizIndex = 0
    private var quizScore = 0
    private var quizAnswered = false
    private var currentQuizWord: VocabWord? = null
    private var currentQuizMode = 0

    private val languages = listOf(
        Language("Türkçe", "tr"),
        Language("English", "en"),
        Language("Deutsch", "de"),
        Language("Français", "fr"),
        Language("Español", "es"),
        Language("Italiano", "it"),
        Language("Português", "pt"),
        Language("Русский", "ru"),
        Language("العربية", "ar"),
        Language("日本語", "ja"),
        Language("한국어", "ko"),
        Language("中文", "zh-CN"),
        Language("Nederlands", "nl"),
        Language("Polski", "pl"),
        Language("Українська", "uk")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        root = findViewById(R.id.mainRoot)
        homeSection = findViewById(R.id.homeSection)
        translateSection = findViewById(R.id.translateSection)
        quizSection = findViewById(R.id.quizSection)
        currentWordView = findViewById(R.id.currentWord)
        currentMeaningView = findViewById(R.id.currentMeaning)
        currentLevelView = findViewById(R.id.currentLevel)
        progressView = findViewById(R.id.progressText)
        historyContainer = findViewById(R.id.historyContainer)
        historyEmpty = findViewById(R.id.historyEmpty)
        trackingSwitch = findViewById(R.id.trackingSwitch)
        quizContent = findViewById(R.id.quizContent)
        quizProgress = findViewById(R.id.quizProgress)
        themeButton = findViewById(R.id.themeButton)

        darkTheme = getPreferences(MODE_PRIVATE)
            .getBoolean("dark_theme", false)

        applyTheme()

        textToSpeech = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            textToSpeech?.language = Locale.UK
        }

        findViewById<Button>(R.id.navHome).setOnClickListener {
            showSection(homeSection)
        }

        findViewById<Button>(R.id.navTranslate).setOnClickListener {
            showSection(translateSection)
        }

        findViewById<Button>(R.id.navQuiz).setOnClickListener {
            showSection(quizSection)
            startQuiz()
        }

        themeButton.setOnClickListener {
            darkTheme = !darkTheme
            getPreferences(MODE_PRIVATE).edit()
                .putBoolean("dark_theme", darkTheme)
                .apply()
            applyTheme()
        }

        setupTranslator()
        setupHome()

        trackingSwitch.isChecked =
            WordStore.isTrackingEnabled(this)

        WordStore.ensureCurrentWord(this)

        OnlineWordSource.replenish(this) {
            runOnUiThread {
                renderScreen()
                WordWidgetProvider.updateAll(this)
            }
        }

        if (WordStore.isTrackingEnabled(this)) {
            enableTracking()
        }

        renderScreen()
    }

    private fun setupHome() {

        findViewById<Button>(R.id.nextWordButton)
            .setOnClickListener {

                WordStore.nextWord(this)

                OnlineWordSource.replenish(this) {
                    runOnUiThread {
                        renderScreen()
                        WordWidgetProvider.updateAll(this)
                    }
                }

                renderScreen()
                WordWidgetProvider.updateAll(this)
            }

        findViewById<Button>(R.id.pronounceButton)
            .setOnClickListener {

                val word = WordStore.currentWord(this)

                if (word != null && ttsReady) {
                    textToSpeech?.speak(
                        word.word,
                        TextToSpeech.QUEUE_FLUSH,
                        null,
                        "wordwake_pronunciation"
                    )
                } else {
                    Toast.makeText(
                        this,
                        "Telaffuz motoru hazırlanıyor.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }

        val levelButtons = listOf(
            R.id.filterAll to "All",
            R.id.filterA1 to "A1",
            R.id.filterA2 to "A2",
            R.id.filterB1 to "B1",
            R.id.filterB2 to "B2",
            R.id.filterC1 to "C1"
        )

        levelButtons.forEach { (id, level) ->

            findViewById<Button>(id).setOnClickListener {

                WordStore.setSelectedLevel(this, level)
                WordStore.nextWord(this, level)

                renderScreen()
                WordWidgetProvider.updateAll(this)
            }
        }

        trackingSwitch.setOnCheckedChangeListener { _, enabled ->

            WordStore.setTrackingEnabled(this, enabled)

            if (enabled) {
                enableTracking()
            } else {
                stopService(
                    Intent(this, ScreenWakeService::class.java)
                )

                Toast.makeText(
                    this,
                    "Otomatik güncelleme kapatıldı.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun setupTranslator() {

        val fromSpinner =
            findViewById<Spinner>(R.id.sourceLanguage)

        val toSpinner =
            findViewById<Spinner>(R.id.targetLanguage)

        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            languages.map { it.name }
        )

        adapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        )

        fromSpinner.adapter = adapter
        toSpinner.adapter = adapter

        fromSpinner.setSelection(1)
        toSpinner.setSelection(0)

        findViewById<Button>(R.id.swapLanguages)
            .setOnClickListener {

                val old = fromSpinner.selectedItemPosition

                fromSpinner.setSelection(
                    toSpinner.selectedItemPosition
                )

                toSpinner.setSelection(old)
            }

        findViewById<Button>(R.id.translateButton)
            .setOnClickListener {

                val input = findViewById<EditText>(
                    R.id.translationInput
                ).text.toString().trim()

                val output = findViewById<TextView>(
                    R.id.translationOutput
                )

                val button = findViewById<Button>(
                    R.id.translateButton
                )

                if (input.isBlank()) {
                    findViewById<EditText>(
                        R.id.translationInput
                    ).error = "Önce metin yaz."

                    return@setOnClickListener
                }

                button.isEnabled = false
                output.text = "Çevriliyor…"

                val from =
                    languages[fromSpinner.selectedItemPosition]

                val to =
                    languages[toSpinner.selectedItemPosition]

                TranslatorEngine.translate(
                    this,
                    input,
                    from.code,
                    to.code
                ) { result ->

                    button.isEnabled = true

                    output.text = result.getOrElse {
                        "Çeviri yapılamadı: ${
                            it.message ?: "Bağlantını kontrol et."
                        }"
                    }
                }
            }
    }

    private fun startQuiz() {

        quizWords = WordStore.allWords(this)
            .filter {
                it.word.isNotBlank() &&
                it.meaning.isNotBlank()
            }
            .shuffled()
            .take(10)

        quizIndex = 0
        quizScore = 0
        quizAnswered = false

        quizContent.removeAllViews()

        if (quizWords.size < 4) {
            addQuizText("Quiz için yeterli kelime bulunamadı.")
            return
        }

        renderQuizQuestion()
    }

    private fun renderQuizQuestion() {

        quizContent.removeAllViews()

        if (quizIndex >= quizWords.size) {

            quizProgress.text =
                "Quiz tamamlandı • $quizScore / ${quizWords.size} doğru"

            addQuizText(
                if (quizScore >= 8)
                    "Harika iş! Kelimelere hâkimsin."
                else
                    "Güzel çalışma! Yanlış yaptığın kelimeleri tekrar et."
            )

            addQuizButton("Yeniden başla") {
                startQuiz()
            }

            return
        }

        quizAnswered = false
        currentQuizWord = quizWords[quizIndex]
        val word = currentQuizWord!!

        currentQuizMode = quizIndex % 4

        quizProgress.text =
            "SORU ${quizIndex + 1} / ${quizWords.size}     •     PUAN $quizScore"

        val prompt = when (currentQuizMode) {

            0 -> "“${word.word}” kelimesinin Türkçe anlamı nedir?"

            1 -> "“${word.meaning}” anlamına gelen İngilizce kelime hangisi?"

            2 -> "Boşluğu tamamla: ${
                word.example.ifBlank {
                    "I learned the word ${word.word}."
                }.replace(word.word, "_____", ignoreCase = true)
            }"

            else -> "“${word.word}” kelimesini doğru kullanan cümleyi seç."
        }

        addQuizText(prompt, 20f, true)

        if (currentQuizMode == 2) {

            val answerInput = EditText(this).apply {
                hint = "İngilizce kelimeyi yaz…"
                singleLine = true
                textSize = 16f

                setPadding(
                    dp(14),
                    dp(10),
                    dp(14),
                    dp(10)
                )

                setBackgroundResource(
                    R.drawable.bg_history_item
                )
            }

            quizContent.addView(answerInput)

            addQuizButton("Cevabı kontrol et") {

                if (quizAnswered) {
                    return@addQuizButton
                }

                val typed = answerInput.text.toString().trim()

                if (typed.isBlank()) {
                    answerInput.error = "Bir cevap yaz."
                } else {
                    quizAnswered = true

                    showQuizFeedback(
                        typed.equals(word.word, ignoreCase = true),
                        word
                    )
                }
            }

            return
        }

        val options = when (currentQuizMode) {

            0 -> buildOptions(word) { it.meaning }

            1 -> buildOptions(word) { it.word }

            else -> buildOptions(word) {
                it.example.ifBlank {
                    "I learned the word ${it.word}."
                }
            }
        }

        options.forEach { option ->

            addQuizButton(option) {

                if (quizAnswered) {
                    return@addQuizButton
                }

                quizAnswered = true

                val correct = when (currentQuizMode) {

                    0 -> option == word.meaning

                    1 -> option == word.word

                    else -> option ==
                        word.example.ifBlank {
                            "I learned the word ${word.word}."
                        }
                }

                showQuizFeedback(correct, word)
            }
        }
    }

    private fun showQuizFeedback(
        correct: Boolean,
        word: VocabWord
    ) {

        if (correct) quizScore++

        val answer = when (currentQuizMode) {

            0 -> word.meaning

            1, 2 -> word.word

            else -> word.example.ifBlank {
                "I learned the word ${word.word}."
            }
        }

        addQuizText(
            if (correct) "Doğru! 🎉"
            else "Doğru cevap: $answer",
            15f,
            true
        )

        addQuizButton(
            if (quizIndex == quizWords.lastIndex)
                "Sonucu gör"
            else
                "Sonraki soru"
        ) {
            quizIndex++
            renderQuizQuestion()
        }
    }

    private fun buildOptions(
        correctWord: VocabWord,
        value: (VocabWord) -> String
    ): List<String> {

        val correct = value(correctWord)

        val distractors = quizWords
            .filter { it.id != correctWord.id }
            .map(value)
            .filter {
                it.isNotBlank() && it != correct
            }
            .distinct()
            .shuffled()
            .take(3)

        return (distractors + correct)
            .distinct()
            .shuffled()
    }

    private fun addQuizText(
        text: String,
        size: Float = 16f,
        bold: Boolean = false
    ) {

        quizContent.addView(
            TextView(this).apply {

                this.text = text
                textSize = size

                setTextColor(
                    if (darkTheme)
                        0xFFECEBFA.toInt()
                    else
                        0xFF292744.toInt()
                )

                if (bold) {
                    setTypeface(typeface, Typeface.BOLD)
                }

                setPadding(0, dp(12), 0, dp(12))
            }
        )
    }

    private fun addQuizButton(
        text: String,
        action: () -> Unit
    ) {

        quizContent.addView(
            Button(this).apply {

                this.text = text
                isAllCaps = false

                setOnClickListener {
                    action()
                }
            }
        )
    }

    private fun renderScreen() {

        val word = WordStore.ensureCurrentWord(this)

        if (word == null) {

            currentWordView.text = "Well done!"
            currentMeaningView.text =
                "Bu seviyede kelime bulunamadı."

            currentLevelView.text =
                WordStore.selectedLevel(this)

        } else {

            currentWordView.text = word.word
            currentMeaningView.text = word.meaning

            currentLevelView.text =
                if (word.level == "Diğer")
                    "Seviye doğrulanmadı"
                else
                    word.level

            findViewById<TextView>(
                R.id.currentExample
            ).text = word.example
                .takeIf { it.isNotBlank() }
                ?.let { "Example: $it" }
                .orEmpty()

            findViewById<TextView>(
                R.id.currentPronunciation
            ).text = word.pronunciation
                .takeIf { it.isNotBlank() }
                ?.let { "IPA: $it" }
                .orEmpty()

            OnlineWordSource.details(this, word) {
                    example, ipa, meaning ->

                runOnUiThread {

                    if (
                        !isFinishing &&
                        WordStore.currentWord(this)?.id == word.id
                    ) {

                        if (meaning.isNotBlank()) {
                            currentMeaningView.text = meaning
                        }

                        findViewById<TextView>(
                            R.id.currentExample
                        ).text = example
                            .takeIf { it.isNotBlank() }
                            ?.let { "Example: $it" }
                            ?: "Örnek cümle bulunamadı."

                        findViewById<TextView>(
                            R.id.currentPronunciation
                        ).text = ipa
                            .takeIf { it.isNotBlank() }
                            ?.let { "IPA: $it" }
                            ?: "Telaffuz kaydı bulunamadı."
                    }
                }
            }
        }

        val all = WordStore.allWords(this)

        progressView.text =
            "Gösterilen: ${WordStore.seenCount(this)}  •  " +
            "Toplam kelime: ${all.size}\n" +
            "Seçili seviye: ${WordStore.selectedLevel(this)}  •  " +
            "Kalan: ${WordStore.remainingCount(this)}"

        val history = WordStore.history(this)

        historyContainer.removeAllViews()

        historyEmpty.visibility =
            if (history.isEmpty()) View.VISIBLE else View.GONE

        history.forEach { (past, timestamp) ->

            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL

                setPadding(
                    dp(14),
                    dp(11),
                    dp(14),
                    dp(11)
                )

                setBackgroundColor(
                    if (darkTheme)
                        0xFF29273B.toInt()
                    else
                        0xFFFFFFFF.toInt()
                )
            }

            item.addView(
                TextView(this).apply {
                    text = past.word
                    textSize = 16f
                    setTypeface(typeface, Typeface.BOLD)

                    setTextColor(
                        if (darkTheme)
                            0xFFECEBFA.toInt()
                        else
                            0xFF292744.toInt()
                    )
                }
            )

            item.addView(
                TextView(this).apply {
                    text = past.meaning
                    textSize = 13f

                    setTextColor(
                        if (darkTheme)
                            0xFFCAC7DD.toInt()
                        else
                            0xFF69667E.toInt()
                    )
                }
            )

            item.addView(
                TextView(this).apply {
                    text =
                        "${past.level} • ${WordStore.formatTime(timestamp)}"

                    textSize = 10f
                    setTextColor(0xFF9996A8.toInt())
                }
            )

            val params = LinearLayout.LayoutParams(
                -1,
                -2
            ).apply {
                bottomMargin = dp(8)
            }

            historyContainer.addView(item, params)
        }
    }

    private fun showSection(section: LinearLayout) {

        homeSection.visibility =
            if (section == homeSection) View.VISIBLE else View.GONE

        translateSection.visibility =
            if (section == translateSection) View.VISIBLE else View.GONE

        quizSection.visibility =
            if (section == quizSection) View.VISIBLE else View.GONE
    }

    private fun applyTheme() {

        val pageColor =
            if (darkTheme) 0xFF171625.toInt()
            else 0xFFF5F6FC.toInt()

        val primaryText =
            if (darkTheme) 0xFFECEBFA.toInt()
            else 0xFF292744.toInt()

        val secondaryText =
            if (darkTheme) 0xFFB8B5CA.toInt()
            else 0xFF77758B.toInt()

        root.setBackgroundColor(pageColor)

        (root.parent as? View)?.setBackgroundColor(pageColor)

        themeButton.text =
            if (darkTheme) "☀ Açık tema"
            else "☾ Koyu tema"

        styleTextViews(root, primaryText)

        findViewById<TextView>(
            R.id.appSubtitle
        ).setTextColor(secondaryText)

        findViewById<TextView>(
            R.id.currentWord
        ).setTextColor(0xFFFFFFFF.toInt())

        findViewById<TextView>(
            R.id.currentMeaning
        ).setTextColor(0xFFE7E5FF.toInt())

        findViewById<TextView>(
            R.id.currentLevel
        ).setTextColor(0xFFC9C4FF.toInt())

        findViewById<TextView>(
            R.id.currentPronunciation
        ).setTextColor(0xFFC9C4FF.toInt())

        findViewById<TextView>(
            R.id.currentExample
        ).setTextColor(0xFFFFFFFF.toInt())

        listOf(
            R.id.progressText,
            R.id.historyEmpty,
            R.id.translationInput,
            R.id.translationOutput,
            R.id.quizProgress,
            R.id.trackingPanel
        ).forEach { id ->

            findViewById<View>(id).setBackgroundColor(
                if (darkTheme)
                    0xFF29273B.toInt()
                else
                    0xFFFFFFFF.toInt()
            )
        }

        findViewById<EditText>(
            R.id.translationInput
        ).apply {
            setTextColor(primaryText)
            setHintTextColor(secondaryText)
        }

        findViewById<TextView>(
            R.id.translationOutput
        ).setTextColor(primaryText)

        findViewById<TextView>(
            R.id.progressText
        ).setTextColor(primaryText)

        findViewById<TextView>(
            R.id.quizProgress
        ).setTextColor(primaryText)
    }

    private fun styleTextViews(
        view: View,
        color: Int
    ) {

        if (
            view is TextView &&
            view.id != R.id.currentWord &&
            view.id != R.id.currentMeaning &&
            view.id != R.id.currentLevel &&
            view.id != R.id.currentPronunciation &&
            view.id != R.id.currentExample
        ) {
            view.setTextColor(color)
        }

        if (view is android.view.ViewGroup) {

            for (index in 0 until view.childCount) {
                styleTextViews(view.getChildAt(index), color)
            }
        }
    }

    private fun enableTracking() {

        if (
            Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED &&
            !WordStore.hasAskedNotificationPermission(this) &&
            !permissionRequestInProgress
        ) {

            WordStore.setAskedNotificationPermission(this)
            permissionRequestInProgress = true

            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_NOTIFICATIONS
            )

            return
        }

        try {

            val serviceIntent =
                Intent(this, ScreenWakeService::class.java)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }

        } catch (_: Exception) {

            trackingSwitch.isChecked = false

            WordStore.setTrackingEnabled(this, false)

            Toast.makeText(
                this,
                "Otomatik güncelleme başlatılamadı.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    @Deprecated("Deprecated by Android, retained for compatibility")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {

        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == REQUEST_NOTIFICATIONS) {
            permissionRequestInProgress = false
            enableTracking()
        }
    }

    override fun onResume() {
        super.onResume()

        if (::currentWordView.isInitialized) {
            renderScreen()
        }
    }

    override fun onDestroy() {
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private data class Language(
        val name: String,
        val code: String
    )

    companion object {
        private const val REQUEST_NOTIFICATIONS = 7001
    }
}
