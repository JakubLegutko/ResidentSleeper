package com.residentsleeper

import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Process
import android.util.Log
import com.residentsleeper.data.sync.FirestoreSyncManager
import com.residentsleeper.util.LocaleHelper
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.system.exitProcess

class ResidentSleeperApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (isCrashProcess()) return

        installCrashHandler()
        LocaleHelper.initLocale(this)
        FirestoreSyncManager.getInstance(this)
    }

    private fun isCrashProcess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getProcessName().endsWith(":crash")
        } else {
            false
        }
    }

    private fun installCrashHandler() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sw = StringWriter()
                sw.append("Thread: ${thread.name}\n")
                sw.append("App: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n")
                sw.append("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n")
                sw.append("Device: ${Build.MANUFACTURER} ${Build.MODEL}\n\n")
                throwable.printStackTrace(PrintWriter(sw))
                val report = sw.toString()
                Log.e("ResidentSleeperCrash", report)

                val intent = Intent(this, CrashReportActivity::class.java).apply {
                    putExtra(CrashReportActivity.EXTRA_STACK_TRACE, report)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION
                    )
                }
                startActivity(intent)
                Process.killProcess(Process.myPid())
                exitProcess(10)
            } catch (_: Throwable) {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }
}
