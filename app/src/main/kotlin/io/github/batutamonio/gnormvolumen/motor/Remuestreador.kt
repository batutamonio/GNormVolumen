package io.github.batutamonio.gnormvolumen.motor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Cambia la frecuencia de muestreo con un filtro sinc enventanado (16 pasos por cero),
 * para las frecuencias que el codificador AAC no admite (por ejemplo 96 kHz → 48 kHz).
 */
class Remuestreador(private val canales: Int, private val entrada: Int, private val salida: Int) {
    private val paso = entrada.toDouble() / salida
    private val corte = min(1.0, salida.toDouble() / entrada) * 0.95
    private val radio = CRUCES / corte
    private val tabla: FloatArray
    private val radioEntero = ceil(radio).toInt() + 1

    private var buffer = FloatArray(4096 * canales)
    private var largo = 0
    private var inicioBuffer = 0L
    private var posicion = 0.0
    private var entrados = 0L
    private var producidos = 0L

    init {
        val n = (radio * RESOLUCION).toInt() + 2
        tabla = FloatArray(n) { i ->
            val d = i.toDouble() / RESOLUCION
            if (d >= radio) 0f else {
                val x = corte * d
                val sinc = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)
                val ventana = 0.5 * (1 + cos(PI * d / radio))
                (corte * sinc * ventana).toFloat()
            }
        }
    }

    private fun kernel(d: Double): Float {
        val x = abs(d) * RESOLUCION
        val i = x.toInt()
        if (i + 1 >= tabla.size) return 0f
        val f = (x - i).toFloat()
        return tabla[i] * (1 - f) + tabla[i + 1] * f
    }

    /** Mete frames y entrega los que ya se pueden calcular. */
    fun procesar(datos: FloatArray, numFrames: Int, entregar: (FloatArray, Int) -> Unit) {
        anadir(datos, numFrames)
        entrados += numFrames
        producir(false, entregar)
    }

    /** Saca lo que queda al final. */
    fun vaciar(entregar: (FloatArray, Int) -> Unit) {
        anadir(FloatArray((radioEntero + 2) * canales), radioEntero + 2)
        producir(true, entregar)
    }

    private fun anadir(datos: FloatArray, numFrames: Int) {
        val necesario = (largo + numFrames) * canales
        if (necesario > buffer.size) buffer = buffer.copyOf(maxOf(necesario, buffer.size * 2))
        System.arraycopy(datos, 0, buffer, largo * canales, numFrames * canales)
        largo += numFrames
    }

    private fun producir(final: Boolean, entregar: (FloatArray, Int) -> Unit) {
        val totalEsperado = if (final) (entrados * salida.toLong() + entrada - 1) / entrada else Long.MAX_VALUE
        val salidaBloque = FloatArray(1024 * canales)
        var n = 0
        while (producidos < totalEsperado) {
            val centro = floor(posicion).toLong()
            if (centro + radioEntero >= inicioBuffer + largo) break
            val desde = maxOf(centro - radioEntero + 1, inicioBuffer)
            val hasta = centro + radioEntero
            for (c in 0 until canales) salidaBloque[n * canales + c] = 0f
            var j = desde
            while (j <= hasta) {
                val w = kernel(posicion - j)
                if (w != 0f) {
                    val base = ((j - inicioBuffer) * canales).toInt()
                    for (c in 0 until canales) salidaBloque[n * canales + c] += w * buffer[base + c]
                }
                j++
            }
            n++
            producidos++
            posicion = producidos * paso
            if (n == 1024) {
                entregar(salidaBloque, n)
                n = 0
            }
        }
        if (n > 0) entregar(salidaBloque, n)

        // Descarta lo que ya no hará falta
        val primeroNecesario = floor(posicion).toLong() - radioEntero
        val descartar = (primeroNecesario - inicioBuffer).coerceIn(0L, largo.toLong()).toInt()
        if (descartar > 0) {
            System.arraycopy(buffer, descartar * canales, buffer, 0, (largo - descartar) * canales)
            largo -= descartar
            inicioBuffer += descartar
        }
    }

    companion object {
        private const val CRUCES = 16.0
        private const val RESOLUCION = 256

        private val FRECUENCIAS_AAC = intArrayOf(8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000)

        /** Frecuencia de salida: la misma si el AAC la admite; si no, la más cercana por arriba, con 48 kHz de máximo. */
        fun frecuenciaSalida(entrada: Int): Int = when {
            entrada in FRECUENCIAS_AAC -> entrada
            entrada > 48000 -> if (entrada % 44100 == 0) 44100 else 48000
            else -> FRECUENCIAS_AAC.first { it >= entrada }
        }
    }
}
