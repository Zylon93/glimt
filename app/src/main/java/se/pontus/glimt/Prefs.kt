package se.pontus.glimt

import android.content.Context

class Prefs(context: Context) {
    private val p = context.getSharedPreferences("glimt", Context.MODE_PRIVATE)

    var m3uUrl: String
        get() = p.getString("m3u", "").orEmpty()
        set(v) { p.edit().putString("m3u", v.trim()).apply() }

    var osKey: String
        get() = p.getString("os_key", "").orEmpty()
        set(v) { p.edit().putString("os_key", v.trim()).apply() }

    var subdlKey: String
        get() = p.getString("subdl_key", "").orEmpty()
        set(v) { p.edit().putString("subdl_key", v.trim()).apply() }

    /** ISO 639-1-kod, t.ex. "sv". */
    var subLang: String
        get() = p.getString("sub_lang", "sv").orEmpty().ifBlank { "sv" }
        set(v) { p.edit().putString("sub_lang", v.trim().lowercase()).apply() }

    /** Senast använda undertextsynk i ms (positivt = texten senare). */
    var subOffset: Long
        get() = p.getLong("sub_offset", 0L)
        set(v) { p.edit().putLong("sub_offset", v).apply() }

    var autoSubs: Boolean
        get() = p.getBoolean("auto_subs", true)
        set(v) { p.edit().putBoolean("auto_subs", v).apply() }

    /** Undertextstorlek: 0 = liten, 1 = normal, 2 = stor, 3 = extra stor. */
    var subSize: Int
        get() = p.getInt("sub_size", 1)
        set(v) { p.edit().putInt("sub_size", v).apply() }

    /** Bakgrund bakom undertext: 0 = ingen (bara skugga), 1 = halvgenomskinlig, 2 = svart. */
    var subBg: Int
        get() = p.getInt("sub_bg", 1)
        set(v) { p.edit().putInt("sub_bg", v).apply() }

    /** Föredraget ljudspråk när serien inte har ett eget val: "" = originalspråk. */
    var audioLang: String
        get() = p.getString("audio_lang", "").orEmpty()
        set(v) { p.edit().putString("audio_lang", v).apply() }

    companion object {
        val AUDIO_LANGS = listOf("" to "Original", "sv" to "Svenska", "en" to "Engelska")
        val SCREEN_LIMITS = listOf(0, 30, 60, 90, 120, 180)
        val SUB_SIZES = listOf("Liten", "Normal", "Stor", "Extra stor")
        val SUB_SP = listOf(24f, 30f, 38f, 46f)
        val SUB_BGS = listOf("Ingen", "Halvgenomskinlig", "Svart")
        val SUB_BG_ALPHA = listOf(0f, 0.45f, 0.9f)
    }
}
