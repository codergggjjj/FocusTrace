package com.focustrace

import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import com.focustrace.statistics.StatisticsPeriod
import com.focustrace.statistics.statisticsRange
import com.focustrace.widget.FocusWidgetModel
import com.focustrace.widget.FocusWidgetProvider
import com.focustrace.widget.focusWidgetOpenIntent
import com.focustrace.widget.focusWidgetViews
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FocusWidgetViewsTest {
    @Test fun actualRemoteViewsShowGoalAndGenericStatusAndOpenIntent() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val range = statisticsRange(LocalDate.of(2026, 1, 5), StatisticsPeriod.DAY, ZoneId.of("Asia/Shanghai"))
        @Suppress("DEPRECATION")
        val info = context.packageManager.getReceiverInfo(ComponentName(context, FocusWidgetProvider::class.java),
            PackageManager.GET_META_DATA)
        assertFalse(info.exported)
        assertNotNull(info.metaData.getInt("android.appwidget.provider").takeIf { it != 0 })
        instrumentation.runOnMainSync {
            val parent = FrameLayout(context)
            val model = FocusWidgetModel(range, 3600L, 120, 3)
            val view = focusWidgetViews(context, model).apply(context, parent)
            assertEquals("1月5日 · 专注", view.findViewById<TextView>(R.id.widget_date).text.toString())
            assertEquals("1h", view.findViewById<TextView>(R.id.widget_duration).text.toString())
            assertEquals("目标 2h · 50%", view.findViewById<TextView>(R.id.widget_goal).text.toString())
            assertEquals("休息中 · 打开专迹", view.findViewById<TextView>(R.id.widget_status).text.toString())
            val progress = view.findViewById<ProgressBar>(R.id.widget_progress)
            assertEquals(View.VISIBLE, progress.visibility)
            assertEquals(50, progress.progress)
            assertTrue(view.findViewById<View>(R.id.widget_root).hasOnClickListeners())

            val noGoal = focusWidgetViews(context, model.copy(targetMinutes = 0, timerStatus = null))
                .apply(context, parent)
            assertEquals(View.GONE, noGoal.findViewById<ProgressBar>(R.id.widget_progress).visibility)
            assertEquals("未设学习目标", noGoal.findViewById<TextView>(R.id.widget_goal).text.toString())
            assertEquals("打开专迹", noGoal.findViewById<TextView>(R.id.widget_status).text.toString())
            val open = focusWidgetOpenIntent(context)
            assertEquals(context.packageName, open.creatorPackage)
            if (Build.VERSION.SDK_INT >= 31) assertTrue(open.isImmutable)
        }
    }
}
