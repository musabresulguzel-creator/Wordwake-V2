
package com.wordwake.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.speech.tts.TextToSpeech
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var currentWordView: TextView
    private lateinit var currentMeaningView: TextView
    private lateinit var progressView: TextView
    private lateinit var historyContainer: LinearLayout
    private lateinit var historyEmpty: TextView
    private lateinit var trackingSwitch: Switch
    private lateinit var currentLevelView: TextView
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var permissionRequestInProgress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        currentWordView = findViewById(R.id.currentWord)
        currentMeaningView = findViewById(R.id.currentMeaning)
        currentLevelView = findViewById(R.id.currentLevel)

        textToSpeech = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            textToSpeech?.language = Locale.UK
        }

        progressView = findViewById(R.id.progressText)
        historyContainer = findViewById(R.id.historyContainer)
        historyEmpty = findViewById(R.id.historyEmpty)
        trackingSwitch = findViewById(R.id.trackingSwitch)

        findViewById<Button>(R.id.connectionTestButton).setOnClickListener {
            val resultView = findViewById<TextView>(R.id.connectionTestResult)
            val testButton = findViewById<Button>(R.id.connectionTestButton)

            resultView.text = "Bağlantılar test ediliyor...\nLütfen bekle."
            testButton.isEnabled = false

            OnlineWordSource.testConnections { result ->
                runOnUiThread {
                    resultView.text = result
                    testButton.isEnabled = true
                }
            }
        }

        WordStore.ensureCurrentWord(this)
        OnlineWordSource.replenish(this) {
            runOnUiThread {
                renderScreen()
                WordWidgetProvider.updateAll(this)
            }
        }

        trackingSwitch.isChecked = WordStore.isTrackingEnabled(this)

        findViewById<Button>(R.id.nextWordButton).setOnClickListener {
            if (WordStore.nextWord(this) == null) {
                OnlineWordSource.replenish(this) {
                    runOnUiThread {
                        WordStore.ensureCurrentWord(this)
                        renderScreen()
                        WordWidgetProvider.updateAll(this)
                    }
                }
            }

            OnlineWordSource.replenish(this) {
                runOnUiThread {
                    renderScreen()
                    WordWidgetProvider.updateAll(this)
                }
            }

            renderScreen()
            WordWidgetProvider.updateAll(this)
        }

        findViewById<Button>(R.id.pronounceButton).setOnClickListener {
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
                    "Telaffuz motoru hazırlanıyor. Biraz sonra tekrar dene.",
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

        levelButtons.forEach { (viewId, level) ->
            findViewById<Button>(viewId).setOnClickListener {
                WordStore.setSelectedLevel(this, level)
                WordStore.nextWord(this, level)

                OnlineWordSource.replenish(this) {
                    runOnUiThread {
                        renderScreen()
                        WordWidgetProvider.updateAll(this)
                    }
                }

                renderScreen()
                WordWidgetProvider.updateAll(this)
            }
        }

        trackingSwitch.setOnCheckedChangeListener { _, isChecked ->
            WordStore.setTrackingEnabled(this, isChecked)

            if (isChecked) {
                enableTracking()
            } else {
                stopService(Intent(this, ScreenWakeService::class.java))
                Toast.makeText(
                    this,
                    "Otomatik güncelleme kapatıldı.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        if (WordStore.isTrackingEnabled(this)) enableTracking()
        renderScreen()
    }

    override fun onResume() {
        super.onResume()

        if (::currentWordView.isInitialized) {
            renderScreen()

            OnlineWordSource.replenish(this) {
                runOnUiThread {
                    renderScreen()
                    WordWidgetProvider.updateAll(this)
                }
            }
        }
    }

    private fun enableTracking() {
        if (
            Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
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

        startTrackingService()
    }

    private fun startTrackingService() {
        try {
            val serviceIntent = Intent(this, ScreenWakeService::class.java)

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
                "Otomatik güncelleme başlatılamadı. Uygulamayı yeniden açıp deneyebilirsin.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    @Deprecated("Deprecated by Android, retained for broad device compatibility")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == REQUEST_NOTIFICATIONS) {
            permissionRequestInProgress = false
            startTrackingService()
        }
    }

    private fun renderScreen() {
        val word = WordStore.ensureCurrentWord(this)

        if (word == null) {
            currentWordView.text = "Well done!"
            currentMeaningView.text =
                "Bu seviyede kelime bulunamadı. İnternet bağlantını kontrol edip tekrar dene."
            currentLevelView.text = WordStore.selectedLevel(this)

            findViewById<Button>(R.id.nextWordButton).isEnabled = true
            findViewById<Button>(R.id.nextWordButton).text = "Yeni kelime getir"
        } else {
            currentWordView.text = word.word
            currentMeaningView.text = word.meaning
            currentLevelView.text =
                if (word.level == "Diğer") "Seviye doğrulanmadı" else word.level

            findViewById<Button>(R.id.nextWordButton).isEnabled = true
            findViewById<Button>(R.id.nextWordButton).text = "Yeni kelime"
        }

        val exampleView = findViewById<TextView>(R.id.currentExample)
        val pronunciationView = findViewById<TextView>(R.id.currentPronunciation)

        exampleView.text = word?.example?.let {
            if (it.isBlank()) "" else "Example: $it"
        } ?: ""

        pronunciationView.text =
            word?.pronunciation?.takeIf { it.isNotBlank() }
                ?.let { "IPA (ABD): $it" }.orEmpty()

        if (word != null) {
            OnlineWordSource.details(this, word) { example, ipa, meaning ->
                runOnUiThread {
                    if (!isFinishing && WordStore.currentWord(this)?.id == word.id) {
                        if (meaning.isNotBlank()) currentMeaningView.text = meaning

                        exampleView.text =
                            if (example.isBlank()) "Örnek cümle bulunamadı."
                            else "Example: $example"

                        pronunciationView.text =
                            if (ipa.isBlank()) "Yazılı telaffuz bulunamadı."
                            else "IPA (ABD): $ipa"
                    }
                }
            }
        }

        val seen = WordStore.seenCount(this)
        val remaining = WordStore.remainingCount(this)
        val allWords = WordStore.allWords(this)

        val levelSummary = listOf("A1", "A2", "B1", "B2", "C1")
            .joinToString("   •   ") { level ->
                "$level: ${allWords.count { it.level == level }}"
            }

        val onlineCount = allWords.count { it.id.startsWith("online_") }

        progressView.text =
            "$levelSummary\nGösterilen: $seen   •   Toplam havuz: ${allWords.size}   •   Çevrimiçi eklenen: $onlineCount\nSeçili seviye: ${WordStore.selectedLevel(this)}   •   Kalan: $remaining\nNot: A1–C1 etiketleri yaklaşık seviye gruplarıdır."

        val history = WordStore.history(this)
        historyContainer.removeAllViews()

        historyEmpty.visibility =
            if (history.isEmpty()) View.VISIBLE else View.GONE

        history.forEach { entry ->
            val (pastWord, timestamp) = entry

            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(15), dp(12), dp(15), dp(12))
                setBackgroundResource(R.drawable.bg_history_item)
            }

            val wordLine = TextView(this).apply {
                text = pastWord.word
                textSize = 15f
                setTextColor(0xFF292744.toInt())
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }

            val meaningLine = TextView(this).apply {
                text = pastWord.meaning
                textSize = 13f
                setTextColor(0xFF69667E.toInt())
                setPadding(0, dp(3), 0, 0)
            }

            val timeLine = TextView(this).apply {
                text = "${pastWord.level}  •  ${WordStore.formatTime(timestamp)}"
                textSize = 10f
                setTextColor(0xFF9996A8.toInt())
                setPadding(0, dp(5), 0, 0)
            }

            item.addView(wordLine)
            item.addView(meaningLine)
            item.addView(timeLine)

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }

            historyContainer.addView(item, params)
        }
    }

    override fun onDestroy() {
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_NOTIFICATIONS = 7001
    }
}
