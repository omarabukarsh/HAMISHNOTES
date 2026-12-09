// طبقة توافق iOS: String.format و "...".format(...) كما في جافا (الصيغ التي يستخدمها التطبيق)
package com.hamishnotes.app

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

fun String.format(vararg args: Any?): String = javaFormat(this, args)
fun String.format(locale: java.util.Locale?, vararg args: Any?): String = javaFormat(this, args)
fun String.Companion.format(fmt: String, vararg args: Any?): String = javaFormat(fmt, args)
fun String.Companion.format(locale: java.util.Locale?, fmt: String, vararg args: Any?): String = javaFormat(fmt, args)

private val spec = Regex("%(\\d+\\$)?([-#+ 0,(]*)(\\d+)?(\\.\\d+)?([a-zA-Z%])")

fun javaFormat(fmt: String, args: Array<out Any?>): String {
    var next = 0
    return spec.replace(fmt) { m ->
        val conv = m.groupValues[5]
        if (conv == "%") return@replace "%"
        if (conv == "n") return@replace "\n"
        val idx = m.groupValues[1].takeIf { it.isNotEmpty() }?.dropLast(1)?.toInt()?.minus(1) ?: next++
        val flags = m.groupValues[2]
        val width = m.groupValues[3].toIntOrNull() ?: 0
        val prec = m.groupValues[4].takeIf { it.isNotEmpty() }?.drop(1)?.toInt()
        val a = args.getOrNull(idx)
        var body = when (conv) {
            "d" -> (a as Number).toLong().toString().let { if (flags.contains(',')) group(it) else it }
            "s", "S" -> a.toString().let { if (prec != null) it.take(prec) else it }.let { if (conv == "S") it.uppercase() else it }
            "f" -> fixed((a as Number).toDouble(), prec ?: 6)
            "e" -> (a as Number).toDouble().toString()
            "x", "X" -> hex(a, conv == "X")
            "c" -> a.toString()
            "b" -> a.toString()
            else -> a.toString()
        }
        if (flags.contains('+') && (conv == "d" || conv == "f") && !body.startsWith("-")) body = "+$body"
        if (body.length < width) {
            body = when {
                flags.contains('-') -> body.padEnd(width)
                flags.contains('0') -> if (body.startsWith("-")) "-" + body.drop(1).padStart(width - 1, '0') else body.padStart(width, '0')
                else -> body.padStart(width)
            }
        }
        body
    }
}

private fun group(s: String): String {
    val neg = s.startsWith("-")
    val d = s.removePrefix("-")
    val out = d.reversed().chunked(3).joinToString(",").reversed()
    return if (neg) "-$out" else out
}

private fun hex(a: Any?, upper: Boolean): String {
    val s = when (a) {
        is Byte -> (a.toInt() and 0xff).toString(16)
        is Short -> (a.toInt() and 0xffff).toString(16)
        is Int -> a.toUInt().toString(16)
        is Long -> a.toULong().toString(16)
        else -> a.toString()
    }
    return if (upper) s.uppercase() else s
}

fun fixed(v: Double, prec: Int): String {
    if (v.isNaN()) return "NaN"
    if (v.isInfinite()) return if (v > 0) "Infinity" else "-Infinity"
    val neg = v < 0 || (v == 0.0 && 1.0 / v < 0)
    val f = 10.0.pow(prec)
    val r = (abs(v) * f).roundToLong()
    val ip = r / f.toLong()
    val fp = r % f.toLong()
    val s = if (prec == 0) "$ip" else "$ip." + fp.toString().padStart(prec, '0')
    return if (neg && r != 0L) "-$s" else s
}
