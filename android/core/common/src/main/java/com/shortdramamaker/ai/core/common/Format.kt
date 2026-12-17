package com.shortdramamaker.ai.core.common

import java.util.Locale

fun formatDuration(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    return if (total >= 60) String.format(Locale.US, "%d:%02d", total / 60, total % 60)
    else "${total}s"
}

fun String.titleCaseFromSnake(): String =
    split('_').joinToString(" ") { part -> part.replaceFirstChar { it.titlecase(Locale.getDefault()) } }
