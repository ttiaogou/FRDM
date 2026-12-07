package com.freedom.ui.home

internal fun parseIntegerInput(value: String): Int? = value.trim().ifEmpty { "0" }.toIntOrNull()

internal fun isAndroidPackageName(value: String): Boolean =
    Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+").matches(value)
