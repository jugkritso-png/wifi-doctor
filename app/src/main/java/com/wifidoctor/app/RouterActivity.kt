package com.wifidoctor.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/** เปิดหน้าตั้งค่าเราเตอร์ในแอป พร้อมแถบบอกว่าต้องตั้งค่าอะไร */
class RouterActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var info: TextView
    private var gw = "192.168.1.1"

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun isLocal(host: String?): Boolean {
        if (host == null) return false
        return host.startsWith("192.168.") || host.startsWith("10.") || host.matches(Regex("^172\\.(1[6-9]|2\\d|3[01])\\..*"))
    }

    private fun chip(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(Ui.TEAL)
            cornerRadius = dp(18).toFloat()
        }
        minHeight = dp(40)
        setPadding(dp(14), 0, dp(14), 0)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-2, dp(40)).apply { rightMargin = dp(8) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = Ui.DEEP
        val url = intent.getStringExtra("url") ?: "http://192.168.1.1"
        gw = Uri.parse(url).host ?: "192.168.1.1"

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.DEEP)
            setPadding(dp(14), dp(12), dp(14), dp(10))
        }
        top.addView(TextView(this).apply {
            text = intent.getStringExtra("tip") ?: ""
            setTextColor(Color.WHITE)
            textSize = 15f
        })
        info = TextView(this).apply {
            setTextColor(0xFFFFD2C7.toInt())
            textSize = 14f
            setPadding(0, dp(6), 0, dp(4))
        }
        top.addView(info)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(chip("http://$gw") { load("http://$gw") })
        row.addView(chip("https://$gw") { load("https://$gw") })
        row.addView(chip("192.168.1.1") { load("http://192.168.1.1") })
        row.addView(chip("192.168.0.1") { load("http://192.168.0.1") })
        row.addView(chip("เปิดใน Chrome") {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web.url ?: "http://$gw")))
            } catch (e: Exception) {
                info.text = "เปิดเบราว์เซอร์ไม่ได้"
            }
        })
        top.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        })
        root.addView(top)

        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.javaScriptCanOpenWindowsAutomatically = true
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, u: String?, favicon: android.graphics.Bitmap?) {
                    info.text = "กำลังเปิด $u …"
                }

                override fun onPageFinished(view: WebView?, u: String?) {
                    info.text = "ถ้าหน้าว่างหรือกดล็อกอินไม่ได้ ลองปุ่มด้านล่าง หรือกด \"เปิดใน Chrome\""
                }

                override fun onReceivedError(view: WebView?, req: WebResourceRequest?, err: WebResourceError?) {
                    if (req?.isForMainFrame == true) {
                        info.text = "เปิดหน้าเราเตอร์ไม่ได้ (${err?.description}) ลองปุ่ม https หรือที่อยู่อื่นด้านล่าง และเช็กว่ามือถือต่อ WiFi บ้านอยู่ ไม่ได้ใช้เน็ตมือถือหรือ VPN"
                    }
                }

                // เราเตอร์หลายรุ่น (เช่น ZTE) ใช้ https กับใบรับรองที่ออกเอง ให้ผู้ใช้เลือกว่าจะเปิดต่อหรือไม่ เฉพาะที่อยู่ในบ้านเท่านั้น
                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                    val host = Uri.parse(error?.url ?: "").host
                    if (!isLocal(host)) {
                        handler?.cancel()
                        return
                    }
                    AlertDialog.Builder(this@RouterActivity)
                        .setTitle("เราเตอร์ใช้ใบรับรองของตัวเอง")
                        .setMessage("หน้า $host เป็นเราเตอร์ในบ้านคุณ ซึ่งมักใช้ใบรับรองที่ออกเอง เปิดต่อได้ถ้าคุณต่อ WiFi บ้านของตัวเองอยู่")
                        .setPositiveButton("เปิดต่อ") { _, _ -> handler?.proceed() }
                        .setNegativeButton("ยกเลิก") { _, _ -> handler?.cancel() }
                        .setCancelable(false)
                        .show()
                }
            }
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        root.addView(web)
        setContentView(root)
        load(url)
    }

    private fun load(u: String) {
        web.loadUrl(u)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }
}
