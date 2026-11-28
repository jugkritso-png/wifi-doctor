package com.wifidoctor.app

import android.net.wifi.ScanResult

data class Net(
    val ssid: String,
    val bssid: String,
    val freq: Int,
    val level: Int,
    val width: Int,
    val center: Int
) {
    val channel: Int get() = Analyzer.channelOf(freq)
    val band: String get() = Analyzer.bandOf(freq)

    companion object {
        @Suppress("DEPRECATION")
        fun from(r: ScanResult): Net = Net(
            r.SSID ?: "",
            r.BSSID ?: "",
            r.frequency,
            r.level,
            r.channelWidth,
            r.centerFreq0
        )
    }
}

data class Conn(
    val ssid: String,
    val bssid: String,
    val freq: Int,
    val rssi: Int,
    val linkMbps: Int,
    val gateway: String
)

object Analyzer {
    enum class Action { NONE, ROUTER, WIFI_SETTINGS, RESCAN }

    data class Issue(
        val level: Int, // 0 = สำคัญมาก, 1 = ควรแก้, 2 = แนะนำ/ปกติ
        val title: String,
        val detail: String,
        val fixes: List<String>,
        val action: Action = Action.NONE,
        val actionLabel: String = ""
    )

    class Report(
        val score: Int,
        val verdict: String,
        val conn: Conn?,
        val speed: SpeedTest.Result,
        val nets: List<Net>,
        val cong24: DoubleArray,
        val best24: Int,
        val best5: Int,
        val issues: List<Issue>,
        val gateway: String
    )

    private val FIVE_OK = listOf(36, 40, 44, 48, 149, 153, 157, 161)

    fun channelOf(f: Int): Int = when {
        f == 2484 -> 14
        f in 2412..2472 -> (f - 2407) / 5
        f in 5000..5900 -> (f - 5000) / 5
        f in 5925..7125 -> (f - 5950) / 5
        else -> 0
    }

    fun bandOf(f: Int): String = when {
        f < 3000 -> "2.4"
        f < 5925 -> "5"
        else -> "6"
    }

    private fun weight(level: Int): Double = ((level + 100) / 40.0).coerceIn(0.1, 1.5)

    private fun halfWidth(w: Int): Int = when (w) {
        1 -> 4
        2 -> 8
        3, 4 -> 16
        5 -> 32
        else -> 2
    }

    /** น้ำหนักของ WiFi อื่นที่ทับช่อง 5GHz ช่องนี้ */
    private fun load5(others: List<Net>, ch: Int): Double {
        var sum = 0.0
        for (n in others) {
            if (n.band != "5") continue
            val mid = if (n.center > 0) channelOf(n.center) else n.channel
            if (Math.abs(ch - mid) < halfWidth(n.width) + 2) sum += weight(n.level)
        }
        return sum
    }

    fun analyze(nets: List<Net>, conn: Conn?, sp: SpeedTest.Result, plan: Double?): Report {
        val issues = mutableListOf<Issue>()
        var score = 100
        val mySsid = conn?.ssid ?: ""
        val others = nets.filter { mySsid.isEmpty() || it.ssid != mySsid }

        // ความแออัดของ 2.4GHz (ช่องที่ห่างกันน้อยกว่า 5 ช่องจะรบกวนกัน)
        val cong = DoubleArray(15)
        for (n in others) {
            if (n.band != "2.4") continue
            for (c in 1..13) {
                val d = Math.abs(c - n.channel)
                if (d < 5) cong[c] += weight(n.level) * (1 - d / 5.0)
            }
        }
        val best24 = listOf(1, 6, 11).minByOrNull { cong[it] } ?: 1
        val best5 = FIVE_OK.minByOrNull { load5(others, it) } ?: 36
        val count24 = others.count { it.band == "2.4" }

        if (conn == null) {
            issues += Issue(
                0, "ยังไม่ได้เชื่อมต่อ WiFi",
                "มือถือไม่ได้ต่อ WiFi อยู่ แอปจึงตรวจได้แค่ WiFi รอบๆ",
                listOf("เชื่อมต่อ WiFi บ้านก่อน", "แล้วกดสแกนอีกครั้ง"),
                Action.WIFI_SETTINGS, "เปิดตั้งค่า WiFi"
            )
            score -= 40
        } else {
            val r = conn.rssi
            if (r < -70) {
                issues += Issue(
                    0, "สัญญาณอ่อนมาก ($r dBm)",
                    "มือถืออยู่ไกลเราเตอร์เกินไป หรือมีผนัง/พื้นบังอยู่ สัญญาณที่ดีควรแรงกว่า -60 dBm",
                    listOf(
                        "ลองเดินเข้าใกล้เราเตอร์แล้วสแกนใหม่ ถ้าดีขึ้นมาก แปลว่าปัญหาคือระยะทาง",
                        "ย้ายเราเตอร์ไปไว้กลางบ้าน ในที่สูงและโล่ง ห่างจากตู้เหล็กและไมโครเวฟ",
                        "บ้านหลายชั้นหรือบ้านกว้าง: ใช้ระบบ Mesh WiFi หรือเดินสาย LAN ไปติด Access Point"
                    ), Action.RESCAN, "สแกนใหม่"
                )
                score -= 25
            } else if (r < -60) {
                issues += Issue(
                    1, "สัญญาณปานกลาง ($r dBm)",
                    "ยังพอใช้ได้ แต่ความเร็วจะลดลงเมื่ออยู่ห่างเราเตอร์มากขึ้น",
                    listOf("ถ้าห้องนี้ใช้งานบ่อย ให้ขยับเราเตอร์มาใกล้ขึ้น หรือเพิ่มจุดกระจายสัญญาณ")
                )
                score -= 10
            }

            val myBand = bandOf(conn.freq)
            val myCh = channelOf(conn.freq)
            if (myBand == "2.4") {
                val same5 = nets.filter { it.ssid == mySsid && it.band == "5" }.maxByOrNull { it.level }
                if (same5 != null && same5.level > -72) {
                    issues += Issue(
                        1, "กำลังต่อคลื่น 2.4GHz ทั้งที่มี 5GHz ให้ใช้",
                        "เราเตอร์ของคุณปล่อยคลื่น 5GHz ด้วย (สัญญาณ ${same5.level} dBm) ซึ่งเร็วกว่าและแออัดน้อยกว่ามาก",
                        listOf(
                            "เปิดตั้งค่า WiFi แล้วเลือกเครือข่ายเดียวกันที่เป็น 5GHz (ชื่อมักมี 5G ต่อท้าย)",
                            "ถ้าชื่อเดียวกันทั้งสองคลื่น ให้แยกชื่อในหน้าตั้งค่าเราเตอร์ เช่น บ้าน และ บ้าน_5G"
                        ), Action.WIFI_SETTINGS, "เปิดตั้งค่า WiFi"
                    )
                    score -= 10
                } else if (same5 == null) {
                    issues += Issue(
                        2, "ไม่พบคลื่น 5GHz ของเราเตอร์คุณ",
                        "อาจปิดคลื่น 5GHz ไว้ อยู่ไกลเกินไป หรือเราเตอร์รุ่นเก่าที่ไม่มี 5GHz",
                        listOf(
                            "เข้าหน้าตั้งค่าเราเตอร์ แล้วดูว่ามีเมนู 5GHz หรือไม่ ถ้ามีให้เปิดใช้",
                            "ถ้าไม่มี ให้ขอเปลี่ยนเป็นเราเตอร์รุ่นใหม่ (WiFi 5 หรือ WiFi 6) จากผู้ให้บริการ"
                        ), Action.ROUTER, "เปิดหน้าตั้งค่าเราเตอร์"
                    )
                    score -= 5
                }
                val cur = cong[myCh.coerceIn(1, 13)]
                val b = cong[best24]
                if (myCh != best24 && cur > b * 1.4 + 0.3) {
                    issues += Issue(
                        0, "ช่อง $myCh แออัด ควรเปลี่ยนเป็นช่อง $best24",
                        "พบ WiFi ของบ้านอื่น $count24 เครือข่ายบนคลื่น 2.4GHz ช่องที่คุณใช้อยู่ถูกรบกวนมากกว่าช่อง $best24 ประมาณ ${String.format(java.util.Locale.US, "%.1f", cur / Math.max(b, 0.1))} เท่า",
                        listOf(
                            "กดปุ่มด้านล่างเพื่อเปิดหน้าตั้งค่าเราเตอร์ แล้วล็อกอิน (รหัสมักติดอยู่ใต้เราเตอร์)",
                            "ไปที่เมนู Wireless / WLAN / WiFi แล้วหาหัวข้อ Channel",
                            "เปลี่ยนจาก Auto หรือช่อง $myCh เป็นช่อง $best24 แล้วกดบันทึก (Save / Apply)",
                            "รอให้ WiFi ต่อใหม่ แล้วกลับมากดสแกนอีกครั้งเพื่อเช็กผล"
                        ), Action.ROUTER, "เปิดหน้าตั้งค่าเราเตอร์"
                    )
                    score -= 15
                }
            } else if (myBand == "5") {
                val cur = load5(others, myCh)
                val b = load5(others, best5)
                if (myCh != best5 && cur > b + 0.8) {
                    issues += Issue(
                        1, "ช่อง 5GHz ที่ใช้อยู่ ($myCh) มีบ้านอื่นใช้ด้วย",
                        "ช่อง $best5 ว่างกว่า",
                        listOf(
                            "เปิดหน้าตั้งค่าเราเตอร์ ไปที่ WiFi 5GHz แล้วหาหัวข้อ Channel",
                            "เปลี่ยนเป็นช่อง $best5 แล้วกดบันทึก",
                            "กลับมาสแกนใหม่เพื่อเช็กผล"
                        ), Action.ROUTER, "เปิดหน้าตั้งค่าเราเตอร์"
                    )
                    score -= 10
                }
            }
            if (conn.linkMbps in 1..50) {
                issues += Issue(
                    1, "ความเร็วลิงก์ระหว่างมือถือกับเราเตอร์ต่ำ (${conn.linkMbps} Mbps)",
                    "แม้เน็ตจากผู้ให้บริการจะเร็ว มือถือก็ใช้ได้ไม่เกินค่านี้",
                    listOf("เข้าใกล้เราเตอร์มากขึ้น", "เปลี่ยนไปต่อคลื่น 5GHz")
                )
                score -= 8
            }
        }

        if (count24 >= 15) {
            issues += Issue(
                2, "รอบตัวมี WiFi 2.4GHz เยอะมาก ($count24 เครือข่าย)",
                "มักเจอในคอนโด หอพัก หรือตึกแถว คลื่น 2.4GHz จะชนกันง่าย",
                listOf("มือถือ คอม และทีวี ใช้ 5GHz ให้มากที่สุด", "ใช้ 2.4GHz กับอุปกรณ์ที่จำเป็นเท่านั้น เช่น กล้องวงจรปิด หรือปลั๊กอัจฉริยะ")
            )
        }

        val down = sp.downMbps
        if (conn != null && down == null) {
            issues += Issue(
                0, "ต่อ WiFi ได้ แต่ออกอินเทอร์เน็ตไม่ได้",
                "มือถือคุยกับเราเตอร์ได้ แต่เราเตอร์ส่งข้อมูลออกเน็ตไม่ได้",
                listOf(
                    "ดูไฟที่เราเตอร์: ถ้าไฟ LOS เป็นสีแดงหรือกระพริบ แปลว่าสายไฟเบอร์มีปัญหา ให้โทรแจ้งผู้ให้บริการ",
                    "ถอดปลั๊กเราเตอร์ รอ 30 วินาที แล้วเสียบใหม่ จากนั้นรอ 3 นาที",
                    "เช็กว่าค้างชำระค่าเน็ตหรือไม่"
                ), Action.RESCAN, "ทดสอบใหม่"
            )
            score -= 30
        } else if (down != null) {
            val goodSignal = conn != null && conn.rssi >= -65
            if (plan != null && plan > 0 && down < plan * 0.3 && goodSignal) {
                issues += Issue(
                    0, "ความเร็วได้ไม่ถึง 30% ของแพ็กเกจ",
                    "วัดได้ ${fmt(down)} จาก ${fmt(plan)} Mbps ทั้งที่สัญญาณ WiFi ดี ปัญหาจึงน่าจะอยู่ที่เราเตอร์หรือสายของผู้ให้บริการ",
                    listOf(
                        "รีสตาร์ทเราเตอร์ แล้วทดสอบใหม่",
                        "ถ้ายังช้า ให้โทรแจ้งผู้ให้บริการพร้อมผลวัดนี้ (AIS 1175, True 1242, 3BB 1530, NT 1888)",
                        "เราเตอร์อายุเกิน 4–5 ปี: ขอเปลี่ยนเป็นรุ่นใหม่"
                    ), Action.RESCAN, "ทดสอบใหม่"
                )
                score -= 25
            } else if (plan != null && plan > 0 && down < plan * 0.6) {
                issues += Issue(
                    1, "ความเร็วได้ราว ${(down / plan * 100).toInt()}% ของแพ็กเกจ",
                    "ยังพอใช้ได้ แต่ควรได้มากกว่านี้",
                    listOf("ทำตามข้อแนะนำเรื่องช่องสัญญาณและคลื่น 5GHz ด้านบน", "ปิดการดาวน์โหลดหรืออัปเดตอัตโนมัติในเครื่องอื่นระหว่างใช้งาน")
                )
                score -= 10
            } else if (plan == null && down < 10) {
                issues += Issue(
                    1, "ความเร็วดาวน์โหลดต่ำ (${fmt(down)} Mbps)",
                    "ดูวิดีโอ HD หรือประชุมออนไลน์จะกระตุก",
                    listOf("กรอกความเร็วแพ็กเกจด้านบน แอปจะวิเคราะห์ได้แม่นขึ้น", "รีสตาร์ทเราเตอร์แล้วทดสอบใหม่")
                )
                score -= 12
            }
        }
        val ping = sp.pingMs
        if (ping != null && ping > 100) {
            issues += Issue(
                0, "ความหน่วงสูงมาก (Ping ${fmt(ping)} ms)",
                "เกมจะแลค วิดีโอคอลจะดีเลย์ แม้ความเร็วจะดูสูงก็ตาม",
                listOf(
                    "ให้คนในบ้านหยุดดาวน์โหลด หรือหยุดอัปโหลดรูปขึ้นคลาวด์ชั่วคราว แล้วทดสอบใหม่",
                    "เปิด QoS ในหน้าตั้งค่าเราเตอร์ (ถ้ามี)",
                    "เครื่องที่ใช้เล่นเกมหรือประชุม: ใช้สาย LAN"
                )
            )
            score -= 15
        } else if (ping != null && ping > 50) {
            issues += Issue(1, "ความหน่วงค่อนข้างสูง (Ping ${fmt(ping)} ms)", "ใช้งานทั่วไปได้ แต่เกมและวิดีโอคอลจะรู้สึกหน่วง",
                listOf("ต่อคลื่น 5GHz และอยู่ใกล้เราเตอร์", "ลดจำนวนเครื่องที่ใช้เน็ตหนักพร้อมกัน"))
            score -= 7
        }
        val jit = sp.jitterMs
        if (jit != null && jit > 30) {
            issues += Issue(1, "เน็ตไม่นิ่ง (Jitter ${fmt(jit)} ms)", "ความหน่วงขึ้นลงมาก ทำให้เสียงในวิดีโอคอลขาดเป็นช่วงๆ",
                listOf("เปลี่ยนช่องสัญญาณตามคำแนะนำ", "ใช้ 5GHz หรือสาย LAN"))
            score -= 7
        }
        val up = sp.upMbps
        if (up != null && up < 5) {
            issues += Issue(2, "อัปโหลดต่ำ (${fmt(up)} Mbps)", "ส่งไฟล์ ไลฟ์สด หรือเปิดกล้องในวิดีโอคอลจะไม่ลื่น",
                listOf("หยุดการสำรองข้อมูลขึ้นคลาวด์ระหว่างประชุม", "เช็กกับผู้ให้บริการว่าแพ็กเกจให้อัปโหลดเท่าไร"))
            score -= 5
        }

        if (issues.isEmpty()) {
            issues += Issue(2, "WiFi ของคุณอยู่ในเกณฑ์ดี", "ไม่พบปัญหาที่ต้องแก้",
                listOf("ถ้ายังรู้สึกช้าเป็นบางช่วง ให้กดสแกนตอนที่ช้าอยู่", "รีสตาร์ทเราเตอร์เดือนละครั้ง"))
        }
        score = score.coerceIn(5, 100)
        val verdict = when {
            score >= 75 -> "สุขภาพดี ปรับนิดหน่อยก็พอ"
            score >= 50 -> "พอใช้ มีจุดที่ควรแก้"
            else -> "มีปัญหา ทำตามวิธีแก้ด้านล่าง"
        }
        return Report(score, verdict, conn, sp, nets, cong, best24, best5,
            issues.sortedBy { it.level }, conn?.gateway ?: "192.168.1.1")
    }

    fun fmt(d: Double): String = String.format(java.util.Locale.US, "%.1f", d)
}
