package com.swayamn72.velocity.core

import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.edit

/** Light or dark. At first the app follows the phone. */
enum class Look(val label: String) {
    Automatic("Automatic"),
    Light("Light"),
    Dark("Dark"),
}

/**
 * Small things the phone remembers. They are never sent anywhere by themselves. Tests have no
 * file.
 */
class Choices(private val file: SharedPreferences? = null) {
    // Pages that show a choice change as soon as it changes.
    private val memory = mutableStateMapOf<String, String>().apply {
        file?.all?.forEach { (name, value) -> if (value is String) put(name, value) }
    }

    operator fun get(name: String): String? = memory[name]

    operator fun set(name: String, value: String?) {
        if (value == null) memory.remove(name) else memory[name] = value
        file?.edit { putString(name, value) }
    }

    var look: Look
        get() = Look.entries.find { it.name == this["look"] } ?: Look.Automatic
        set(value) {
            this["look"] = value.name
        }

    /** The rider's own number, so they type it only once. */
    var myPhone: String?
        get() = this["my_phone"]
        set(value) {
            this["my_phone"] = value
        }

    companion object {
        /** The name of the file. */
        const val FILE = "choices"
    }
}
