package com.focustrace.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import com.focustrace.FocusTraceApplication

class FocusWidgetProvider : AppWidgetProvider() {
    private fun updater(context: Context) = (context.applicationContext as FocusTraceApplication).container.focusWidget

    override fun onEnabled(context: Context) { updater(context).reconcile() }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val result = goAsync()
        try { updater(context).update(appWidgetIds) { result.finish() } }
        catch (_: Exception) { result.finish() }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        updater(context).reconcile(appWidgetIds.toSet())
    }

    override fun onDisabled(context: Context) { updater(context).disabled() }
}
