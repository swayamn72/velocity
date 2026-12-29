package com.swayamn72.velocity.core

import android.content.SharedPreferences
import androidx.core.content.edit

/** Small things the phone remembers. They are never sent anywhere by themselves. */
class Choices(private val file: SharedPreferences? = null) {
    // Tests have no file.
    private val memory = mutableMapOf<String, String?>()

    operator fun get(name: String): String? =
        if (file == null) memory[name] else file.getString(name, null)

    operator fun set(name: String, value: String?) {
        if (file == null) memory[name] = value else file.edit { putString(name, value) }
    }

    /** The rider's own number, so they type it only once. */
    var myPhone: String?
        get() = this["my_phone"]
        set(value) {
            this["my_phone"] = value
        }
}
