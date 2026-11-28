package com.wifidoctor.app

import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

object SpeedTest {
    data class Result(val downMbps: Double?, val upMbps: Double?, val pingMs: Double?, val jitterMs: Double?)

    fun run(): Result {
        val lat = latency()
        val down = download()
        val up = if (down != null) upload() else null
        return Result(down, up, lat?.first, lat?.second)
    }

    /** วัดเวลาเปิดการเชื่อมต่อ TCP ไปยัง 1.1.1.1 (ใช้แทน ping เพราะแอปทั่วไปส่ง ICMP ไม่ได้) */
    private fun latency(): Pair<Double, Double>? {
        val t = mutableListOf<Double>()
        repeat(7) {
            try {
                Socket().use { s ->
                    val a = System.nanoTime()
                    s.connect(InetSocketAddress("1.1.1.1", 443), 3000)
                    t.add((System.nanoTime() - a) / 1e6)
                }
            } catch (e: Exception) {
            }
        }
        if (t.isEmpty()) return null
        val sorted = t.sorted()
        val med = sorted[sorted.size / 2]
        val jit = if (t.size > 1) t.zipWithNext { x, y -> Math.abs(x - y) }.average() else 0.0
        return Pair(med, jit)
    }

    private fun download(): Double? = try {
        val c = URL("https://speed.cloudflare.com/__down?bytes=100000000").openConnection() as HttpURLConnection
        c.connectTimeout = 5000
        c.readTimeout = 5000
        val buf = ByteArray(64 * 1024)
        var total = 0L
        val ins = c.inputStream
        val start = System.nanoTime()
        while (true) {
            val n = ins.read(buf)
            if (n < 0) break
            total += n
            if (System.nanoTime() - start > 10_000_000_000L) break
        }
        val sec = (System.nanoTime() - start) / 1e9
        try { ins.close() } catch (e: Exception) { }
        c.disconnect()
        if (sec <= 0 || total < 100_000) null else total * 8 / sec / 1e6
    } catch (e: Exception) {
        null
    }

    private fun upload(): Double? = try {
        val c = URL("https://speed.cloudflare.com/__up").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.setChunkedStreamingMode(64 * 1024)
        c.connectTimeout = 5000
        c.readTimeout = 15000
        c.setRequestProperty("Content-Type", "application/octet-stream")
        val buf = ByteArray(64 * 1024) { (it % 251).toByte() }
        val start = System.nanoTime()
        var total = 0L
        val out = c.outputStream
        while (total < 40_000_000L && System.nanoTime() - start < 8_000_000_000L) {
            out.write(buf)
            total += buf.size
        }
        out.flush()
        out.close()
        val code = c.responseCode
        val sec = (System.nanoTime() - start) / 1e9
        c.disconnect()
        if (code >= 400 || total < 100_000) null else total * 8 / sec / 1e6
    } catch (e: Exception) {
        null
    }
}
