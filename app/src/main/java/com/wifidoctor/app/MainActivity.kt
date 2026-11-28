package com.wifidoctor.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

object Ui {
    const val DEEP = 0xFF08524C.toInt()
    const val TEAL = 0xFF0A7C72.toInt()
    const val CORAL = 0xFFE2492B.toInt()
    const val BG = 0xFFEEF5F3.toInt()
    const val INK = 0xFF0D2826.toInt()
    const val MUTE = 0xFF4D6965.toInt()
    const val LINE = 0xFFD3E3DF.toInt()
    const val OK = 0xFF178A4C.toInt()
    const val WARN = 0xFFB86E00.toInt()
}

class MainActivity : Activity() {
    private lateinit var wifi: WifiManager
    private lateinit var results: LinearLayout
    private lateinit var status: TextView
    private lateinit var scanBtn: Button
    private lateinit var planInput: EditText
    private val handler = Handler(Looper.getMainLooper())
    private var receiver: BroadcastReceiver? = null
    private var busy = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        window.statusBarColor = Ui.DEEP
        buildUi()
    }

    override fun onDestroy() {
        unregister()
        super.onDestroy()
    }

    // ---------- UI helpers ----------
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun tv(text: String, size: Float = 16f, color: Int = Ui.INK, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(0f, 1.15f)
        }

    private fun card(stroke: Int = Ui.LINE, strokeDp: Int = 1): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(16))
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(16).toFloat()
            setStroke(dp(strokeDp), stroke)
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
    }

    private fun button(label: String, color: Int, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        setTextColor(Color.WHITE)
        textSize = 16f
        isAllCaps = false
        background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(12).toFloat()
        }
        minHeight = dp(50)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
    }

    private fun kv(c: LinearLayout, k: String, v: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
        }
        row.addView(tv(k, 15f, Ui.MUTE).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
        row.addView(tv(v, 15f, Ui.INK, true).apply { gravity = Gravity.END })
        c.addView(row)
    }

    private fun setStatus(s: String) {
        status.text = s
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(root)

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.DEEP)
            setPadding(dp(20), dp(28), dp(20), dp(24))
        }
        hero.addView(tv("หมอ WiFi", 32f, Color.WHITE, true))
        hero.addView(tv("สแกน WiFi รอบบ้าน หาช่องสัญญาณที่ว่างที่สุด ทดสอบความเร็ว แล้วบอกวิธีแก้ทีละขั้น", 15f, 0xFFB7D8D2.toInt()))
        root.addView(hero)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }
        root.addView(body)

        val c = card()
        c.addView(tv("ความเร็วแพ็กเกจเน็ตที่จ่ายอยู่ (ไม่บังคับ)", 14f, Ui.MUTE))
        planInput = EditText(this).apply {
            hint = "เช่น 500 (Mbps)"
            inputType = InputType.TYPE_CLASS_NUMBER
            textSize = 16f
            setText(getPreferences(Context.MODE_PRIVATE).getString("plan", ""))
        }
        c.addView(planInput)
        scanBtn = button("สแกนและวิเคราะห์", Ui.CORAL) { startFlow() }
        c.addView(scanBtn)
        status = tv("ใช้เวลาประมาณ 30 วินาที", 14f, Ui.MUTE).apply { setPadding(0, dp(10), 0, 0) }
        c.addView(status)
        body.addView(c)

        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(results)
        body.addView(tv("แอปเปลี่ยนค่าในเราเตอร์เองไม่ได้ เพราะต้องใช้รหัสผ่านของเราเตอร์ แต่จะเปิดหน้าตั้งค่าเราเตอร์ให้ พร้อมบอกว่าต้องตั้งค่าอะไร", 13f, Ui.MUTE))
        setContentView(scroll)
    }

    // ---------- flow ----------
    private fun hasLocation(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun locationOn(): Boolean {
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled else try {
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) || lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
        } catch (e: Exception) {
            true
        }
    }

    private fun startFlow() {
        if (busy) return
        if (!hasLocation()) {
            val p = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) p.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            requestPermissions(p.toTypedArray(), 1)
            return
        }
        if (!wifi.isWifiEnabled) {
            setStatus("WiFi ปิดอยู่ เปิด WiFi แล้วกดสแกนอีกครั้ง")
            openWifiPanel()
            return
        }
        if (!locationOn()) {
            AlertDialog.Builder(this)
                .setTitle("ต้องเปิดตำแหน่ง (Location)")
                .setMessage("Android จะให้แอปสแกน WiFi รอบๆ ได้ก็ต่อเมื่อเปิดตำแหน่งไว้ แอปนี้ไม่ได้เก็บหรือส่งตำแหน่งของคุณไปที่ไหน")
                .setPositiveButton("เปิดตำแหน่ง") { _, _ -> startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                .setNegativeButton("ยกเลิก", null)
                .show()
            return
        }
        val planText = planInput.text.toString().trim()
        getPreferences(Context.MODE_PRIVATE).edit().putString("plan", planText).apply()
        val plan = planText.toDoubleOrNull()

        busy = true
        scanBtn.isEnabled = false
        scanBtn.alpha = 0.6f
        results.removeAllViews()
        setStatus("กำลังสแกนหา WiFi รอบๆ…")
        scanWifi { list ->
            setStatus("พบ WiFi ${list.size} เครือข่าย กำลังทดสอบความเร็วเน็ต… (ประมาณ 20 วินาที)")
            Thread {
                val conn = readConnection()
                val speed = SpeedTest.run()
                val report = Analyzer.analyze(list, conn, speed, plan)
                runOnUiThread {
                    busy = false
                    scanBtn.isEnabled = true
                    scanBtn.alpha = 1f
                    scanBtn.text = "สแกนใหม่"
                    show(report)
                }
            }.start()
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (hasLocation()) startFlow()
        else setStatus("ต้องอนุญาตการเข้าถึงตำแหน่งก่อน Android ถึงจะให้แอปสแกน WiFi ได้")
    }

    private fun unregister() {
        receiver?.let { try { unregisterReceiver(it) } catch (e: Exception) { } }
        receiver = null
    }

    private fun scanWifi(done: (List<Net>) -> Unit) {
        var finished = false
        val finish: () -> Unit = {
            if (!finished) {
                finished = true
                unregister()
                val list = try {
                    wifi.scanResults.map { Net.from(it) }
                } catch (e: SecurityException) {
                    emptyList()
                }
                done(list)
            }
        }
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                handler.post { finish() }
            }
        }
        receiver = r
        val f = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_EXPORTED) else registerReceiver(r, f)
        @Suppress("DEPRECATION")
        val ok = try { wifi.startScan() } catch (e: Exception) { false }
        // Android จำกัดการสแกนไว้ 4 ครั้งต่อ 2 นาที ถ้าสแกนใหม่ไม่ได้ จะใช้ผลสแกนล่าสุดแทน
        handler.postDelayed({ finish() }, if (ok) 8000L else 600L)
    }

    @Suppress("DEPRECATION")
    private fun readConnection(): Conn? {
        val i = wifi.connectionInfo ?: return null
        if (i.frequency <= 0 || i.networkId == -1 && i.rssi <= -127) return null
        val ssid = (i.ssid ?: "").removePrefix("\"").removeSuffix("\"")
        val g = wifi.dhcpInfo?.gateway ?: 0
        val gw = if (g == 0) "192.168.1.1"
        else "${g and 0xff}.${(g shr 8) and 0xff}.${(g shr 16) and 0xff}.${(g shr 24) and 0xff}"
        return Conn(ssid, i.bssid ?: "", i.frequency, i.rssi, i.linkSpeed, gw)
    }

    private fun openWifiPanel() {
        val i = if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
        try {
            startActivity(i)
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
        }
    }

    private fun openRouter(r: Analyzer.Report) {
        val tip = "ตั้ง Channel → 2.4GHz: ช่อง ${r.best24}  ·  5GHz: ช่อง ${r.best5}\n" +
            "มักอยู่ในเมนู Wireless / WLAN / WiFi → Channel แล้วกด Save หรือ Apply\n" +
            "ชื่อผู้ใช้/รหัสผ่านอยู่บนสติกเกอร์ใต้เราเตอร์ (ZTE ของ NT มักใช้ชื่อผู้ใช้ admin)"
        startActivity(
            Intent(this, RouterActivity::class.java)
                .putExtra("url", "http://${r.gateway}")
                .putExtra("tip", tip)
        )
    }

    // ---------- results ----------
    private fun show(r: Analyzer.Report) {
        results.removeAllViews()
        setStatus("วิเคราะห์เสร็จแล้ว ติ๊กแต่ละข้อเมื่อทำเสร็จ แล้วกดสแกนใหม่เพื่อเช็กผล")

        val col = if (r.score >= 75) Ui.OK else if (r.score >= 50) Ui.WARN else Ui.CORAL
        val sc = card(col, 2)
        sc.addView(tv("คะแนนสุขภาพ WiFi", 14f, Ui.MUTE))
        sc.addView(tv("${r.score}/100", 44f, col, true))
        sc.addView(tv(r.verdict, 17f, Ui.INK, true))
        results.addView(sc)

        results.addView(tv("สิ่งที่ควรแก้ (เรียงจากสำคัญที่สุด)", 19f, Ui.INK, true).apply { setPadding(dp(4), dp(6), 0, dp(10)) })
        for (i in r.issues) results.addView(issueCard(i, r))
        results.addView(channelCard(r))
        results.addView(detailCard(r))
        results.addView(netListCard(r))
    }

    private fun issueCard(i: Analyzer.Issue, r: Analyzer.Report): View {
        val col = when (i.level) {
            0 -> Ui.CORAL
            1 -> Ui.WARN
            else -> Ui.OK
        }
        val c = card(col, 2)
        c.addView(tv(when (i.level) { 0 -> "สำคัญมาก"; 1 -> "ควรแก้"; else -> "แนะนำ" }, 13f, col, true))
        c.addView(tv(i.title, 18f, Ui.INK, true))
        c.addView(tv(i.detail, 15f, Ui.MUTE).apply { setPadding(0, dp(4), 0, dp(6)) })
        i.fixes.forEachIndexed { n, f ->
            c.addView(CheckBox(this).apply {
                text = "${n + 1}. $f"
                textSize = 15f
                setTextColor(Ui.INK)
                setPadding(dp(4), dp(6), 0, dp(6))
            })
        }
        when (i.action) {
            Analyzer.Action.ROUTER -> c.addView(button(i.actionLabel, Ui.TEAL) { openRouter(r) })
            Analyzer.Action.WIFI_SETTINGS -> c.addView(button(i.actionLabel, Ui.TEAL) { openWifiPanel() })
            Analyzer.Action.RESCAN -> c.addView(button(i.actionLabel, Ui.TEAL) { startFlow() })
            Analyzer.Action.NONE -> {}
        }
        return c
    }

    private fun channelCard(r: Analyzer.Report): View {
        val c = card()
        val myCh = r.conn?.let { Analyzer.channelOf(it.freq) } ?: 0
        val myBand = r.conn?.let { Analyzer.bandOf(it.freq) } ?: ""
        c.addView(tv("ช่องสัญญาณ (Channel) ที่แนะนำ", 18f, Ui.INK, true))
        c.addView(tv("2.4GHz: ช่อง ${r.best24}" + (if (myBand == "2.4") "   (ตอนนี้ใช้ช่อง $myCh)" else ""), 16f))
        c.addView(tv("5GHz: ช่อง ${r.best5}" + (if (myBand == "5") "   (ตอนนี้ใช้ช่อง $myCh)" else ""), 16f))
        c.addView(tv("ความแออัดของคลื่น 2.4GHz แต่ละช่อง (แถบยิ่งยาว ยิ่งแย่งกันใช้เยอะ)", 13f, Ui.MUTE).apply {
            setPadding(0, dp(12), 0, dp(6))
        })
        var max = 0.5
        for (ch in 1..13) if (r.cong24[ch] > max) max = r.cong24[ch]
        for (ch in 1..13) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(-1, dp(24))
            }
            row.addView(tv("$ch", 13f, Ui.MUTE).apply { layoutParams = LinearLayout.LayoutParams(dp(30), -2) })
            val barCol = when {
                ch == r.best24 -> Ui.OK
                myBand == "2.4" && ch == myCh -> Ui.CORAL
                else -> Ui.TEAL
            }
            val frac = (r.cong24[ch] / max).toFloat().coerceIn(0.02f, 1f)
            row.addView(View(this).apply {
                background = GradientDrawable().apply {
                    setColor(barCol)
                    cornerRadius = dp(4).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(0, dp(14), frac)
            })
            row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, dp(14), 1.001f - frac) })
            c.addView(row)
        }
        c.addView(tv("เขียว = ช่องที่แนะนำ   แดง = ช่องที่ใช้อยู่", 13f, Ui.MUTE).apply { setPadding(0, dp(6), 0, 0) })
        c.addView(button("เปิดหน้าตั้งค่าเราเตอร์ เพื่อเปลี่ยนช่อง", Ui.TEAL) { openRouter(r) })
        return c
    }

    private fun f1(d: Double?, unit: String): String = if (d == null) "วัดไม่ได้" else "${Analyzer.fmt(d)} $unit"

    private fun detailCard(r: Analyzer.Report): View {
        val c = card()
        c.addView(tv("รายละเอียดการเชื่อมต่อ", 18f, Ui.INK, true))
        val k = r.conn
        if (k != null) {
            kv(c, "ชื่อ WiFi", if (k.ssid.isEmpty() || k.ssid == "<unknown ssid>") "ไม่ทราบชื่อ" else k.ssid)
            kv(c, "คลื่น / ช่อง", "${Analyzer.bandOf(k.freq)}GHz / ช่อง ${Analyzer.channelOf(k.freq)}")
            kv(c, "ความแรงสัญญาณ", "${k.rssi} dBm")
            kv(c, "ความเร็วลิงก์", "${k.linkMbps} Mbps")
            kv(c, "ที่อยู่เราเตอร์", k.gateway)
        }
        kv(c, "ดาวน์โหลด", f1(r.speed.downMbps, "Mbps"))
        kv(c, "อัปโหลด", f1(r.speed.upMbps, "Mbps"))
        kv(c, "ความหน่วง (Ping)", f1(r.speed.pingMs, "ms"))
        kv(c, "ความนิ่ง (Jitter)", f1(r.speed.jitterMs, "ms"))
        return c
    }

    private fun netListCard(r: Analyzer.Report): View {
        val c = card()
        c.addView(tv("WiFi รอบๆ ที่พบ (${r.nets.size})", 18f, Ui.INK, true))
        c.addView(tv("เรียงจากสัญญาณแรงไปอ่อน", 13f, Ui.MUTE))
        val mine = r.conn?.ssid ?: ""
        for (n in r.nets.sortedByDescending { it.level }.take(30)) {
            val name = if (n.ssid.isEmpty()) "(ซ่อนชื่อ)" else n.ssid
            val label = if (mine.isNotEmpty() && n.ssid == mine) "$name  • ของคุณ" else name
            kv(c, label, "${n.band}G ช่อง ${n.channel} · ${n.level} dBm")
        }
        if (r.nets.isEmpty()) c.addView(tv("ไม่พบ WiFi รอบๆ ลองเปิดตำแหน่งแล้วสแกนใหม่", 15f, Ui.MUTE))
        return c
    }
}
