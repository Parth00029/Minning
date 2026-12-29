package com.example.ui

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {
    private val integerFormat: NumberFormat
        get() = NumberFormat.getIntegerInstance(Locale.US)

    fun formatHashrate(hs: Double): String {
        if (!hs.isFinite() || hs <= 0.0) return "0.0 H/s"
        return when {
            hs >= 1_000_000_000.0 -> String.format(Locale.US, "%.2f GH/s", hs / 1_000_000_000.0)
            hs >= 1_000_000.0 -> String.format(Locale.US, "%.2f MH/s", hs / 1_000_000.0)
            hs >= 1_000.0 -> String.format(Locale.US, "%.2f kH/s", hs / 1_000.0)
            else -> String.format(Locale.US, "%.1f H/s", hs)
        }
    }

    fun formatSats(sats: Long): String {
        return "${integerFormat.format(sats)} sat"
    }

    fun formatSatsAsBtc(sats: Long): String {
        val btc = sats / 100_000_000.0
        return String.format(Locale.US, "%.8f BTC", btc)
    }

    fun formatCount(value: Long): String = integerFormat.format(value)

    fun formatTime(timestampMs: Long?): String {
        if (timestampMs == null || timestampMs <= 0L) return "Never"
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        return fmt.format(Date(timestampMs))
    }

    fun formatDateTime(timestampMs: Long?): String {
        if (timestampMs == null || timestampMs <= 0L) return "—"
        val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.US)
        return fmt.format(Date(timestampMs))
    }

    fun formatDuration(startMs: Long, endMs: Long?): String {
        val end = endMs ?: System.currentTimeMillis()
        val totalSec = ((end - startMs) / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%dh %02dm", hours, mins)
        } else {
            String.format(Locale.US, "%02dm %02ds", mins, secs)
        }
    }
}
