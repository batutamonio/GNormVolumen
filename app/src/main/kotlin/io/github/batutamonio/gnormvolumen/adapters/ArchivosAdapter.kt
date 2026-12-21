package io.github.batutamonio.gnormvolumen.adapters

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import io.github.batutamonio.gnormvolumen.R
import io.github.batutamonio.gnormvolumen.databinding.ItemArchivoBinding
import io.github.batutamonio.gnormvolumen.databinding.ItemSeccionBinding
import io.github.batutamonio.gnormvolumen.extensions.decimal
import io.github.batutamonio.gnormvolumen.extensions.duracion
import io.github.batutamonio.gnormvolumen.extensions.ALFA_INACTIVO
import io.github.batutamonio.gnormvolumen.models.Estado
import io.github.batutamonio.gnormvolumen.models.Resultado
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beInvisibleIf
import org.fossify.commons.extensions.beVisibleIf

/** Lista de audios de una carpeta: en la revisión, durante el proceso y en el informe (con secciones). */
class ArchivosAdapter(
    private val context: Context,
    private val alMarcar: (Resultado) -> Unit,
    private val alTocar: (Resultado) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    sealed class Elemento {
        class Seccion(val titulo: String) : Elemento()
        class Archivo(val r: Resultado) : Elemento()
    }

    private var elementos = listOf<Elemento>()
    private var colorTexto = 0
    private var colorPrimario = 0
    private var colorVerdeTexto = 0
    /** En la revisión, los pendientes llevan casilla para elegir cuáles se normalizan. */
    private var casillas = false

    class FilaSeccion(val b: ItemSeccionBinding) : RecyclerView.ViewHolder(b.root)
    class FilaArchivo(val b: ItemArchivoBinding) : RecyclerView.ViewHolder(b.root)

    fun mostrar(lista: List<Elemento>, conCasillas: Boolean = false) {
        elementos = lista
        casillas = conCasillas
        notifyDataSetChanged()
    }

    fun colores(texto: Int, primario: Int, verdeTexto: Int) {
        colorVerdeTexto = verdeTexto
        colorTexto = texto
        colorPrimario = primario
        notifyDataSetChanged()
    }

    override fun getItemCount() = elementos.size

    override fun getItemViewType(position: Int) = if (elementos[position] is Elemento.Seccion) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflador = LayoutInflater.from(parent.context)
        return if (viewType == 0) FilaSeccion(ItemSeccionBinding.inflate(inflador, parent, false))
        else FilaArchivo(ItemArchivoBinding.inflate(inflador, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val e = elementos[position]) {
            is Elemento.Seccion -> (holder as FilaSeccion).b.seccionTitulo.apply {
                text = e.titulo
                setTextColor(colorVerdeTexto)
            }
            is Elemento.Archivo -> pintar((holder as FilaArchivo).b, e.r)
        }
    }

    private fun pintar(b: ItemArchivoBinding, r: Resultado) {
        val estado = r.estadoEnum
        val normalizado = estado == Estado.NORMALIZADO
        b.archivoTitulo.text = if (normalizado) (if (r.subcarpeta.isEmpty()) r.nombreFinal else "${r.subcarpeta}/${r.nombreFinal}") else r.ruta
        b.archivoSubtitulo.text = subtitulo(r)
        b.archivoValor.text = valor(r)
        b.archivoTitulo.setTextColor(colorTexto)
        b.archivoSubtitulo.setTextColor(colorTexto)
        b.archivoValor.setTextColor(
            when {
                estado.esError -> ContextCompat.getColor(context, R.color.rojo_error)
                normalizado && r.topeSubida -> ContextCompat.getColor(context, R.color.ambar_aviso)
                estado == Estado.EN_CURSO -> colorVerdeTexto
                else -> colorTexto
            }
        )
        b.archivoIcono.applyColorFilter(if (normalizado || estado == Estado.EN_CURSO) colorPrimario else colorTexto)
        b.root.alpha = if (estado.esSaltado || estado == Estado.NO_COMPATIBLE) ALFA_INACTIVO else 1f
        val conCasilla = casillas && estado == Estado.PENDIENTE
        b.archivoCasilla.beVisibleIf(conCasilla)
        b.archivoIcono.beInvisibleIf(conCasilla)
        if (conCasilla) {
            b.archivoCasilla.buttonTintList = ColorStateList.valueOf(colorPrimario)
            b.archivoCasilla.setOnCheckedChangeListener(null)
            b.archivoCasilla.isChecked = r.elegido
            b.archivoCasilla.setOnCheckedChangeListener { _, marcado ->
                r.elegido = marcado
                b.archivoValor.text = if (marcado) context.getString(R.string.estado_pendiente) else ""
                alMarcar(r)
            }
            b.archivoValor.text = if (r.elegido) context.getString(R.string.estado_pendiente) else ""
        }
        b.root.setOnClickListener { alTocar(r) }
    }

    private fun subtitulo(r: Resultado): String {
        if (r.estadoEnum == Estado.NORMALIZADO) {
            val partes = mutableListOf(r.nombre)
            if (r.topeSubida) partes.add(context.getString(R.string.subida_limitada))
            else if (r.limitado) partes.add(context.getString(R.string.picos_limitados))
            return partes.joinToString(" · ")
        }
        val lugar = r.subcarpeta.ifEmpty { context.getString(R.string.carpeta_principal) }
        return if (r.duracionMs > 0) "$lugar · ${duracion(r.duracionMs)}" else lugar
    }

    private fun valor(r: Resultado): String = when (r.estadoEnum) {
        Estado.PENDIENTE -> context.getString(R.string.estado_pendiente)
        Estado.EN_CURSO -> context.getString(R.string.estado_en_curso)
        Estado.NORMALIZADO -> "${decimal(r.ganancia ?: 0.0, true)} dB"
        Estado.YA_MARCADO -> context.getString(R.string.estado_ya_marcado)
        Estado.YA_A_OBJETIVO -> context.getString(R.string.estado_ya_a_objetivo)
        Estado.CORTO -> context.getString(R.string.estado_corto)
        Estado.NOMBRE_REPETIDO -> context.getString(R.string.estado_nombre_repetido)
        Estado.NO_COMPATIBLE -> context.getString(R.string.estado_no_compatible)
        Estado.DANADO -> context.getString(R.string.estado_danado)
        Estado.ERROR -> context.getString(R.string.estado_error)
    }
}
