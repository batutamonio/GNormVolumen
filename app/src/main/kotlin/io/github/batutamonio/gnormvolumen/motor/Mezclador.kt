package io.github.batutamonio.gnormvolumen.motor

/**
 * Pasa audio de más de 2 canales a estéreo con los coeficientes habituales (ITU):
 * centro y traseros a -3 dB, y el canal de graves (LFE) se descarta.
 * Orden de canales de Android: FL, FR, FC, LFE, BL, BR, …
 */
object Mezclador {
    private const val MENOS_3DB = 0.70710677f

    fun aEstereo(datos: FloatArray, numFrames: Int, canales: Int, salida: FloatArray) {
        for (f in 0 until numFrames) {
            val i = f * canales
            var l = datos[i]
            var r = datos[i + 1]
            for (c in 2 until canales) {
                val v = datos[i + c] * MENOS_3DB
                when {
                    c == 2 -> { l += v; r += v }   // centro
                    c == 3 && canales >= 6 -> {}  // graves
                    c % 2 == 0 -> l += v
                    else -> r += v
                }
            }
            salida[f * 2] = l
            salida[f * 2 + 1] = r
        }
    }
}
