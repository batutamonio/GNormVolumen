package io.github.batutamonio.gnormvolumen.activities

import android.content.res.ColorStateList
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.SeekBar
import io.github.batutamonio.gnormvolumen.R
import io.github.batutamonio.gnormvolumen.databinding.ActivityRecortarBinding
import io.github.batutamonio.gnormvolumen.extensions.config
import io.github.batutamonio.gnormvolumen.extensions.pintarPildora
import io.github.batutamonio.gnormvolumen.extensions.tiempoPreciso
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_CARPETA
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_CARPETA_ID
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_DOCUMENTO
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_NOMBRE
import io.github.batutamonio.gnormvolumen.helpers.Escaner
import io.github.batutamonio.gnormvolumen.helpers.Proceso
import io.github.batutamonio.gnormvolumen.helpers.RECORTE_MINIMO_MS
import io.github.batutamonio.gnormvolumen.motor.Recortador
import io.github.batutamonio.gnormvolumen.motor.OriginalSustituido
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread

/**
 * Recorta un audio por delante y por detrás: se escucha, se avanza o retrocede de segundo en
 * segundo, se marcan el inicio y el fin en la posición actual y se guarda.
 */
class RecortarActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityRecortarBinding::inflate)
    private val principal = Handler(Looper.getMainLooper())

    private lateinit var escaner: Escaner
    private lateinit var recortador: Recortador
    private var documentoId = ""
    private var carpetaId = ""
    private var nombre = ""
    private var huella: Pair<Long, Long>? = null

    private var reproductor: MediaPlayer? = null
    private var preparado = false
    private var sonando = false
    private var duracion = 0L
    /** Posición mostrada en ms. Mientras suena se lee del reproductor. */
    private var posicion = 0L
    private var inicio = 0L
    private var fin = 0L
    private var guardando = false
    /** El dedo está sobre el deslizador: no se mueve solo mientras suena. */
    private var arrastrando = false

    private val tictac = object : Runnable {
        override fun run() {
            val r = reproductor ?: return
            if (sonando && preparado) {
                if (!arrastrando) {
                    posicion = r.currentPosition.toLong().coerceIn(0, duracion)
                    pintarPosicion()
                }
                principal.postDelayed(this, 50)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.recortarPie))

        val carpeta = intent.getStringExtra(EXTRA_CARPETA)
        documentoId = intent.getStringExtra(EXTRA_DOCUMENTO) ?: ""
        carpetaId = intent.getStringExtra(EXTRA_CARPETA_ID) ?: ""
        nombre = intent.getStringExtra(EXTRA_NOMBRE) ?: ""
        if (carpeta == null || documentoId.isEmpty() || carpetaId.isEmpty() || Proceso.activo) {
            finish()
            return
        }
        escaner = Escaner(this, Uri.parse(carpeta))
        recortador = Recortador(this, escaner, config.kbps)

        binding.recortarNombre.text = nombre
        binding.recortarAtras.setOnClickListener { mover(-1000) }
        binding.recortarAdelante.setOnClickListener { mover(1000) }
        binding.recortarReproducir.setOnClickListener { alternar() }
        binding.recortarMarcarInicio.setOnClickListener {
            inicio = posicion
            pintar()
        }
        binding.recortarMarcarFin.setOnClickListener {
            fin = posicion
            pintar()
        }
        binding.recortarGuardar.setOnClickListener { guardar() }
        binding.recortarDeslizador.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(barra: SeekBar, valor: Int, delUsuario: Boolean) {
                if (!delUsuario) return
                posicion = valor.toLong().coerceIn(0, duracion)
                binding.recortarPosicion.text = tiempoPreciso(posicion)
            }

            override fun onStartTrackingTouch(barra: SeekBar) {
                arrastrando = true
            }

            override fun onStopTrackingTouch(barra: SeekBar) {
                arrastrando = false
                val r = reproductor ?: return
                if (!preparado) return
                posicion = barra.progress.toLong().coerceIn(0, duracion)
                r.seekTo(posicion, MediaPlayer.SEEK_CLOSEST)
                pintar()
            }
        })

        // Datos del archivo en segundo plano: si cambia antes de guardar, no se toca
        ensureBackgroundThread {
            val h = recortador.huella(documentoId)
            val sinPerdida = recortador.sinPerdida(documentoId, nombre)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (h == null) {
                    toast(R.string.archivo_no_esta)
                    finish()
                    return@runOnUiThread
                }
                huella = h
                binding.recortarModo.text = if (sinPerdida) getString(R.string.aviso_recorte_sin_perdida)
                else getString(R.string.aviso_recorte_recodificar, config.kbps)
            }
        }
        preparar(primeraVez = true)
        pintar()
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.recortarAppbar, NavigationIcon.Arrow)
        // La flecha de arriba pasa por la misma comprobación que el botón atrás
        binding.recortarToolbar.setNavigationOnClickListener { if (!onBackPressedCompat()) finish() }
        updateTextColors(binding.recortarCoordinator)
        binding.recortarBarra.progressTintList = ColorStateList.valueOf(getProperPrimaryColor())
        binding.recortarDeslizador.progressTintList = ColorStateList.valueOf(getProperPrimaryColor())
        binding.recortarDeslizador.thumbTintList = ColorStateList.valueOf(getProperPrimaryColor())
        binding.recortarDeslizador.progressBackgroundTintList = ColorStateList.valueOf(getProperTextColor())
        binding.recortarBarra.progressBackgroundTintList = ColorStateList.valueOf(getProperTextColor())
        pintar()
    }

    override fun onPause() {
        super.onPause()
        pausar()
    }

    override fun onDestroy() {
        super.onDestroy()
        principal.removeCallbacksAndMessages(null)
        soltarReproductor()
    }

    override fun onBackPressedCompat(): Boolean {
        if (guardando) return true
        if (hayCambios()) {
            ConfirmationDialog(this, message = getString(R.string.descartar_marcas), positive = R.string.descartar, negative = R.string.seguir_editando) {
                finish()
            }
            return true
        }
        return false
    }

    // ---------- Reproductor ----------

    private fun preparar(primeraVez: Boolean) {
        val r = MediaPlayer()
        reproductor = r
        preparado = false
        try {
            r.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            r.setDataSource(this, escaner.uriDe(documentoId))
            r.setOnPreparedListener {
                preparado = true
                if (primeraVez) {
                    duracion = it.duration.toLong().coerceAtLeast(0)
                    fin = duracion
                    posicion = 0
                }
                if (posicion > 0) it.seekTo(posicion, MediaPlayer.SEEK_CLOSEST)
                pintar()
            }
            r.setOnCompletionListener {
                sonando = false
                posicion = duracion
                pintar()
            }
            r.setOnErrorListener { _, _, _ ->
                if (!preparado) {
                    toast(R.string.no_se_puede_reproducir)
                    finish()
                } else {
                    sonando = false
                    pintar()
                }
                true
            }
            r.prepareAsync()
        } catch (e: Exception) {
            toast(R.string.no_se_puede_reproducir)
            finish()
        }
    }

    private fun soltarReproductor() {
        sonando = false
        preparado = false
        try { reproductor?.release() } catch (_: Exception) {}
        reproductor = null
    }

    private fun alternar() {
        val r = reproductor ?: return
        if (!preparado) return
        if (sonando) {
            pausar()
        } else {
            if (posicion >= duracion) {
                posicion = 0
                r.seekTo(0L, MediaPlayer.SEEK_CLOSEST)
            }
            r.start()
            sonando = true
            principal.removeCallbacks(tictac)
            principal.post(tictac)
            pintar()
        }
    }

    private fun pausar() {
        val r = reproductor ?: return
        if (sonando) {
            try {
                r.pause()
                posicion = r.currentPosition.toLong().coerceIn(0, duracion)
            } catch (_: Exception) {
            }
            sonando = false
            pintar()
        }
    }

    private fun mover(ms: Long) {
        val r = reproductor ?: return
        if (!preparado) return
        if (sonando) posicion = r.currentPosition.toLong()
        posicion = (posicion + ms).coerceIn(0, duracion)
        r.seekTo(posicion, MediaPlayer.SEEK_CLOSEST)
        pintar()
    }

    // ---------- Guardar ----------

    private fun hayCambios() = preparado && (inicio > 0 || fin < duracion)

    private fun sePuedeGuardar() = !guardando && preparado && huella != null && hayCambios() && fin - inicio >= RECORTE_MINIMO_MS

    private fun guardar() {
        if (!sePuedeGuardar()) return
        val h = huella ?: return
        val desde = inicio
        val hasta = fin
        // El reproductor se suelta para que no tenga abierto el archivo mientras se sustituye
        soltarReproductor()
        guardando = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding.recortarBarra.progress = 0
        pintar()
        var originalTocado = false
        ensureBackgroundThread {
            val error = try {
                recortador.recortar(documentoId, carpetaId, nombre, h, desde, hasta) { fraccion ->
                    runOnUiThread { binding.recortarBarra.progress = (fraccion * 1000).toInt() }
                }
                null
            } catch (e: OriginalSustituido) {
                originalTocado = true
                e.message ?: ""
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
            runOnUiThread {
                guardando = false
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (error == null) {
                    toast(R.string.recortado)
                    setResult(RESULT_OK)
                    finish()
                } else {
                    setResult(RESULT_OK)
                    ConfirmationDialog(
                        this,
                        message = getString(R.string.error_recortar) + "\n\n" + error +
                            if (originalTocado) "" else "\n\n" + getString(R.string.original_intacto),
                        positive = org.fossify.commons.R.string.ok,
                        negative = 0,
                        cancelOnTouchOutside = false
                    ) { finish() }
                }
            }
        }
    }

    // ---------- Pintar ----------

    private fun pintarPosicion() {
        binding.recortarPosicion.text = tiempoPreciso(posicion)
        val barra = binding.recortarDeslizador
        val maximo = duracion.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        if (barra.max != maximo) barra.max = maximo
        if (!arrastrando) barra.progress = posicion.coerceIn(0, maximo.toLong()).toInt()
    }

    private fun pintar() {
        binding.recortarDuracion.text = getString(R.string.duracion_x, if (preparado || duracion > 0) tiempoPreciso(duracion) else "…")
        pintarPosicion()
        binding.recortarInicio.text = getString(R.string.inicio_x, tiempoPreciso(inicio))
        binding.recortarFin.text = getString(R.string.fin_x, tiempoPreciso(fin))
        binding.recortarQueda.text = getString(R.string.queda_x, if (fin > inicio) tiempoPreciso(fin - inicio) else "—")
        binding.recortarGuardando.beVisibleIf(guardando)

        val activos = preparado && !guardando
        binding.recortarReproducir.text = getString(if (sonando) R.string.pausa else R.string.reproducir)
        binding.recortarReproducir.setIconResource(
            if (sonando) org.fossify.commons.R.drawable.ic_pause_vector else org.fossify.commons.R.drawable.ic_play_vector
        )
        listOf(
            binding.recortarAtras, binding.recortarReproducir, binding.recortarAdelante,
            binding.recortarMarcarInicio, binding.recortarMarcarFin
        ).forEach {
            it.isEnabled = activos
            pintarPildora(it, false)
        }
        binding.recortarDeslizador.isEnabled = activos
        binding.recortarGuardar.isEnabled = sePuedeGuardar()
        pintarPildora(binding.recortarGuardar, true)
    }
}
