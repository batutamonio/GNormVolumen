package io.github.batutamonio.gnormvolumen.services

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import io.github.batutamonio.gnormvolumen.R
import io.github.batutamonio.gnormvolumen.activities.CarpetaActivity
import io.github.batutamonio.gnormvolumen.databases.AppDatabase
import io.github.batutamonio.gnormvolumen.extensions.config
import io.github.batutamonio.gnormvolumen.helpers.CANAL_NOTIFICACION
import io.github.batutamonio.gnormvolumen.helpers.EXTRA_SEGUIR
import io.github.batutamonio.gnormvolumen.helpers.Escaner
import io.github.batutamonio.gnormvolumen.helpers.ID_NOTIFICACION
import io.github.batutamonio.gnormvolumen.helpers.Proceso
import io.github.batutamonio.gnormvolumen.models.Estado
import io.github.batutamonio.gnormvolumen.models.Final
import io.github.batutamonio.gnormvolumen.motor.Cancelado
import io.github.batutamonio.gnormvolumen.motor.Danado
import io.github.batutamonio.gnormvolumen.motor.Fase
import io.github.batutamonio.gnormvolumen.motor.NoCompatible
import io.github.batutamonio.gnormvolumen.motor.Normalizador
import io.github.batutamonio.gnormvolumen.motor.Receta
import io.github.batutamonio.gnormvolumen.motor.SinEspacio

/**
 * Trabaja en segundo plano con una notificación de progreso, para que la normalización siga
 * aunque se salga de la app o se apague la pantalla.
 */
class NormalizarService : Service() {
    private var bloqueo: PowerManager.WakeLock? = null
    private var ultimaNotificacion = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACCION_CANCELAR) {
            Proceso.motivoParada = Final.CANCELADO
            Proceso.cancelar = true
            return START_NOT_STICKY
        }
        crearCanal(this)
        val notificacion = notificacion(getString(R.string.preparando), 0, true)
        if (Build.VERSION.SDK_INT >= 35) {
            startForeground(ID_NOTIFICACION, notificacion, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID_NOTIFICACION, notificacion, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(ID_NOTIFICACION, notificacion)
        }
        if (Proceso.activo || Proceso.ejecucion == null) {
            if (!Proceso.activo) detener()
            return START_NOT_STICKY
        }
        Proceso.activo = true
        Thread({ trabajar() }, "normalizar").start()
        return START_NOT_STICKY
    }

    // Android 15 limita el trabajo en segundo plano a unas 6 horas al día
    override fun onTimeout(startId: Int, fgsType: Int) {
        Proceso.motivoParada = Final.TIEMPO_AGOTADO
        Proceso.cancelar = true
    }

    private fun trabajar() {
        val ejecucion = Proceso.ejecucion!!
        val lista = Proceso.resultados
        val dao = AppDatabase.get(this).historial()
        bloqueo = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GNormVolumen:normalizar")
            .apply { acquire(12 * 60 * 60 * 1000L) }
        var final = Final.TERMINADO
        try {
            dao.crear(ejecucion, lista)
            // La fila nueva sustituye a la anterior de la misma carpeta
            dao.juntarPorCarpeta()
            dao.marcarInterrumpidas(ejecucion.uuid, System.currentTimeMillis())
            val receta = Receta(config.objetivo, config.techo, config.kbps, config.subidaMaxima.toDouble())
            val normalizador = Normalizador(this, Escaner(this, Uri.parse(ejecucion.carpetaUri)), receta)

            for (r in lista) {
                if (r.estadoEnum != Estado.PENDIENTE) continue
                if (Proceso.cancelar) break
                Proceso.actual = r
                Proceso.fase = Fase.MIDIENDO
                Proceso.fraccionArchivo = 0.0
                r.estado = Estado.EN_CURSO.name
                Proceso.avisar()
                var parar = false
                try {
                    normalizador.procesar(r, { Proceso.cancelar }) { fase, fraccion ->
                        Proceso.fase = fase
                        Proceso.fraccionArchivo = fraccion
                        Proceso.avisar(false)
                        actualizarNotificacion(false)
                    }
                } catch (e: Cancelado) {
                    r.estado = Estado.PENDIENTE.name
                    parar = true
                } catch (e: SinEspacio) {
                    r.estado = Estado.PENDIENTE.name
                    r.detalle = e.message ?: ""
                    Proceso.motivoParada = Final.SIN_ESPACIO
                    parar = true
                } catch (e: NoCompatible) {
                    r.estado = Estado.NO_COMPATIBLE.name
                    r.detalle = e.message ?: ""
                } catch (e: Danado) {
                    r.estado = Estado.DANADO.name
                    r.detalle = e.message ?: ""
                } catch (e: Exception) {
                    r.estado = Estado.ERROR.name
                    r.detalle = e.message ?: e.javaClass.simpleName
                }
                r.modificada = System.currentTimeMillis()
                dao.actualizarResultado(r)
                Proceso.actual = null
                if (!parar) Proceso.hechos++
                Proceso.avisar()
                actualizarNotificacion(true)
                if (parar) break
            }
            if (Proceso.cancelar || Proceso.motivoParada != null) final = Proceso.motivoParada ?: Final.CANCELADO
        } catch (e: Exception) {
            final = Final.INTERRUMPIDO
        } finally {
            lista.filter { it.estadoEnum == Estado.EN_CURSO }.forEach { it.estado = Estado.PENDIENTE.name }
            ejecucion.normalizados = lista.count { it.estadoEnum == Estado.NORMALIZADO }
            ejecucion.saltados = lista.count { it.estadoEnum.esSaltado }
            ejecucion.errores = lista.count { it.estadoEnum.esError }
            ejecucion.final = final.name
            ejecucion.modificada = System.currentTimeMillis()
            try { dao.actualizarEjecucion(ejecucion) } catch (_: Exception) {}
            Proceso.motivoParada = final
            Proceso.activo = false
            Proceso.avisar()
            avisoFinal(final, ejecucion.normalizados, ejecucion.saltados, ejecucion.errores)
            try { bloqueo?.release() } catch (_: Exception) {}
            detener()
        }
    }

    private fun detener() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
    }

    private fun actualizarNotificacion(siempre: Boolean) {
        val ahora = SystemClock.elapsedRealtime()
        if (!siempre && ahora - ultimaNotificacion < 1000) return
        ultimaNotificacion = ahora
        val texto = getString(R.string.normalizando_x_de_y, minOf(Proceso.hechos + 1, Proceso.total), Proceso.total)
        val n = notificacion(texto, (Proceso.fraccion() * 100).toInt(), false, Proceso.actual?.nombre)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(ID_NOTIFICACION, n)
    }

    private fun abrirPantalla(): PendingIntent {
        val intent = Intent(this, CarpetaActivity::class.java).apply {
            putExtra(EXTRA_SEGUIR, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun notificacion(titulo: String, progreso: Int, indeterminado: Boolean, texto: String? = null): Notification {
        val cancelar = PendingIntent.getService(
            this, 1, Intent(this, NormalizarService::class.java).setAction(ACCION_CANCELAR),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CANAL_NOTIFICACION)
            .setSmallIcon(R.drawable.ic_notificacion)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setProgress(100, progreso, indeterminado)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(abrirPantalla())
            .addAction(0, getString(R.string.cancelar), cancelar)
            .build()
    }

    private fun avisoFinal(final: Final, normalizados: Int, saltados: Int, errores: Int) {
        val titulo = getString(
            when (final) {
                Final.TERMINADO -> R.string.notificacion_terminado
                Final.CANCELADO -> R.string.notificacion_cancelado
                Final.SIN_ESPACIO -> R.string.notificacion_sin_espacio
                Final.TIEMPO_AGOTADO -> R.string.notificacion_tiempo
                else -> R.string.notificacion_interrumpido
            }
        )
        val n = NotificationCompat.Builder(this, CANAL_NOTIFICACION)
            .setSmallIcon(R.drawable.ic_notificacion)
            .setContentTitle(titulo)
            .setContentText(getString(R.string.resumen_corto, normalizados, saltados, errores))
            .setContentIntent(abrirPantalla())
            .setAutoCancel(true)
            .build()
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(ID_NOTIFICACION + 1, n)
    }

    companion object {
        const val ACCION_CANCELAR = "io.github.batutamonio.gnormvolumen.CANCELAR"

        fun crearCanal(context: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val canal = NotificationChannel(CANAL_NOTIFICACION, context.getString(R.string.canal_normalizacion), NotificationManager.IMPORTANCE_LOW)
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(canal)
        }

        fun iniciar(context: Context) {
            val intent = Intent(context, NormalizarService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }
    }
}
