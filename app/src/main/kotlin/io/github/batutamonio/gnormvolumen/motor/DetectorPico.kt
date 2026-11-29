package io.github.batutamonio.gnormvolumen.motor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Pico real (true peak) con sobremuestreo ×4, como pide la ITU-R BS.1770: además de cada
 * muestra se calculan los tres puntos intermedios entre ella y la siguiente con un filtro
 * sinc de 12 coeficientes y ventana de Hann.
 *
 * Funciona en flujo: cada frame que entra permite calcular el pico del frame que entró
 * [RETARDO] frames antes. Para ahorrar cálculo, solo se interpola cuando las muestras
 * cercanas podrían superar [minimoInteres].
 */
class DetectorPico(private val canales: Int) {
    private val historia = Array(canales) { FloatArray(TAPS) }
    private var n = -1L
    private var picoIntervaloAnterior = 0f

    /** Lo que se considera interesante: por debajo de este valor no se interpola. */
    var minimoInteres = 0f

    /**
     * Mete un frame (una muestra por canal, a partir de [inicio] en [datos]) y devuelve el pico
     * del frame que entró hace [RETARDO] frames, o -1 si aún no hay ninguno listo.
     * El pico de un frame incluye los puntos intermedios con el anterior y con el siguiente.
     */
    fun empujar(datos: FloatArray, inicio: Int): Float {
        n++
        val pos = (n % TAPS).toInt()
        for (c in 0 until canales) historia[c][pos] = datos[inicio + c]
        if (n < RETARDO) return -1f

        // Frame central t = n - 6: sus vecinos x[t-5..t+6] son las 12 últimas muestras.
        val base = ((n + 1) % TAPS).toInt()
        var picoMuestra = 0f
        var maxVentana = 0f
        for (c in 0 until canales) {
            val h = historia[c]
            val central = abs(h[(base + 5) % TAPS])
            if (central > picoMuestra) picoMuestra = central
            for (k in 0 until TAPS) {
                val v = abs(h[(base + k) % TAPS])
                if (v > maxVentana) maxVentana = v
            }
        }
        var picoIntervalo = picoMuestra
        if (maxVentana * COTA > minimoInteres) {
            for (c in 0 until canales) {
                val h = historia[c]
                for (p in 0 until 3) {
                    val coef = COEF[p]
                    var y = 0f
                    for (k in 0 until TAPS) y += coef[k] * h[(base + k) % TAPS]
                    val a = abs(y)
                    if (a > picoIntervalo) picoIntervalo = a
                }
            }
        }
        val pico = max(picoIntervalo, picoIntervaloAnterior)
        picoIntervaloAnterior = picoIntervalo
        return pico
    }

    companion object {
        const val TAPS = 12
        const val RETARDO = 6

        /** Coeficientes de las fases 1/4, 2/4 y 3/4 entre x[t] y x[t+1]. */
        val COEF: Array<FloatArray> = Array(3) { p ->
            val fase = (p + 1) / 4.0
            FloatArray(TAPS) { k ->
                // muestra x[t - 5 + k]; distancia al punto t + fase
                val d = fase - (k - 5)
                val sinc = if (d == 0.0) 1.0 else sin(PI * d) / (PI * d)
                val ventana = if (abs(d) < 6.0) 0.5 * (1 + cos(PI * d / 6.0)) else 0.0
                (sinc * ventana).toFloat()
            }
        }

        /** Lo más que puede valer un punto interpolado respecto a la mayor muestra cercana. */
        val COTA: Float = COEF.maxOf { f -> f.sumOf { abs(it).toDouble() } }.toFloat()
    }
}
