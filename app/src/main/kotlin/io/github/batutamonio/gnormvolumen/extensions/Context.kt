package io.github.batutamonio.gnormvolumen.extensions

import android.content.Context
import android.graphics.Color
import io.github.batutamonio.gnormvolumen.R
import io.github.batutamonio.gnormvolumen.helpers.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.fossify.commons.extensions.getProperPrimaryColor

val Context.config: Config get() = Config.newInstance(applicationContext)

/** Paleta común (la de GCalcu): aclara un color; cada canal = c + (255 − c) × cantidad. */
fun aclarar(color: Int, cantidad: Float): Int {
    fun canal(c: Int) = (c + (255 - c) * cantidad).toInt().coerceIn(0, 255)
    return Color.argb(Color.alpha(color), canal(Color.red(color)), canal(Color.green(color)), canal(Color.blue(color)))
}

/** Verde para texto sobre fondo oscuro (enlaces, secciones, valores destacados). */
fun Context.verdeTexto(): Int = aclarar(getProperPrimaryColor(), 0.35f)

/** Paleta común: fondo de controles no elegidos, texto secundario y elementos inactivos. */
const val ALFA_FONDO_CONTROL = 0.08f
const val ALFA_SECUNDARIO = 0.7f
const val ALFA_INACTIVO = 0.4f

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

/** Posición con milésimas: «1:23,450» o «1:02:03,450». */
fun tiempoPreciso(milis: Long): String {
    val ms = milis.coerceAtLeast(0)
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val ss = (s % 60).toString().padStart(2, '0')
    val mil = (ms % 1000).toString().padStart(3, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$ss,$mil" else "$m:$ss,$mil"
}
