package io.github.batutamonio.gnormvolumen.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import io.github.batutamonio.gnormvolumen.BuildConfig
import io.github.batutamonio.gnormvolumen.R
import io.github.batutamonio.gnormvolumen.adapters.HistorialAdapter
import io.github.batutamonio.gnormvolumen.databases.AppDatabase
import io.github.batutamonio.gnormvolumen.databinding.ActivityMainBinding
import io.github.batutamonio.gnormvolumen.dialogs.PreguntaDialog
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_CARPETA
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_EJECUCION
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_SEGUIR
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_SUBCARPETAS
import io.github.batutamonio.gnormvolumen.helpers.Escaner
import io.github.batutamonio.gnormvolumen.helpers.PREFIJO_CACHE
import io.github.batutamonio.gnormvolumen.helpers.Proceso
import io.github.batutamonio.gnormvolumen.models.Ejecucion
import io.github.batutamonio.gnormvolumen.extensions.verdeTexto
import org.fossify.commons.extensions.appLaunched
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.underlineText
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.ensureBackgroundThread

class MainActivity : SimpleActivity() {
    override var isSearchBarEnabled = true

    private val binding by viewBinding(ActivityMainBinding::inflate)
    private var todas = listOf<Ejecucion>()
    private var busqueda = ""

    private val elegirCarpeta = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) carpetaElegida(uri)
    }

    private val alCambiarProceso: () -> Unit = { if (!Proceso.activo) cargar() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        appLaunched(BuildConfig.APPLICATION_ID)
        setupEdgeToEdge(padBottomSystem = listOf(binding.mainLista))
        configurarMenu()
        binding.mainFab.setOnClickListener { nuevaCarpeta() }
        binding.mainVacioEnlace.setOnClickListener { nuevaCarpeta() }
        binding.mainVacioEnlace.underlineText()
        if (savedInstanceState == null && !Proceso.activo) limpiarCache()
    }

    override fun onResume() {
        super.onResume()
        binding.mainMenu.updateColors()
        updateTextColors(binding.mainHolder)
        val primario = getProperPrimaryColor()
        binding.mainVacioEnlace.setTextColor(verdeTexto())
        binding.mainFastscroller.updateColors(primario)
        binding.mainFab.setColors(getProperTextColor(), primario, getProperBackgroundColor())
        (binding.mainLista.adapter as? HistorialAdapter)?.apply {
            updateTextColor(getProperTextColor())
            updatePrimaryColor()
        }
        Proceso.escuchar(alCambiarProceso)
        cargar()
    }

    override fun onPause() {
        super.onPause()
        Proceso.dejarDeEscuchar(alCambiarProceso)
    }

    override fun onBackPressedCompat(): Boolean {
        return if (binding.mainMenu.isSearchOpen) {
            binding.mainMenu.closeSearch()
            true
        } else {
            false
        }
    }

    private fun configurarMenu() {
        binding.mainMenu.requireToolbar().inflateMenu(R.menu.menu_main)
        binding.mainMenu.toggleHideOnScroll(false)
        binding.mainMenu.setupMenu()
        binding.mainMenu.updateHintText(getString(R.string.buscar_historial))
        binding.mainMenu.onSearchTextChangedListener = { texto ->
            busqueda = texto
            pintar()
        }
        binding.mainMenu.onSearchClosedListener = {
            busqueda = ""
            pintar()
        }
        binding.mainMenu.requireToolbar().setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.ajustes -> startActivity(Intent(this, AjustesActivity::class.java))
                R.id.acerca_de -> startActivity(Intent(this, AcercaDeActivity::class.java))
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
    }

    private fun cargar() {
        ensureBackgroundThread {
            val lista = AppDatabase.get(this).historial().ejecuciones()
            runOnUiThread {
                todas = lista
                pintar()
            }
        }
    }

    private fun pintar() {
        val filtradas = if (busqueda.isEmpty()) todas else todas.filter { it.carpeta.contains(busqueda, ignoreCase = true) }
        binding.mainVacio.beVisibleIf(filtradas.isEmpty())
        binding.mainVacio.text = getString(if (todas.isEmpty()) R.string.historial_vacio else R.string.sin_coincidencias)
        binding.mainVacioEnlace.beVisibleIf(todas.isEmpty())
        val adaptador = binding.mainLista.adapter as? HistorialAdapter
        if (adaptador == null) {
            binding.mainLista.adapter = HistorialAdapter(this, ArrayList(filtradas), binding.mainLista, { borrar(it) }) {
                abrirInforme(it as Ejecucion)
            }
        } else {
            adaptador.actualizar(ArrayList(filtradas), busqueda)
        }
    }

    private fun borrar(uuids: List<String>) {
        ensureBackgroundThread {
            AppDatabase.get(this).historial().borrar(uuids)
            runOnUiThread {
                toast(R.string.quitado_historial)
                cargar()
            }
        }
    }

    private fun abrirInforme(e: Ejecucion) {
        val enCurso = Proceso.activo && Proceso.ejecucion?.uuid == e.uuid
        startActivity(Intent(this, CarpetaActivity::class.java).apply {
            if (enCurso) putExtra(EXTRA_SEGUIR, true) else putExtra(EXTRA_EJECUCION, e.uuid)
        })
    }

    private fun nuevaCarpeta() {
        if (Proceso.activo) {
            toast(R.string.ya_hay_una_en_curso)
            startActivity(Intent(this, CarpetaActivity::class.java).putExtra(EXTRA_SEGUIR, true))
            return
        }
        try {
            elegirCarpeta.launch(null)
        } catch (e: Exception) {
            toast(R.string.no_se_puede_elegir)
        }
    }

    private fun carpetaElegida(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (_: Exception) {
        }
        ensureBackgroundThread {
            val escaner = Escaner(this, uri)
            val subcarpetas = try { escaner.subcarpetas() } catch (e: Exception) { emptyList() }
            val nombre = escaner.nombreCarpeta()
            runOnUiThread {
                if (subcarpetas.isEmpty()) {
                    abrirCarpeta(uri, false)
                } else {
                    val lista = subcarpetas.take(3).joinToString(", ") + if (subcarpetas.size > 3) "…" else ""
                    PreguntaDialog(
                        this,
                        titulo = getString(R.string.subcarpetas),
                        mensaje = resources.getQuantityString(R.plurals.pregunta_subcarpetas, subcarpetas.size, nombre, subcarpetas.size, lista),
                        si = getString(R.string.incluir_subcarpetas),
                        no = getString(R.string.solo_esta_carpeta)
                    ) { incluir -> abrirCarpeta(uri, incluir) }
                }
            }
        }
    }

    private fun abrirCarpeta(uri: Uri, subcarpetas: Boolean) {
        startActivity(Intent(this, CarpetaActivity::class.java).apply {
            putExtra(EXTRA_CARPETA, uri.toString())
            putExtra(EXTRA_SUBCARPETAS, subcarpetas)
        })
    }

    /** Borra temporales de la caché que pudiera dejar una ejecución cortada. */
    private fun limpiarCache() {
        ensureBackgroundThread {
            cacheDir.listFiles()?.filter { it.name.startsWith(PREFIJO_CACHE) }?.forEach { it.delete() }
        }
    }
}
