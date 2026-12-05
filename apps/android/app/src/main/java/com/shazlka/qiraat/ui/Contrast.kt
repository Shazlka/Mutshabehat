package com.shazlka.qiraat.ui

import androidx.compose.ui.graphics.Color
import kotlin.math.pow

/** WCAG 2.1 contrast utilities matching iOS `AppColors.swift`. */
object Contrast {
    const val AA_NORMAL = 4.5
    const val AA_LARGE = 3.0

    private fun linearize(channel: Float): Double {
        val c = channel.toDouble().coerceIn(0.0, 1.0)
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    /** WCAG relative luminance in 0.0..1.0. */
    fun relativeLuminance(color: Color): Double =
        0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)

    /** Contrast ratio in 1.0..21.0. */
    fun ratio(first: Color, second: Color): Double {
        val l1 = relativeLuminance(first)
        val l2 = relativeLuminance(second)
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    fun passesAA(foreground: Color, background: Color): Boolean = ratio(foreground, background) >= AA_NORMAL

    fun passesAALarge(foreground: Color, background: Color): Boolean = ratio(foreground, background) >= AA_LARGE
}
