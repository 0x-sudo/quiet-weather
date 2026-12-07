package dev.quietweather

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Looper
import android.os.Process
import android.os.StrictMode
import androidx.work.Configuration
import dev.quietweather.widget.WidgetUpdater

class QuietWeatherApp : Application(), Configuration.Provider {
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder(StrictMode.getThreadPolicy())
                .detectDiskReads().detectDiskWrites().penaltyLog().build())
        }
        // This also runs on widget-only starts, where no Activity draws a frame.
        Looper.myQueue().addIdleHandler {
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                WidgetUpdater.schedule(this)
            }, "widget-schedule").start()
            false
        }
    }
}
