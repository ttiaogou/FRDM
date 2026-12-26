package com.freedom.business.receivedgreetings

import android.content.Context
import android.content.SharedPreferences

enum class GreetingSetting(internal val key: String, internal val age: Boolean = false) {
    ACTIVE("active_minutes"), DISTANCE("max_distance_km"),
    MIN_AGE("min_age", true), MAX_AGE("max_age", true), ROUND_LIMIT("round_limit");

    internal fun valid(value: Int) = value >= 0 && (!age || value <= 120)
}

/** Immutable configuration, not an in-progress round or an archive. */
data class GreetingSettings(
    val activeMinutes: Int = 0,
    val maxDistanceKm: Int = 0,
    val minAge: Int = 0,
    val maxAge: Int = 0,
    val roundLimit: Int = 0,
    val readPersonalDynamics: Boolean = true
) {
    init { require(GreetingSetting.entries.all { it.valid(get(it)) }) }

    operator fun get(field: GreetingSetting): Int = when (field) {
        GreetingSetting.ACTIVE -> activeMinutes
        GreetingSetting.DISTANCE -> maxDistanceKm
        GreetingSetting.MIN_AGE -> minAge
        GreetingSetting.MAX_AGE -> maxAge
        GreetingSetting.ROUND_LIMIT -> roundLimit
    }
}

/** The platform preference file is the sole authority; no cached business settings or round state. */
class GreetingConfiguration internal constructor(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("received-greetings", Context.MODE_PRIVATE)
    )

    private companion object { const val READ_PERSONAL_DYNAMICS = "read_personal_dynamics" }

    /** Absent numeric fields default to zero; absent reading preference defaults to true. */
    fun read(): GreetingSettings? = try {
        val data = preferences.all
        fun number(field: GreetingSetting): Int {
            if (!data.containsKey(field.key)) return 0
            val value = data[field.key] as? Int ?: error("INVALID_GREETING_CONFIGURATION")
            return value
        }
        GreetingSettings(number(GreetingSetting.ACTIVE), number(GreetingSetting.DISTANCE),
            number(GreetingSetting.MIN_AGE), number(GreetingSetting.MAX_AGE), number(GreetingSetting.ROUND_LIMIT),
            if (data.containsKey(READ_PERSONAL_DYNAMICS)) data[READ_PERSONAL_DYNAMICS] as Boolean else true)
    } catch (_: RuntimeException) {
        null
    }

    fun saveReadPersonalDynamics(value: Boolean): Boolean {
        if (read() == null) return false
        return try {
            preferences.edit().putBoolean(READ_PERSONAL_DYNAMICS, value).commit()
        } catch (_: RuntimeException) {
            false
        }
    }

    /** Android applies one atomic in-memory edit and schedules its disk persistence. */
    fun save(field: GreetingSetting, value: Int): Boolean {
        if (!field.valid(value) || read() == null) return false
        return try {
            preferences.edit().putInt(field.key, value).apply()
            true
        } catch (_: RuntimeException) {
            false
        }
    }
}
