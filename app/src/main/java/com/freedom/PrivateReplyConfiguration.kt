package com.freedom

import android.content.Context

/** Main's private-chat configuration only. No running task or contact state is stored here. */
internal class PrivateReplyConfiguration(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("private-reply-follow-ups", Context.MODE_PRIVATE)

    data class Settings(val interception: Int) {
        fun validationError(): String? = if (interception < 0) "请输入大于或等于 0 的数字" else null
    }

    fun read(): Settings? = synchronized(lock) { readUnlocked() }

    private fun readUnlocked(): Settings? = try {
        val all = preferences.all
        fun number(key: String): Int = if (!all.containsKey(key)) 0 else all[key] as Int
        Settings(number(INTERCEPTION)).takeIf { it.validationError() == null }
    } catch (_: RuntimeException) {
        null
    }

    /** User-editable values are independently configured and default to disabled. */
    fun saveThreshold(value: Int): String? = synchronized(lock) {
        val current = readUnlocked() ?: return@synchronized "配置不可读取"
        val next = current.copy(interception = value)
        next.validationError()?.let { return@synchronized it }
        try {
            preferences.edit().putInt(INTERCEPTION, value).apply()
            null
        } catch (_: RuntimeException) {
            "配置保存失败"
        }
    }

    private companion object {
        val lock = Any()
        const val INTERCEPTION = "message_interception_threshold"
    }
}
