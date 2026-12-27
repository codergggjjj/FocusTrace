package com.focustrace
import android.app.Application
import com.focustrace.data.AppContainer
class FocusTraceApplication : Application() {
    val container by lazy { AppContainer(this) }
    override fun onCreate() {
        super.onCreate()
        container.focusWidget.reconcile()
        val monitor = container.screenFocusMonitor
        monitor.register()
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(
            com.focustrace.lifecycle.AppLifecycleObserver(monitor::onBackground) {
                monitor.onForeground()
                container.focusWidget.reconcile()
            }
        )
    }
}
