package com.freedom.ui.home

internal fun parseIntegerInput(value: String): Int? = value.trim().ifEmpty { "0" }.toIntOrNull()
