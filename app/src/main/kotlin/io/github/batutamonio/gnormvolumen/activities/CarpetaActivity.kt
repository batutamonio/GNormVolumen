package io.github.batutamonio.gnormvolumen.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import io.github.batutamonio.gnormvolumen.R
import io.github.batutamonio.gnormvolumen.adapters.ArchivosAdapter
import io.github.batutamonio.gnormvolumen.adapters.ArchivosAdapter.Elemento
import io.github.batutamonio.gnormvolumen.databases.AppDatabase
import io.github.batutamonio.gnormvolumen.databinding.ActivityCarpetaBinding
import io.github.batutamonio.gnormvolumen.dialogs.PreguntaDialog
import io.github.batutamonio.gnormvolumen.extensions.config
import io.github.batutamonio.gnormvolumen.extensions.decimal
import io.github.batutamonio.gnormvolumen.extensions.pintarPildora
import io.github.batutamonio.gnormvolumen.extensions.preguntarSubcarpetas
import io.github.batutamonio.gnormvolumen.extensions.tienePermiso
import io.github.batutamonio.gnormvolumen.extensions.tomarPermiso
import io.github.batutamonio.gnormvolumen.extensions.verdeTexto
import io.github.batutamonio.gnormvolumen.helpers.DURACION_MINIMA_MS
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_CARPETA
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_CARPETA_ID
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_DOCUMENTO
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_NOMBRE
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
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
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

    /** Para volver a elegir la carpeta cuando Android ya no da permiso sobre ella. */
    private val elegirCarpeta = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) {
            if (modo == Modo.CARGANDO) finish()
        } else {
            tomarPermiso(uri)
            preguntarSubcarpetas(uri) { incluir ->
                carpetaUri = uri
                conSubcarpetas = incluir
                escanear()
            }
        }
    }

    /** Tras recortar un audio se vuelve a escanear la carpeta para ver el archivo nuevo. */
    private val recortar = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resultado ->
        if (resultado.resultCode == RESULT_OK && modo == Modo.REVISION) escanear(conservarMarcas = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.carpetaPie))
        setupMaterialScrollListener(binding.carpetaLista, binding.carpetaAppbar)
        adaptador = ArchivosAdapter(this, { pintarBoton() }) { mostrarDetalle(it) }
        configurarMenu()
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
                carpetaUri = Uri.parse(Proceso.ejecucion!!.carpetaUri)
                conSubcarpetas = Proceso.ejecucion!!.subcarpetas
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

    // ---------- Menú ----------

    private fun configurarMenu() {
        binding.carpetaToolbar.inflateMenu(R.menu.menu_carpeta)
        binding.carpetaToolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.refrescar -> refrescar()
                R.id.marcar_todo -> marcarTodo(true)
                R.id.desmarcar_todo -> marcarTodo(false)
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
    }

    private fun pintarMenu() {
        val menu = binding.carpetaToolbar.menu
        val hayPendientes = modo == Modo.REVISION && revision.any { it.estadoEnum == Estado.PENDIENTE }
        menu.findItem(R.id.marcar_todo)?.isVisible = hayPendientes
        menu.findItem(R.id.desmarcar_todo)?.isVisible = hayPendientes
        menu.findItem(R.id.refrescar)?.apply {
            isVisible = carpetaUri != null && (modo == Modo.REVISION || modo == Modo.INFORME)
            isEnabled = !Proceso.activo
            icon?.alpha = if (isEnabled) 255 else 102
        }
    }

    private fun marcarTodo(marcar: Boolean) {
        revision.forEach { it.elegido = marcar }
        pintar()
    }

    /** Vuelve a escanear la carpeta y lleva a la revisión con las casillas. */
    private fun refrescar() {
        if (Proceso.activo) {
            toast(R.string.ya_hay_una_en_curso)
            return
        }
        val uri = carpetaUri ?: return
        if (!tienePermiso(uri)) {
            carpetaPerdida()
            return
        }
        preguntarSubcarpetas(uri) { incluir ->
            conSubcarpetas = incluir
            escanear()
        }
    }

    /** Android ya no deja abrir la carpeta: avisa y pide elegirla de nuevo. */
    private fun carpetaPerdida() {
        PreguntaDialog(
            this,
            titulo = nombreCarpeta,
            mensaje = getString(R.string.carpeta_sin_acceso),
            si = getString(R.string.elegir_de_nuevo),
            no = getString(R.string.cancelar),
            cerrarEsNo = true
        ) { elegir ->
            if (!elegir) {
                if (modo == Modo.CARGANDO) finish()
                return@PreguntaDialog
            }
            try {
                elegirCarpeta.launch(carpetaUri)
            } catch (e: Exception) {
                toast(R.string.no_se_puede_elegir)
                if (modo == Modo.CARGANDO) finish()
            }
        }
    }

    // ---------- Revisión ----------

    private fun escanear(conservarMarcas: Boolean = false) {
        val desmarcados = if (conservarMarcas) revision.filter { !it.elegido }.map { it.ruta }.toSet() else emptySet()
        informeDelHistorial = false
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
                    carpetaPerdida()
                    return@runOnUiThread
                }
                resultado.forEach { if (it.ruta in desmarcados) it.elegido = false }
                revision = resultado
                modo = Modo.REVISION
                pintar()
            }
        }
    }

    private fun empezar() {
        val pendientes = revision.count { it.estadoEnum == Estado.PENDIENTE && it.elegido }
        if (pendientes == 0 || Proceso.activo) return
        // Los pendientes sin marcar no entran en esta pasada
        val lista = revision.filter { it.estadoEnum != Estado.PENDIENTE || it.elegido }
        lista.forEachIndexed { i, r -> r.orden = i }
        handlePermission(PERMISSION_POST_NOTIFICATIONS) {
            // Sin permiso de notificaciones también funciona; solo no se ve el progreso fuera de la app
            val e = Ejecucion(carpeta = nombreCarpeta, carpetaUri = carpetaUri.toString(), subcarpetas = conSubcarpetas)
            lista.forEach { it.ejecucionUuid = e.uuid }
            Proceso.preparar(e, lista)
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
                carpetaUri = Uri.parse(e.carpetaUri)
                conSubcarpetas = e.subcarpetas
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
        pintarMenu()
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
        adaptador.mostrar(lista.map { Elemento.Archivo(it) }, true)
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
                val pendientes = revision.count { it.estadoEnum == Estado.PENDIENTE && it.elegido }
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

    private fun pildora(boton: com.google.android.material.button.MaterialButton, @Suppress("UNUSED_PARAMETER") primario: Int, relleno: Boolean) {
        pintarPildora(boton, relleno)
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
        val titulo = if (r.estadoEnum == Estado.NORMALIZADO) r.nombreFinal else r.nombre
        // Recortar solo en la revisión, con el archivo recién leído de la carpeta
        val recortable = modo == Modo.REVISION && (r.estadoEnum == Estado.PENDIENTE || r.estadoEnum == Estado.YA_MARCADO)
        if (recortable) {
            ConfirmationDialog(this, message = texto, positive = R.string.recortar, negative = R.string.cerrar, dialogTitle = titulo) {
                abrirRecorte(r)
            }
        } else {
            ConfirmationDialog(this, message = texto, positive = org.fossify.commons.R.string.ok, negative = 0, dialogTitle = titulo) {}
        }
    }

    private fun abrirRecorte(r: Resultado) {
        val uri = carpetaUri ?: return
        recortar.launch(Intent(this, RecortarActivity::class.java).apply {
            putExtra(EXTRA_CARPETA, uri.toString())
            putExtra(EXTRA_DOCUMENTO, r.documentoId)
            putExtra(EXTRA_CARPETA_ID, r.carpetaId)
            putExtra(EXTRA_NOMBRE, r.nombre)
        })
    }

    private fun detalleTecnico(r: Resultado) = if (r.detalle.isNotEmpty()) "\n\n${r.detalle}" else ""
}
