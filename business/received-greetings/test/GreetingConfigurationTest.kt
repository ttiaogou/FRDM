package com.freedom.business.receivedgreetings

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Test

class GreetingConfigurationTest {
    @Test fun savedValuesAreReadByNewConfigurationAndZeroRemainsUnlimited() {
        val disk = mutableMapOf<String, Any>()
        fun open(): SharedPreferences {
            val pending = mutableMapOf<String, Any>()
            lateinit var editor: SharedPreferences.Editor
            editor = Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java)) { _, method, args ->
                when (method.name) {
                    "putInt" -> { pending[args[0] as String] = args[1]; editor }
                    "apply" -> { disk.putAll(pending); pending.clear(); null }
                    else -> error(method.name)
                }
            } as SharedPreferences.Editor
            return Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
                arrayOf(SharedPreferences::class.java)) { _, method, _ ->
                when (method.name) {
                    "all", "getAll" -> disk.toMap()
                    "edit" -> editor
                    else -> error(method.name)
                }
            } as SharedPreferences
        }
        val config = GreetingConfiguration(open())
        check(config.read() == GreetingSettings())
        check(config.save(GreetingSetting.ACTIVE, 30))
        check(config.save(GreetingSetting.DISTANCE, 10))
        check(config.save(GreetingSetting.MIN_AGE, 18))
        check(config.save(GreetingSetting.MAX_AGE, 35))
        check(config.save(GreetingSetting.ROUND_LIMIT, 5))
        check(!config.save(GreetingSetting.MAX_AGE, 121))
        check(!config.save(GreetingSetting.ROUND_LIMIT, -1))
        check(GreetingConfiguration(open()).read() == GreetingSettings(30, 10, 18, 35, 5))
        check(config.save(GreetingSetting.ROUND_LIMIT, 0))
        check(GreetingConfiguration(open()).read()?.roundLimit == 0)
        disk[GreetingSetting.MAX_AGE.key] = 121
        check(config.read() == null)
        check(!config.save(GreetingSetting.ROUND_LIMIT, 1))
        disk[GreetingSetting.MAX_AGE.key] = 35
        disk[GreetingSetting.ACTIVE.key] = -1
        check(config.read() == null)
        disk[GreetingSetting.ACTIVE.key] = "invalid"
        check(config.read() == null)
        check(!config.save(GreetingSetting.ROUND_LIMIT, 1))
    }
}
