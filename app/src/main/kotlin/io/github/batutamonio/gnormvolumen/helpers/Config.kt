package io.github.batutamonio.gnormvolumen.helpers

import android.content.Context
import org.fossify.commons.helpers.BaseConfig

class Config(context: Context) : BaseConfig(context) {
    companion object {
        fun newInstance(context: Context) = Config(context)
    }

    /** Sonoridad objetivo en décimas de LUFS (-160 = -16,0 LUFS). */
    var objetivoDecimas: Int
        get() = prefs.getInt(OBJETIVO_DECIMAS, OBJETIVO_POR_DEFECTO)
        set(valor) = prefs.edit().putInt(OBJETIVO_DECIMAS, valor).apply()

    /** Pico máximo en décimas de dBTP (-15 = -1,5 dBTP). */
    var techoDecimas: Int
        get() = prefs.getInt(TECHO_DECIMAS, TECHO_POR_DEFECTO)
        set(valor) = prefs.edit().putInt(TECHO_DECIMAS, valor).apply()

    /** Calidad del AAC en kbps. */
    var kbps: Int
        get() = prefs.getInt(KBPS, KBPS_POR_DEFECTO)
        set(valor) = prefs.edit().putInt(KBPS, valor).apply()

    /** Lo máximo que se sube un audio, en dB. */
    var subidaMaxima: Int
        get() = prefs.getInt(SUBIDA_MAXIMA, SUBIDA_POR_DEFECTO)
        set(valor) = prefs.edit().putInt(SUBIDA_MAXIMA, valor).apply()

    val objetivo get() = objetivoDecimas / 10.0
    val techo get() = techoDecimas / 10.0
}
