package io.github.batutamonio.gnormvolumen.extensions

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import com.google.android.material.button.MaterialButton
import io.github.batutamonio.gnormvolumen.R
import io.github.batutamonio.gnormvolumen.dialogs.PreguntaDialog
import io.github.batutamonio.gnormvolumen.helpers.Escaner
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.helpers.ensureBackgroundThread

/** Guarda el permiso de lectura y escritura sobre la carpeta elegida, para poder refrescarla después. */
fun Activity.tomarPermiso(uri: Uri) {
    try {
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    } catch (_: Exception) {
    }
}

/** ¿Sigue la app teniendo permiso para leer y escribir en la carpeta? */
fun Activity.tienePermiso(uri: Uri): Boolean =
    contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }

/**
 * Si la carpeta tiene subcarpetas, pregunta si se incluyen. [alElegir] recibe la respuesta
 * (false directamente si no hay subcarpetas).
 */
fun Activity.preguntarSubcarpetas(uri: Uri, alElegir: (Boolean) -> Unit) {
    ensureBackgroundThread {
        val escaner = Escaner(this, uri)
        val subcarpetas = try { escaner.subcarpetas() } catch (e: Exception) { emptyList() }
        val nombre = try { escaner.nombreCarpeta() } catch (e: Exception) { "" }
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (subcarpetas.isEmpty()) {
                alElegir(false)
            } else {
                val lista = subcarpetas.take(3).joinToString(", ") + if (subcarpetas.size > 3) "…" else ""
                PreguntaDialog(
                    this,
                    titulo = getString(R.string.subcarpetas),
                    mensaje = resources.getQuantityString(R.plurals.pregunta_subcarpetas, subcarpetas.size, nombre, subcarpetas.size, lista),
                    si = getString(R.string.incluir_subcarpetas),
                    no = getString(R.string.solo_esta_carpeta)
                ) { incluir -> alElegir(incluir) }
            }
        }
    }
}

/** Botón píldora con la paleta común: relleno con el color principal, o con fondo suave y texto verde. */
fun Activity.pintarPildora(boton: MaterialButton, relleno: Boolean) {
    val primario = getProperPrimaryColor()
    val texto = getProperTextColor()
    boton.rippleColor = ColorStateList.valueOf(Color.parseColor("#40FFFFFF"))
    boton.strokeWidth = 0
    if (relleno) {
        boton.backgroundTintList = ColorStateList.valueOf(if (boton.isEnabled) primario else texto.adjustAlpha(ALFA_FONDO_CONTROL))
        boton.setTextColor(if (boton.isEnabled) primario.getContrastColor() else texto.adjustAlpha(ALFA_INACTIVO))
    } else {
        boton.backgroundTintList = ColorStateList.valueOf(texto.adjustAlpha(ALFA_FONDO_CONTROL))
        boton.setTextColor(if (boton.isEnabled) verdeTexto() else texto.adjustAlpha(ALFA_INACTIVO))
    }
    boton.iconTint = boton.textColors
}
