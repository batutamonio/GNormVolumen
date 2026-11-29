package io.github.batutamonio.gnormvolumen.helpers

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.batutamonio.gnormvolumen.models.Ejecucion
import io.github.batutamonio.gnormvolumen.models.Estado
import io.github.batutamonio.gnormvolumen.models.Final
import io.github.batutamonio.gnormvolumen.models.Resultado
import io.github.batutamonio.gnormvolumen.motor.Fase

/**
 * Estado de la normalización en curso, compartido entre el servicio que trabaja en segundo
 * plano y la pantalla que lo enseña. Solo hay una a la vez.
 */
object Proceso {
    @Volatile var ejecucion: Ejecucion? = null
        private set
    @Volatile var resultados: List<Resultado> = emptyList()
        private set
    @Volatile var activo = false
    @Volatile var cancelar = false
    @Volatile var motivoParada: Final? = null
    @Volatile var actual: Resultado? = null
    @Volatile var fase: Fase? = null
    @Volatile var fraccionArchivo = 0.0
    @Volatile var hechos = 0
    @Volatile var total = 0

    private val principal = Handler(Looper.getMainLooper())
    private val oyentes = LinkedHashSet<() -> Unit>()
    private var ultimoAviso = 0L

    fun preparar(e: Ejecucion, lista: List<Resultado>) {
        ejecucion = e
        resultados = lista
        cancelar = false
        motivoParada = null
        actual = null
        fase = null
        fraccionArchivo = 0.0
        hechos = 0
        total = lista.count { it.estadoEnum == Estado.PENDIENTE }
    }

    /** Fracción total hecha, de 0 a 1. */
    fun fraccion(): Double {
        if (total == 0) return 1.0
        val dentro = when (fase) {
            Fase.MIDIENDO -> fraccionArchivo * 0.45
            Fase.CODIFICANDO -> 0.45 + fraccionArchivo * 0.5
            Fase.COMPROBANDO -> 0.95
            Fase.SUSTITUYENDO -> 0.97
            null -> 0.0
        }
        return ((hechos + if (actual != null) dentro else 0.0) / total).coerceIn(0.0, 1.0)
    }

    fun escuchar(oyente: () -> Unit) {
        principal.post { oyentes.add(oyente) }
    }

    fun dejarDeEscuchar(oyente: () -> Unit) {
        principal.post { oyentes.remove(oyente) }
    }

    /** Avisa a la pantalla. Si [siempre] es false, como mucho cuatro veces por segundo. */
    fun avisar(siempre: Boolean = true) {
        val ahora = SystemClock.elapsedRealtime()
        if (!siempre && ahora - ultimoAviso < 250) return
        ultimoAviso = ahora
        principal.post { oyentes.toList().forEach { it() } }
    }
}
