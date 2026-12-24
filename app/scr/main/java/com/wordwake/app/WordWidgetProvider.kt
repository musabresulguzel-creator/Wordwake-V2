package com.wordwake.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class WordWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        WordStore.ensureCurrentWord(context)
        appWidgetIds.forEach { updateOne(context, manager, it) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (ACTION_NEXT_WORD == intent.action) {
            WordStore.nextWord(context)
            updateAll(context)
        }
    }

    companion object {
        const val ACTION_NEXT_WORD = "com.wordwake.app.NEXT_WORD"

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, WordWidgetProvider::class.java))
            ids.forEach { updateOne(context, manager, it) }
        }

        private fun updateOne(context: Context, manager: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_word)
            val word = WordStore.ensureCurrentWord(context)

            if (word == null) {
                views.setTextViewText(R.id.widget_word, "Well done!")
                views.setTextViewText(R.id.widget_meaning, "Bu seviyedeki kelimeleri tamamladın.")
                views.setTextViewText(R.id.widget_level, WordStore.selectedLevel(context))
                views.setTextViewText(R.id.widget_next, "TAMAMLANDI")
                views.setViewVisibility(R.id.widget_next, android.view.View.GONE)
            } else {
                views.setTextViewText(R.id.widget_word, word.word)
                views.setTextViewText(R.id.widget_meaning, word.meaning)
                views.setTextViewText(R.id.widget_level, if (word.level == "Diğer") "Seviye doğrulanmadı" else word.level)
                views.setTextViewText(R.id.widget_next, "YENİ KELİME  ›")
                views.setViewVisibility(R.id.widget_next, android.view.View.VISIBLE)
            }

            val nextIntent = Intent(context, WordWidgetProvider::class.java).apply {
                action = ACTION_NEXT_WORD
            }
            val nextPending = PendingIntent.getBroadcast(
                context,
                appWidgetId,
                nextIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_next, nextPending)

            val openIntent = PendingIntent.getActivity(
                context,
                appWidgetId + 10000,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openIntent)
            manager.updateAppWidget(appWidgetId, views)
        }
    }
}
