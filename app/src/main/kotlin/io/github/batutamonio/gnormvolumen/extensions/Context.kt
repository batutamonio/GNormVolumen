package io.github.batutamonio.gnormvolumen.extensions

import android.content.Context
import io.github.batutamonio.gnormvolumen.R
import io.github.batutamonio.gnormvolumen.helpers.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val Context.config: Config get() = Config.newInstance(applicationContext)

/** Cuándo se hizo una normalización: «9:38» hoy, «ayer», «25/11» este año o «25/11/2025». */
fun Context.cuando(milis: Long): String {
    val zona = ZoneId.systemDefault()
    val momento = Instant.ofEpochMilli(milis).atZone(zona)
    val dia = momento.toLocalDate()
    val hoy = LocalDate.now(zona)
    return when {
        dia == hoy -> "${momento.hour}:${momento.minute.toString().padStart(2, '0')}"
        dia == hoy.minusDays(1) -> getString(R.string.ayer)
        dia.year == hoy.year -> dia.format(DateTimeFormatter.ofPattern("d/M"))
        else -> dia.format(DateTimeFormatter.ofPattern("d/M/yyyy"))
    }
}

/** Número con un decimal y coma, con signo si se pide: «-16,0», «+7,4». */
fun decimal(valor: Double, conSigno: Boolean = false): String {
    val texto = String.format(Locale.forLanguageTag("es-ES"), "%.1f", valor)
    return if (conSigno && valor > 0.0) "+$texto" else texto
}

/** Duración en «m:ss» o «h:mm:ss». */
fun duracion(milis: Long): String {
    if (milis <= 0) return "—"
    val s = milis / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val ss = (s % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$ss" else "$m:$ss"
}
