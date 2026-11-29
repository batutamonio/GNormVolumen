package io.github.batutamonio.gnormvolumen.dialogs

import android.app.Activity
import androidx.appcompat.app.AlertDialog
import io.github.batutamonio.gnormvolumen.databinding.DialogOpcionesBinding
import io.github.batutamonio.gnormvolumen.databinding.ItemOpcionBinding
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff

/** Lista de opciones sin círculos de radio: la elegida va en color principal con ✓. */
class OpcionesDialog(
    activity: Activity,
    titulo: String,
    opciones: List<String>,
    elegida: Int,
    alElegir: (Int) -> Unit
) {
    private var dialogo: AlertDialog? = null

    init {
        val vista = DialogOpcionesBinding.inflate(activity.layoutInflater, null, false)
        val texto = activity.getProperTextColor()
        val primario = activity.getProperPrimaryColor()
        opciones.forEachIndexed { i, opcion ->
            val fila = ItemOpcionBinding.inflate(activity.layoutInflater, vista.opcionesLista, false)
            fila.opcionTexto.text = opcion
            fila.opcionMarca.text = if (i == elegida) "✓" else ""
            val color = if (i == elegida) primario else texto
            fila.opcionTexto.setTextColor(color)
            fila.opcionMarca.setTextColor(color)
            fila.root.setOnClickListener {
                alElegir(i)
                dialogo?.dismiss()
            }
            vista.opcionesLista.addView(fila.root)
        }
        activity.getAlertDialogBuilder()
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(vista.root, this, titleText = titulo) { dialogo = it }
            }
    }
}
