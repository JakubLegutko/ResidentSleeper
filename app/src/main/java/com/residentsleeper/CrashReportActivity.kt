package com.residentsleeper

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Self-contained diagnostic activity running in a separate :crash process
 * so startup stack traces remain visible and copyable even after the main process dies.
 */
class CrashReportActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val stackTrace = intent.getStringExtra(EXTRA_STACK_TRACE)
            ?: "No stack trace captured."

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121212"))
            setPadding(36, 96, 36, 48)
        }

        val title = TextView(this).apply {
            text = "ResidentSleeper Startup Crash (Beta Diagnostics)"
            setTextColor(Color.parseColor("#FF6B6B"))
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
        }
        root.addView(title)

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 24, 0, 24)
        }

        val copyBtn = Button(this).apply {
            text = "Copy Stack Trace"
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("ResidentSleeper Crash", stackTrace))
                Toast.makeText(this@CrashReportActivity, "Copied to clipboard", Toast.LENGTH_SHORT).show()
            }
        }
        buttonRow.addView(copyBtn)

        val restartBtn = Button(this).apply {
            text = "Retry Launch"
            setOnClickListener {
                val launch = Intent(this@CrashReportActivity, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
                startActivity(launch)
                finish()
            }
        }
        buttonRow.addView(restartBtn)
        root.addView(buttonRow)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val traceView = TextView(this).apply {
            text = stackTrace
            setTextColor(Color.parseColor("#E0E0E0"))
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        scroll.addView(traceView)
        root.addView(scroll)

        setContentView(root)
    }

    companion object {
        const val EXTRA_STACK_TRACE = "extra_stack_trace"
    }
}
