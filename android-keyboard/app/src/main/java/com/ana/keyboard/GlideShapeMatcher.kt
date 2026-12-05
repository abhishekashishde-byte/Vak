package com.ana.keyboard

import kotlin.math.hypot

/** Comparable geometric score for candidates proposed by different enabled languages. */
object GlideShapeMatcher {
    fun score(trace: AnaKeyboardView.GlideTrace, word: String): Double {
        val path = word.lowercase().mapNotNull { trace.keyCenters[it] }
        if (path.size != word.length || path.size < 2 || trace.points.size < 2) return Double.POSITIVE_INFINITY
        val actual = sample(trace.points)
        val expected = sample(path)
        return actual.indices.sumOf { i ->
            hypot((actual[i].x - expected[i].x).toDouble(), (actual[i].y - expected[i].y).toDouble())
        } / actual.size
    }

    private fun sample(points: List<AnaKeyboardView.GlidePoint>): List<AnaKeyboardView.GlidePoint> {
        val lengths = DoubleArray(points.size)
        for (i in 1 until points.size) lengths[i] = lengths[i - 1] +
            hypot((points[i].x - points[i - 1].x).toDouble(), (points[i].y - points[i - 1].y).toDouble())
        if (lengths.last() < 0.00001) return List(18) { points.first() }
        var index = 1
        return (0 until 18).map { part ->
            val target = part * lengths.last() / 17
            while (index < lengths.lastIndex && lengths[index] < target) index++
            val ratio = ((target - lengths[index - 1]) / (lengths[index] - lengths[index - 1]).coerceAtLeast(0.00001)).toFloat()
            val a = points[index - 1]; val b = points[index]
            AnaKeyboardView.GlidePoint(a.x + (b.x - a.x) * ratio, a.y + (b.y - a.y) * ratio)
        }
    }
}
