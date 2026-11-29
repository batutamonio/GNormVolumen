package io.github.batutamonio.gnormvolumen.motor

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.tan

/**
 * Sonoridad integrada (LUFS) según la ITU-R BS.1770-4 / EBU R 128: filtro K, bloques de
 * 400 ms que avanzan 100 ms, umbral absoluto de -70 LUFS y umbral relativo de -10 LU.
 * Mide también el pico real con [DetectorPico].
 */
class MedidorSonoridad(private val canales: Int, frecuencia: Int) {
    private val segmento = max(1, frecuencia / 10)
    private var acumulado = 0.0
    private var enSegmento = 0
    private var energias = DoubleArray(1024)
    private var numSegmentos = 0

    private val filtros = Array(canales) { FiltroK(frecuencia) }
    private val detector = DetectorPico(canales)
    private var pico = 0f
    var frames = 0L
        private set

    fun anadir(datos: FloatArray, numFrames: Int) {
        var i = 0
        for (f in 0 until numFrames) {
            var suma = 0.0
            for (c in 0 until canales) {
                val y = filtros[c].filtrar(datos[i + c].toDouble())
                suma += y * y
            }
            val p = detector.empujar(datos, i)
            if (p > pico) {
                pico = p
                detector.minimoInteres = p
            }
            acumulado += suma
            enSegmento++
            if (enSegmento == segmento) {
                guardarSegmento(acumulado / segmento)
                acumulado = 0.0
                enSegmento = 0
            }
            i += canales
        }
        frames += numFrames
    }

    private fun guardarSegmento(energia: Double) {
        if (numSegmentos == energias.size) energias = energias.copyOf(energias.size * 2)
        energias[numSegmentos++] = energia
    }

    /** Termina de leer los últimos frames pendientes del detector de picos. */
    fun terminar() {
        val ceros = FloatArray(canales)
        repeat(DetectorPico.RETARDO) {
            val p = detector.empujar(ceros, 0)
            if (p > pico) pico = p
        }
    }

    /** Sonoridad integrada en LUFS, o null si no hay nada medible (silencio o demasiado corto). */
    fun sonoridad(): Double? {
        val bloques = numSegmentos - 3
        if (bloques <= 0) return null
        val z = DoubleArray(bloques) { j -> (energias[j] + energias[j + 1] + energias[j + 2] + energias[j + 3]) / 4.0 }
        val absoluto = energiaDe(-70.0)
        var suma = 0.0
        var cuenta = 0
        for (v in z) if (v > absoluto) { suma += v; cuenta++ }
        if (cuenta == 0) return null
        val relativo = suma / cuenta * 10.0.pow(-10.0 / 10.0)
        suma = 0.0
        cuenta = 0
        for (v in z) if (v > absoluto && v > relativo) { suma += v; cuenta++ }
        if (cuenta == 0) return null
        return -0.691 + 10 * log10(suma / cuenta)
    }

    /** Pico real en dBTP. */
    fun picoReal(): Double = if (pico <= 0f) -120.0 else 20 * log10(pico.toDouble())

    private fun energiaDe(lufs: Double) = 10.0.pow((lufs + 0.691) / 10.0)

    /** Filtro K: estante de agudos + paso alto, calculado para cualquier frecuencia de muestreo. */
    private class FiltroK(fs: Int) {
        private val b0: Double; private val b1: Double; private val b2: Double
        private val a1: Double; private val a2: Double
        private val c1: Double; private val c2: Double
        private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
        private var u1 = 0.0; private var u2 = 0.0; private var v1 = 0.0; private var v2 = 0.0

        init {
            var f0 = 1681.974450955533
            val g = 3.999843853973347
            var q = 0.7071752369554196
            var k = tan(PI * f0 / fs)
            val vh = 10.0.pow(g / 20.0)
            val vb = vh.pow(0.4996667741545416)
            var a0 = 1.0 + k / q + k * k
            b0 = (vh + vb * k / q + k * k) / a0
            b1 = 2.0 * (k * k - vh) / a0
            b2 = (vh - vb * k / q + k * k) / a0
            a1 = 2.0 * (k * k - 1.0) / a0
            a2 = (1.0 - k / q + k * k) / a0

            f0 = 38.13547087602444
            q = 0.5003270373238773
            k = tan(PI * f0 / fs)
            a0 = 1.0 + k / q + k * k
            c1 = 2.0 * (k * k - 1.0) / a0
            c2 = (1.0 - k / q + k * k) / a0
        }

        fun filtrar(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            // Paso alto: numerador 1, -2, 1
            val v = y - 2.0 * u1 + u2 - c1 * v1 - c2 * v2
            u2 = u1; u1 = y; v2 = v1; v1 = v
            return v
        }
    }
}
