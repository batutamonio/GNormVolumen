package io.github.batutamonio.gnormvolumen.dialogs

import android.app.Activity
import io.github.batutamonio.gnormvolumen.databinding.DialogMensajeBinding
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff

/** Pregunta con dos respuestas con nombre propio. [respuesta] recibe true con [si] y false con [no]. */
class PreguntaDialog(
    activity: Activity,
    titulo: String,
    mensaje: String,
    si: String,
    no: String,
    /** Si es true, cerrar el diálogo con atrás o tocando fuera equivale a pulsar [no]. */
    cerrarEsNo: Boolean = false,
    respuesta: (Boolean) -> Unit
) {
    init {
        val vista = DialogMensajeBinding.inflate(activity.layoutInflater, null, false)
        vista.mensajeTexto.text = mensaje
        activity.getAlertDialogBuilder()
            .setPositiveButton(si) { _, _ -> respuesta(true) }
            .setNegativeButton(no) { _, _ -> respuesta(false) }
            .apply { if (cerrarEsNo) setOnCancelListener { respuesta(false) } }
            .apply {
                activity.setupDialogStuff(vista.root, this, titleText = titulo)
            }
    }
}
