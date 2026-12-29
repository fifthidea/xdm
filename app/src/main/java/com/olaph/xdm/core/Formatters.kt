package com.olaph.xdm.core

import java.text.DateFormat
import java.util.Date

object Formatters {
    private val UNITS = arrayOf("KB", "MB", "GB", "TB")
    private val DATE_TIME = ThreadLocal.withInitial {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    }

    fun bytes(n: Long): String {
        if (n < 0) return "?"
        if (n < 1024) return "$n B"
        var v = n.toDouble()
        var i = -1
        while (v >= 1024 && i < UNITS.lastIndex) {
            v /= 1024; i++
        }
        return if (v >= 100.0) {
            "${Math.round(v)} ${UNITS[i]}"
        } else {
            val tenths = Math.round(v * 10.0)
            "${tenths / 10}.${tenths % 10} ${UNITS[i]}"
        }
    }

    fun speed(bytesPerSecond: Long): String = "${bytes(bytesPerSecond)}/s"

    fun eta(seconds: Long): String = when {
        seconds < 0 -> "--"
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
        seconds < 86_400 -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
        else -> "${seconds / 86_400}d ${(seconds % 86_400) / 3600}h"
    }

    fun dateTime(millis: Long): String = DATE_TIME.get()!!.format(Date(millis))
}
