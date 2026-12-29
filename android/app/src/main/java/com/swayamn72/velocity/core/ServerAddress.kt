package com.swayamn72.velocity.core

import android.content.Context
import androidx.core.content.edit
import com.swayamn72.velocity.BuildConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Lets a test version of the app use another server, without a new build. Hold the title of the
 * login page, or of the "Can't connect" page. The released app ignores it.
 */
class ServerAddress(context: Context) {
    private val file = context.getSharedPreferences("server", Context.MODE_PRIVATE)

    val current: String
        get() = file.getString("address", null)?.takeIf { BuildConfig.DEBUG }
            ?: BuildConfig.API_BASE_URL

    fun save(address: String) = file.edit { putString("address", address) }

    companion object {
        /** Accepts "name.example.com" too. Only https, because logins are sent there. */
        fun parse(typed: String): String? {
            val text = typed.trim().let { if ("://" in it) it else "https://$it" }
            val url = text.toHttpUrlOrNull()?.takeIf { it.isHttps && "." in it.host } ?: return null
            return HttpUrl.Builder().scheme("https").host(url.host).port(url.port).build()
                .toString().trimEnd('/')
        }
    }
}
