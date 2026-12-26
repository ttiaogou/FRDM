package com.freedom.business.privatemessages

import android.content.Context
import android.content.SharedPreferences

/** Main's private-chat configuration only. No running task or contact state is stored here. */
class PrivateReplyConfiguration(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("private-reply-follow-ups", Context.MODE_PRIVATE)

    data class Settings(val image: Int, val interception: Int, val resources: Set<String>, val replyUsers: Int = 0, val readPersonalDynamics: Boolean = true) {
        fun validationError(): String? = when {
            image < 0 || interception < 0 || replyUsers < 0 -> "请输入大于或等于 0 的数字"
            image > 0 && interception > 0 && image > interception ->
                "图片发送阈值大于消息拦截阈值；拦截会先阻断后续回复"
            image > 0 && resources.isEmpty() -> "请先导入至少一张图片"
            else -> null
        }
    }

    fun read(): Settings? = synchronized(lock) { readUnlocked() }

    private fun readUnlocked(): Settings? = try {
        val all = preferences.all
        fun number(key: String): Int = if (!all.containsKey(key)) 0 else all[key] as Int
        val resources = if (!all.containsKey(RESOURCES)) emptySet() else
            (all[RESOURCES] as Set<*>).map { it as String }.toSet()
        Settings(number(IMAGE), number(INTERCEPTION), resources, number(REPLY_USERS), if (all.containsKey(READ_PERSONAL_DYNAMICS)) all[READ_PERSONAL_DYNAMICS] as Boolean else true).takeIf { it.validationError() == null }
    } catch (_: RuntimeException) {
        null
    }

    /** User-editable values are independently configured and default to disabled. */
    fun saveThreshold(image: Boolean, value: Int): String? = synchronized(lock) {
        val current = readUnlocked() ?: return@synchronized "配置不可读取"
        val next = if (image) current.copy(image = value) else current.copy(interception = value)
        next.validationError()?.let { return@synchronized it }
        try {
            preferences.edit().putInt(if (image) IMAGE else INTERCEPTION, value).apply()
            null
        } catch (_: RuntimeException) {
            "配置保存失败"
        }
    }

    fun saveReplyUsers(value: Int): Boolean = synchronized(lock) {
        if (value < 0) return@synchronized false
        preferences.edit().putInt(REPLY_USERS, value).commit()
    }

    fun saveReadPersonalDynamics(value: Boolean): Boolean = synchronized(lock) {
        if (readUnlocked() == null) return@synchronized false
        preferences.edit().putBoolean(READ_PERSONAL_DYNAMICS, value).commit()
    }

    /** Called by the explicit resource worker after verified MediaStore publication. */
    fun addResources(published: Set<String>): Boolean = synchronized(lock) {
        val current = readUnlocked() ?: return@synchronized false
        preferences.edit().putStringSet(RESOURCES, current.resources + published).commit()
    }

    /** Keep failed deletions recorded; disabling the final image is part of the same edit. */
    fun removeResources(removed: Set<String>): Boolean = synchronized(lock) {
        val current = readUnlocked() ?: return@synchronized false
        val remaining = current.resources - removed
        val editor: SharedPreferences.Editor = preferences.edit().putStringSet(RESOURCES, remaining)
        if (remaining.isEmpty()) editor.putInt(IMAGE, 0)
        editor.commit()
    }

    private companion object {
        val lock = Any()
        const val READ_PERSONAL_DYNAMICS = "read_personal_dynamics"
        const val REPLY_USERS = "reply_users"
        const val IMAGE = "image_send_threshold"
        const val INTERCEPTION = "message_interception_threshold"
        const val RESOURCES = "image_resources"
    }
}
