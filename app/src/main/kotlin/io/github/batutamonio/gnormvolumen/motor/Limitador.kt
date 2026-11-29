package io.github.batutamonio.gnormvolumen.motor

import kotlin.math.exp
import kotlin.math.max

/**
 * Limitador de picos con anticipación. Mira 5 ms por delante y baja el volumen justo lo
 * necesario para que el pico real no pase de [umbral]; después lo recupera en unos 100 ms.
 *
 * La ganancia de cada frame es la media de una ventana de mínimos, lo que garantiza que en
 * el pico la ganancia ya ha bajado lo suficiente sin escalones bruscos.
 * Retrasa la señal [retardo] frames: los primeros frames salen cuando se llena la anticipación,
 * y [vaciar] saca los que quedan al final.
 */
class Limitador(private val canales: Int, frecuencia: Int, private val umbral: Float) {
    private val ventana = max(1, (frecuencia * 0.005).toInt())
    private val recuperacion = exp(-1.0 / (0.1 * frecuencia))
    val retardo = ventana + DetectorPico.RETARDO - 1

    private val detector = DetectorPico(canales).also { it.minimoInteres = umbral }
    private val tamAudio = retardo + 2
    private val audio = FloatArray(tamAudio * canales)

    // Cola de mínimos (índice y valor), de tamaño ventana + 1
    private val colaIndice = LongArray(ventana + 1)
    private val colaValor = FloatArray(ventana + 1)
    private var cabeza = 0L
    private var cola = 0L

    private val suavizado = DoubleArray(ventana) { 1.0 }
    private var sumaSuavizado = ventana.toDouble()
    private var anterior = 1.0

    private var entrados = 0L
    private var salidos = 0L
    private var reales = 0L

    /** Cuántas veces ha tenido que actuar. */
    var actuaciones = 0L
        private set

    /** Procesa [numFrames] frames de [datos] y escribe en [salida] los que ya están listos. Devuelve cuántos. */
    fun procesar(datos: FloatArray, numFrames: Int, salida: FloatArray): Int {
        reales += numFrames
        return empujarTodo(datos, numFrames, salida)
    }

    /** Saca los frames que quedan dentro. [salida] debe tener sitio para [retardo] frames. */
    fun vaciar(salida: FloatArray): Int {
        val ceros = FloatArray((retardo + 1) * canales)
        return empujarTodo(ceros, retardo + 1, salida)
    }

    private fun empujarTodo(datos: FloatArray, numFrames: Int, salida: FloatArray): Int {
        var escritos = 0
        var i = 0
        for (f in 0 until numFrames) {
            val n = entrados++
            val pos = ((n % tamAudio) * canales).toInt()
            for (c in 0 until canales) audio[pos + c] = datos[i + c]
            i += canales

            val pico = detector.empujar(datos, i - canales)
            if (pico < 0f) continue
            val t = n - DetectorPico.RETARDO
            val necesaria = if (pico > umbral) umbral / pico else 1f
            if (necesaria < 1f) actuaciones++
            meterEnCola(t, necesaria)

            val k = t - ventana + 1
            if (k < 0) continue
            val minimo = colaValor[(cabeza % colaValor.size).toInt()].toDouble()
            val r = if (minimo < anterior) minimo else minimo - (minimo - anterior) * recuperacion
            anterior = r
            val ranura = (k % ventana).toInt()
            sumaSuavizado += r - suavizado[ranura]
            suavizado[ranura] = r
            val ganancia = (sumaSuavizado / ventana).toFloat()

            if (salidos < reales) {
                val origen = ((k % tamAudio) * canales).toInt()
                for (c in 0 until canales) salida[escritos * canales + c] = audio[origen + c] * ganancia
                escritos++
                salidos++
            }
        }
        return escritos
    }

    private fun meterEnCola(t: Long, valor: Float) {
        val tam = colaValor.size
        while (cola > cabeza && colaValor[((cola - 1) % tam).toInt()] >= valor) cola--
        colaIndice[(cola % tam).toInt()] = t
        colaValor[(cola % tam).toInt()] = valor
        cola++
        while (colaIndice[(cabeza % tam).toInt()] <= t - ventana) cabeza++
    }
}
