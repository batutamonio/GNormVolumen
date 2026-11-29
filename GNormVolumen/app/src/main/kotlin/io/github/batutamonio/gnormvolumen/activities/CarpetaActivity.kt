package io.github.batutamonio.gnormvolumen.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import io.github.batutamonio.gnormvolumen.R
import io.github.batutamonio.gnormvolumen.adapters.ArchivosAdapter
import io.github.batutamonio.gnormvolumen.adapters.ArchivosAdapter.Elemento
import io.github.batutamonio.gnormvolumen.databases.AppDatabase
import io.github.batutamonio.gnormvolumen.databinding.ActivityCarpetaBinding
import io.github.batutamonio.gnormvolumen.extensions.config
import io.github.batutamonio.gnormvolumen.extensions.decimal
import io.github.batutamonio.gnormvolumen.extensions.ALFA_FONDO_CONTROL
import io.github.batutamonio.gnormvolumen.extensions.ALFA_INACTIVO
import io.github.batutamonio.gnormvolumen.extensions.verdeTexto
import io.github.batutamonio.gnormvolumen.helpers.DURACION_MINIMA_MS
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_CARPETA
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_EJECUCION
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_SUBCARPETAS
import io.github.batutamonio.gnormvolumen.helpers.Escaner
import io.github.batutamonio.gnormvolumen.helpers.MARGEN_YA_NORMALIZADO
import io.github.batutamonio.gnormvolumen.helpers.Proceso
import io.github.batutamonio.gnormvolumen.models.Ejecucion
import io.github.batutamonio.gnormvolumen.models.Estado
import io.github.batutamonio.gnormvolumen.models.Final
import io.github.batutamonio.gnormvolumen.models.Resultado
import io.github.batutamonio.gnormvolumen.motor.Fase
import io.github.batutamonio.gnormvolumen.services.NormalizarService
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.lightenColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.underlineText
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.PERMISSION_POST_NOTIFICATIONS
import org.fossify.commons.helpers.ensureBackgroundThread
import android.content.res.ColorStateList
import android.graphics.Color

/**
 * Una carpeta: revisión previa, progreso mientras se normaliza e informe final.
 * También abre los informes guardados del historial.
 */
class CarpetaActivity : SimpleActivity() {
    private enum class Modo { CARGANDO, REVISION, PROCESO, INFORME }

    private val binding by viewBinding(ActivityCarpetaBinding::inflate)
    private lateinit var adaptador: ArchivosAdapter
    private var modo = Modo.CARGANDO
    private var carpetaUri: Uri? = null
    private var conSubcarpetas = false
    private var nombreCarpeta = ""
    private var revision = listOf<Resultado>()
    private var informeDelHistorial = false

    private val alCambiarProceso: () -> Unit = { refrescarProceso() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.carpetaPie))
        setupMaterialScrollListener(binding.carpetaLista, binding.carpetaAppbar)
        adaptador = ArchivosAdapter(this) { mostrarDetalle(it) }
        binding.carpetaLista.adapter = adaptador
        binding.carpetaVacioEnlace.underlineText()
        binding.carpetaVacioEnlace.setOnClickListener { finish() }
        iniciar(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        iniciar(intent)
    }

    private fun iniciar(intent: Intent) {
        val carpeta = intent.getStringExtra(EXTRA_CARPETA)
        val ejecucion = intent.getStringExtra(EXTRA_EJECUCION)
        when {
            carpeta != null && !Proceso.activo -> {
                carpetaUri = Uri.parse(carpeta)
                conSubcarpetas = intent.getBooleanExtra(EXTRA_SUBCARPETAS, false)
                escanear()
            }
            ejecucion != null -> cargarInforme(ejecucion)
            Proceso.ejecucion != null -> {
                nombreCarpeta = Proceso.ejecucion!!.carpeta
                modo = if (Proceso.activo) Modo.PROCESO else Modo.INFORME
                pintar()
            }
            else -> finish()
        }
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.carpetaAppbar, NavigationIcon.Arrow)
        updateTextColors(binding.carpetaCoordinator)
        val texto = getProperTextColor()
        val primario = getProperPrimaryColor()
        adaptador.colores(texto, primario, verdeTexto())
        binding.carpetaFastscroller.updateColors(primario)
        binding.carpetaVacioEnlace.setTextColor(verdeTexto())
        binding.carpetaTarjeta.background?.mutate()?.setTint(getProperBackgroundColor().lightenColor(6))
        binding.carpetaBarra.progressTintList = ColorStateList.valueOf(primario)
        binding.carpetaBarra.progressBackgroundTintList = ColorStateList.valueOf(texto)
        binding.carpetaCargandoRueda.indeterminateTintList = ColorStateList.valueOf(primario)
        pintarBoton()
        Proceso.escuchar(alCambiarProceso)
        if (modo == Modo.PROCESO || (modo == Modo.INFORME && !informeDelHistorial)) refrescarProceso()
    }

    override fun onPause() {
        super.onPause()
        Proceso.dejarDeEscuchar(alCambiarProceso)
    }

    // ---------- Revisión ----------

    private fun escanear() {
        modo = Modo.CARGANDO
        pintar()
        val uri = carpetaUri ?: return
        ensureBackgroundThread {
            val escaner = Escaner(this, uri)
            val resultado = try {
                nombreCarpeta = escaner.nombreCarpeta()
                escaner.escanear(conSubcarpetas)
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (resultado == null) {
                    toast(R.string.no_se_puede_leer_carpeta)
                    finish()
                    return@runOnUiThread
                }
                revision = resultado
                modo = Modo.REVISION
                pintar()
            }
        }
    }

    private fun empezar() {
        val pendientes = revision.count { it.estadoEnum == Estado.PENDIENTE }
        if (pendientes == 0 || Proceso.activo) return
        handlePermission(PERMISSION_POST_NOTIFICATIONS) {
            // Sin permiso de notificaciones también funciona; solo no se ve el progreso fuera de la app
            val e = Ejecucion(carpeta = nombreCarpeta, carpetaUri = carpetaUri.toString(), subcarpetas = conSubcarpetas)
            revision.forEach { it.ejecucionUuid = e.uuid }
            Proceso.preparar(e, revision)
            NormalizarService.iniciar(this)
            modo = Modo.PROCESO
            pintar()
        }
    }

    // ---------- Proceso ----------

    private fun refrescarProceso() {
        if (informeDelHistorial || isFinishing) return
        if (Proceso.ejecucion == null) return
        if (modo == Modo.PROCESO && !Proceso.activo && Proceso.motivoParada != null) modo = Modo.INFORME
        if (modo == Modo.PROCESO || modo == Modo.INFORME) pintar()
    }

    private fun cancelar() {
        ConfirmationDialog(
            this,
            message = getString(R.string.pregunta_cancelar),
            positive = R.string.cancelar_proceso,
            negative = R.string.seguir
        ) {
            Proceso.motivoParada = Final.CANCELADO
            Proceso.cancelar = true
        }
    }

    // ---------- Informe ----------

    private fun cargarInforme(uuid: String) {
        informeDelHistorial = true
        modo = Modo.CARGANDO
        pintar()
        ensureBackgroundThread {
            val dao = AppDatabase.get(this).historial()
            val e = dao.ejecucion(uuid)
            val lista = dao.resultados(uuid)
            runOnUiThread {
                if (e == null) {
                    finish()
                    return@runOnUiThread
                }
                nombreCarpeta = e.carpeta
                revision = lista
                finalHistorial = runCatching { Final.valueOf(e.final) }.getOrDefault(Final.TERMINADO)
                modo = Modo.INFORME
                pintar()
            }
        }
    }

    private var finalHistorial = Final.TERMINADO

    // ---------- Pintar ----------

    private fun pintar() {
        val lista = when {
            informeDelHistorial -> revision
            modo == Modo.PROCESO || modo == Modo.INFORME -> Proceso.resultados
            else -> revision
        }
        binding.carpetaToolbar.title = if (modo == Modo.INFORME) getString(R.string.informe_de, nombreCarpeta) else nombreCarpeta
        binding.carpetaCargando.beVisibleIf(modo == Modo.CARGANDO)
        binding.carpetaFastscroller.beVisibleIf(modo != Modo.CARGANDO && lista.isNotEmpty())
        binding.carpetaVacio.beVisibleIf(modo == Modo.REVISION && lista.isEmpty())
        binding.carpetaVacioEnlace.beVisibleIf(modo == Modo.REVISION && lista.isEmpty())
        binding.carpetaAviso.beGone()
        binding.carpetaTarjeta.beGone()
        binding.carpetaResumen.beGone()
        binding.carpetaEstado.beGone()

        when (modo) {
            Modo.CARGANDO -> {}
            Modo.REVISION -> pintarRevision(lista)
            Modo.PROCESO -> pintarProceso(lista)
            Modo.INFORME -> pintarInforme(lista)
        }
        pintarBoton()
    }

    private fun pintarRevision(lista: List<Resultado>) {
        if (lista.isEmpty()) return
        val marcados = lista.count { it.estadoEnum == Estado.YA_MARCADO }
        val noCompatibles = lista.count { it.estadoEnum == Estado.NO_COMPATIBLE }
        val repetidos = lista.count { it.estadoEnum == Estado.NOMBRE_REPETIDO }
        val partes = mutableListOf(resources.getQuantityString(R.plurals.audios, lista.size, lista.size))
        if (marcados > 0) partes.add(resources.getQuantityString(R.plurals.ya_normalizados, marcados, marcados))
        if (noCompatibles > 0) partes.add(resources.getQuantityString(R.plurals.no_compatibles, noCompatibles, noCompatibles))
        if (repetidos > 0) partes.add(resources.getQuantityString(R.plurals.nombres_repetidos, repetidos, repetidos))
        binding.carpetaEstado.text = partes.joinToString(" · ")
        binding.carpetaEstado.beVisible()
        val cambianExtension = lista.any { it.estadoEnum == Estado.PENDIENTE && !it.nombre.endsWith(".m4a", ignoreCase = true) }
        binding.carpetaAviso.beVisibleIf(cambianExtension)
        adaptador.mostrar(lista.map { Elemento.Archivo(it) })
    }

    private fun pintarProceso(lista: List<Resultado>) {
        binding.carpetaTarjeta.beVisible()
        val total = Proceso.total
        binding.carpetaProgresoTitulo.text = getString(R.string.normalizando_x_de_y, minOf(Proceso.hechos + 1, total), total)
        binding.carpetaBarra.progress = (Proceso.fraccion() * 1000).toInt()
        binding.carpetaProgresoArchivo.text = Proceso.actual?.ruta ?: ""
        binding.carpetaProgresoFase.text = when (Proceso.fase) {
            Fase.MIDIENDO -> getString(R.string.fase_midiendo)
            Fase.CODIFICANDO -> getString(R.string.fase_codificando, config.kbps)
            Fase.COMPROBANDO -> getString(R.string.fase_comprobando)
            Fase.SUSTITUYENDO -> getString(R.string.fase_sustituyendo)
            null -> getString(R.string.preparando)
        }
        binding.carpetaEstado.text = getString(R.string.puedes_salir)
        binding.carpetaEstado.beVisible()
        adaptador.mostrar(lista.map { Elemento.Archivo(it) })
    }

    private fun pintarInforme(lista: List<Resultado>) {
        val normalizados = lista.count { it.estadoEnum == Estado.NORMALIZADO }
        val errores = lista.count { it.estadoEnum.esError }
        val saltados = lista.count { it.estadoEnum.esSaltado }
        binding.carpetaResumen.beVisible()
        binding.carpetaResumenNormalizados.text = normalizados.toString()
        binding.carpetaResumenSaltados.text = saltados.toString()
        binding.carpetaResumenErrores.text = errores.toString()
        binding.carpetaResumenErrores.setTextColor(if (errores > 0) ContextCompat.getColor(this, R.color.rojo_error) else getProperTextColor())

        val final = if (informeDelHistorial) finalHistorial else (Proceso.motivoParada ?: Final.TERMINADO)
        val estado = when (final) {
            Final.CANCELADO -> getString(R.string.informe_cancelado)
            Final.SIN_ESPACIO -> getString(R.string.informe_sin_espacio)
            Final.TIEMPO_AGOTADO -> getString(R.string.informe_tiempo)
            Final.INTERRUMPIDO -> getString(R.string.informe_interrumpido)
            else -> null
        }
        binding.carpetaEstado.text = estado ?: ""
        binding.carpetaEstado.beVisibleIf(estado != null)

        val grupos = listOf(
            R.string.seccion_con_aviso to lista.filter { it.estadoEnum == Estado.NORMALIZADO && it.topeSubida },
            R.string.seccion_errores to lista.filter { it.estadoEnum.esError },
            R.string.seccion_normalizados to lista.filter { it.estadoEnum == Estado.NORMALIZADO && !it.topeSubida },
            R.string.seccion_saltados to lista.filter { it.estadoEnum.esSaltado },
            R.string.seccion_sin_procesar to lista.filter { it.estadoEnum == Estado.PENDIENTE || it.estadoEnum == Estado.EN_CURSO }
        )
        val elementos = ArrayList<Elemento>()
        grupos.forEach { (titulo, filas) ->
            if (filas.isNotEmpty()) {
                elementos.add(Elemento.Seccion(getString(titulo)))
                filas.forEach { elementos.add(Elemento.Archivo(it)) }
            }
        }
        adaptador.mostrar(elementos)
    }

    private fun pintarBoton() {
        val boton = binding.carpetaBoton
        val primario = getProperPrimaryColor()
        when (modo) {
            Modo.REVISION -> {
                val pendientes = revision.count { it.estadoEnum == Estado.PENDIENTE }
                binding.carpetaPie.beVisibleIf(revision.isNotEmpty())
                boton.text = if (pendientes > 0) resources.getQuantityString(R.plurals.normalizar_n, pendientes, pendientes) else getString(R.string.nada_que_normalizar)
                boton.isEnabled = pendientes > 0
                boton.setOnClickListener { empezar() }
                pildora(boton, primario, true)
            }
            Modo.PROCESO -> {
                binding.carpetaPie.beVisible()
                boton.text = getString(R.string.cancelar)
                boton.isEnabled = !Proceso.cancelar
                boton.setOnClickListener { cancelar() }
                pildora(boton, primario, false)
            }
            Modo.INFORME -> {
                binding.carpetaPie.beVisibleIf(!informeDelHistorial)
                boton.text = getString(R.string.hecho)
                boton.isEnabled = true
                boton.setOnClickListener { finish() }
                pildora(boton, primario, true)
            }
            Modo.CARGANDO -> binding.carpetaPie.beGone()
        }
    }

    private fun pildora(boton: com.google.android.material.button.MaterialButton, primario: Int, relleno: Boolean) {
        boton.rippleColor = ColorStateList.valueOf(Color.parseColor("#40FFFFFF"))
        if (relleno) {
            boton.backgroundTintList = ColorStateList.valueOf(if (boton.isEnabled) primario else getProperTextColor().adjustAlpha(ALFA_FONDO_CONTROL))
            boton.setTextColor(if (boton.isEnabled) primario.getContrastColor() else getProperTextColor().adjustAlpha(ALFA_INACTIVO))
            boton.strokeWidth = 0
        } else {
            boton.backgroundTintList = ColorStateList.valueOf(getProperTextColor().adjustAlpha(ALFA_FONDO_CONTROL))
            boton.setTextColor(if (boton.isEnabled) verdeTexto() else getProperTextColor().adjustAlpha(ALFA_INACTIVO))
            boton.strokeWidth = 0
        }
    }

    // ---------- Detalle ----------

    private fun mostrarDetalle(r: Resultado) {
        val c = config
        val texto = when (r.estadoEnum) {
            Estado.NORMALIZADO -> buildString {
                append(getString(R.string.detalle_original, r.nombre)).append('\n')
                append(getString(R.string.detalle_antes, decimal(r.lufsAntes ?: 0.0), decimal(r.picoAntes ?: 0.0))).append('\n')
                append(getString(R.string.detalle_despues, r.lufsDespues?.let { decimal(it) } ?: "—", r.picoDespues?.let { decimal(it) } ?: "—")).append('\n')
                append(getString(R.string.detalle_ganancia, decimal(r.ganancia ?: 0.0, true)))
                if (r.topeSubida) append("\n\n").append(getString(R.string.detalle_tope, c.subidaMaxima))
                else if (r.limitado) append("\n\n").append(getString(R.string.detalle_limitado))
            }
            Estado.YA_A_OBJETIVO -> getString(R.string.detalle_ya_a_objetivo, decimal(MARGEN_YA_NORMALIZADO), decimal(r.lufsAntes ?: 0.0), decimal(r.picoAntes ?: 0.0))
            Estado.CORTO -> getString(R.string.detalle_corto, (DURACION_MINIMA_MS / 1000).toInt())
            Estado.NOMBRE_REPETIDO -> getString(R.string.detalle_nombre_repetido, r.detalle.ifEmpty { r.nombreFinal })
            Estado.YA_MARCADO -> getString(R.string.detalle_ya_marcado)
            Estado.NO_COMPATIBLE -> getString(R.string.detalle_no_compatible) + detalleTecnico(r)
            Estado.DANADO -> getString(R.string.detalle_danado) + detalleTecnico(r)
            Estado.ERROR -> getString(R.string.detalle_error) + detalleTecnico(r)
            Estado.PENDIENTE -> getString(R.string.detalle_pendiente)
            Estado.EN_CURSO -> getString(R.string.detalle_en_curso)
        }
        ConfirmationDialog(
            this,
            message = texto,
            positive = org.fossify.commons.R.string.ok,
            negative = 0,
            dialogTitle = if (r.estadoEnum == Estado.NORMALIZADO) r.nombreFinal else r.nombre
        ) {}
    }

    private fun detalleTecnico(r: Resultado) = if (r.detalle.isNotEmpty()) "\n\n${r.detalle}" else ""
}
