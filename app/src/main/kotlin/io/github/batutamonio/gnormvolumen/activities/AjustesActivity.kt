package io.github.batutamonio.gnormvolumen.activities

import android.os.Bundle
import io.github.batutamonio.gnormvolumen.R
import io.github.batutamonio.gnormvolumen.databinding.ActivityAjustesBinding
import io.github.batutamonio.gnormvolumen.dialogs.OpcionesDialog
import io.github.batutamonio.gnormvolumen.extensions.config
import io.github.batutamonio.gnormvolumen.extensions.decimal
import io.github.batutamonio.gnormvolumen.helpers.OPCIONES_KBPS
import io.github.batutamonio.gnormvolumen.helpers.OPCIONES_OBJETIVO
import io.github.batutamonio.gnormvolumen.helpers.OPCIONES_SUBIDA
import io.github.batutamonio.gnormvolumen.helpers.OPCIONES_TECHO
import io.github.batutamonio.gnormvolumen.helpers.Proceso
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon

class AjustesActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityAjustesBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.ajustesScroll))
        setupMaterialScrollListener(binding.ajustesScroll, binding.ajustesAppbar)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.ajustesAppbar, NavigationIcon.Arrow)
        configurar()
        updateTextColors(binding.ajustesScroll)
        arrayOf(binding.ajustesSeccionColores, binding.ajustesSeccionNormalizacion)
            .forEach { it.setTextColor(getProperPrimaryColor()) }
    }

    private fun lufs(decimas: Int) = getString(R.string.valor_lufs, decimal(decimas / 10.0))
    private fun dbtp(decimas: Int) = getString(R.string.valor_dbtp, decimal(decimas / 10.0))
    private fun kbps(valor: Int) = getString(R.string.valor_kbps, valor)
    private fun db(valor: Int) = getString(R.string.valor_db, valor)

    private fun configurar() {
        binding.apply {
            ajustesColoresHolder.setOnClickListener { abrirPersonalizarColores() }

            ajustesObjetivo.text = lufs(config.objetivoDecimas)
            ajustesObjetivoHolder.setOnClickListener {
                elegir(R.string.sonoridad_objetivo, OPCIONES_OBJETIVO, config.objetivoDecimas, ::lufs) { config.objetivoDecimas = it }
            }
            ajustesTecho.text = dbtp(config.techoDecimas)
            ajustesTechoHolder.setOnClickListener {
                elegir(R.string.pico_maximo, OPCIONES_TECHO, config.techoDecimas, ::dbtp) { config.techoDecimas = it }
            }
            ajustesKbps.text = kbps(config.kbps)
            ajustesKbpsHolder.setOnClickListener {
                elegir(R.string.calidad_aac, OPCIONES_KBPS, config.kbps, ::kbps) { config.kbps = it }
            }
            ajustesSubida.text = db(config.subidaMaxima)
            ajustesSubidaHolder.setOnClickListener {
                elegir(R.string.subida_maxima, OPCIONES_SUBIDA, config.subidaMaxima, ::db) { config.subidaMaxima = it }
            }
        }
    }

    private fun elegir(titulo: Int, opciones: List<Int>, actual: Int, texto: (Int) -> String, guardar: (Int) -> Unit) {
        if (Proceso.activo) {
            toast(R.string.ajustes_durante_proceso)
            return
        }
        OpcionesDialog(this, getString(titulo), opciones.map(texto), opciones.indexOf(actual)) {
            guardar(opciones[it])
            configurar()
        }
    }
}
