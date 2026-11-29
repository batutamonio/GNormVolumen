package io.github.batutamonio.gnormvolumen.adapters

import android.view.Menu
import android.view.View
import android.view.ViewGroup
import io.github.batutamonio.gnormvolumen.R
import io.github.batutamonio.gnormvolumen.databinding.ItemHistorialBinding
import io.github.batutamonio.gnormvolumen.extensions.aclarar
import io.github.batutamonio.gnormvolumen.extensions.cuando
import io.github.batutamonio.gnormvolumen.models.Ejecucion
import io.github.batutamonio.gnormvolumen.models.Final
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.highlightTextPart
import org.fossify.commons.extensions.setupViewBackground
import org.fossify.commons.views.MyRecyclerView
import org.fossify.commons.adapters.MyRecyclerViewAdapter

/** Historial de carpetas normalizadas. Pulsación larga: seleccionar y quitar del historial. */
class HistorialAdapter(
    activity: BaseSimpleActivity,
    private var ejecuciones: ArrayList<Ejecucion>,
    recyclerView: MyRecyclerView,
    private val alBorrar: (List<String>) -> Unit,
    itemClick: (Any) -> Unit
) : MyRecyclerViewAdapter(activity, recyclerView, itemClick) {
    private var resaltado = ""

    init {
        setupDragListener(true)
    }

    fun actualizar(nuevas: ArrayList<Ejecucion>, texto: String) {
        ejecuciones = nuevas
        resaltado = texto
        notifyDataSetChanged()
        finishActMode()
    }

    override fun getActionMenuId() = R.menu.cab_historial

    override fun prepareActionMode(menu: Menu) {}

    override fun actionItemPressed(id: Int) {
        when (id) {
            R.id.cab_borrar -> preguntarBorrar()
            R.id.cab_seleccionar_todo -> selectAll()
        }
    }

    override fun getSelectableItemCount() = ejecuciones.size

    override fun getIsItemSelectable(position: Int) = true

    override fun getItemSelectionKey(position: Int) = ejecuciones.getOrNull(position)?.id?.toInt()

    override fun getItemKeyPosition(key: Int) = ejecuciones.indexOfFirst { it.id.toInt() == key }

    override fun onActionModeCreated() {}

    override fun onActionModeDestroyed() {}

    override fun getItemCount() = ejecuciones.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        createViewHolder(ItemHistorialBinding.inflate(layoutInflater, parent, false).root)

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val e = ejecuciones[position]
        holder.bindView(e, allowSingleClick = true, allowLongClick = true) { vista, _ -> pintar(vista, e) }
        bindViewHolder(holder)
    }

    private fun pintar(vista: View, e: Ejecucion) {
        ItemHistorialBinding.bind(vista).apply {
            root.setupViewBackground(activity)
            historialMarco.isSelected = selectedKeys.contains(e.id.toInt())
            val titulo = if (e.subcarpetas) activity.getString(R.string.con_subcarpetas, e.carpeta) else e.carpeta
            historialTitulo.text = if (resaltado.isEmpty()) titulo else titulo.highlightTextPart(resaltado, aclarar(properPrimaryColor, 0.35f))
            historialResumen.text = resumen(e)
            historialFecha.text = activity.cuando(e.creada)
            historialIcono.applyColorFilter(textColor)
            listOf(historialTitulo, historialResumen, historialFecha).forEach { it.setTextColor(textColor) }
        }
    }

    private fun resumen(e: Ejecucion): String {
        val partes = mutableListOf(
            activity.resources.getQuantityString(R.plurals.normalizados, e.normalizados, e.normalizados),
            activity.resources.getQuantityString(R.plurals.saltados, e.saltados, e.saltados)
        )
        if (e.errores > 0) partes.add(activity.resources.getQuantityString(R.plurals.con_error, e.errores, e.errores))
        when (e.final) {
            Final.EN_CURSO.name -> partes.add(activity.getString(R.string.en_curso))
            Final.CANCELADO.name -> partes.add(activity.getString(R.string.cancelado))
            Final.SIN_ESPACIO.name -> partes.add(activity.getString(R.string.sin_espacio))
            Final.TIEMPO_AGOTADO.name, Final.INTERRUMPIDO.name -> partes.add(activity.getString(R.string.interrumpido))
        }
        return partes.joinToString(" · ")
    }

    private fun preguntarBorrar() {
        val elegidas = ejecuciones.filter { selectedKeys.contains(it.id.toInt()) }
        if (elegidas.isEmpty()) return
        ConfirmationDialog(
            activity,
            message = activity.resources.getQuantityString(R.plurals.pregunta_quitar, elegidas.size, elegidas.size),
            positive = R.string.quitar,
            negative = org.fossify.commons.R.string.cancel
        ) {
            alBorrar(elegidas.map { it.uuid })
            finishActMode()
        }
    }
}
