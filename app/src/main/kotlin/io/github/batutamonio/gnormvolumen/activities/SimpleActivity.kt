package io.github.batutamonio.gnormvolumen.activities

import android.content.Intent
import io.github.batutamonio.gnormvolumen.R
import io.github.batutamonio.gnormvolumen.helpers.REPOSITORY_NAME
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.activities.CustomizationActivity
import org.fossify.commons.helpers.APP_ICON_IDS
import org.fossify.commons.helpers.APP_LAUNCHER_NAME

open class SimpleActivity : BaseSimpleActivity() {
    // Un solo icono: no usar el cambio de color del icono en Personalizar colores
    override fun getAppIconIDs() = arrayListOf(R.mipmap.ic_launcher)

    override fun getAppLauncherName() = getString(R.string.app_launcher_name)

    override fun getRepositoryName() = REPOSITORY_NAME

    /**
     * Abre Personalizar colores directamente, igual que startCustomizationActivity()
     * pero sin el aviso de «versión falsa», que no aplica a esta app.
     */
    fun abrirPersonalizarColores() {
        Intent(applicationContext, CustomizationActivity::class.java).apply {
            putExtra(APP_ICON_IDS, getAppIconIDs())
            putExtra(APP_LAUNCHER_NAME, getAppLauncherName())
            startActivity(this)
        }
    }
}
