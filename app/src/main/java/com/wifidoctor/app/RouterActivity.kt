package com.wifidoctor.app

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView

/** เปิดหน้าตั้งค่าเราเตอร์ในแอป พร้อมแถบบอกว่าต้องตั้งค่าอะไร */
class RouterActivity : Activity() {
    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = Ui.DEEP
        val d = resources.displayMetrics.density
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tip = TextView(this).apply {
            text = intent.getStringExtra("tip") ?: ""
            setTextColor(Color.WHITE)
            textSize = 15f
            setBackgroundColor(Ui.DEEP)
            val p = (14 * d).toInt()
            setPadding(p, p, p, p)
        }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            webViewClient = WebViewClient()
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        root.addView(tip)
        root.addView(web)
        setContentView(root)
        web.loadUrl(intent.getStringExtra("url") ?: "http://192.168.1.1")
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }
}
