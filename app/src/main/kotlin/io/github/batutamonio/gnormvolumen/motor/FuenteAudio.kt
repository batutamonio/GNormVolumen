package io.github.batutamonio.gnormvolumen.motor

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Lee un archivo de audio con los códecs de Android y lo entrega en bloques de muestras
 * float intercaladas, ya en mono o estéreo y a una frecuencia que el AAC admite.
 */
class FuenteAudio(private val context: Context, private val uri: Uri) {

    /** Duración que declara el archivo, en microsegundos (0 si no la declara). */
    fun duracionDeclaradaUs(): Long {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val pista = pistaDeAudio(extractor) ?: return 0
            val formato = extractor.getTrackFormat(pista)
            return if (formato.containsKey(MediaFormat.KEY_DURATION)) formato.getLong(MediaFormat.KEY_DURATION) else 0
        } catch (e: Exception) {
            return 0
        } finally {
            extractor.release()
        }
    }

    /**
     * Decodifica todo el archivo. Llama a [preparar] con la frecuencia y los canales de salida
     * antes del primer bloque, y a [consumir] con cada bloque. [progreso] recibe de 0 a 1.
     */
    fun leer(
        cancelado: () -> Boolean,
        progreso: (Double) -> Unit,
        preparar: (frecuencia: Int, canales: Int) -> Unit,
        consumir: (datos: FloatArray, frames: Int) -> Unit
    ) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            try {
                extractor.setDataSource(context, uri, null)
            } catch (e: Exception) {
                throw NoCompatible("Android no sabe abrir este archivo")
            }
            val pista = pistaDeAudio(extractor) ?: throw NoCompatible("No tiene pista de audio")
            extractor.selectTrack(pista)
            val formato = extractor.getTrackFormat(pista)
            val mime = formato.getString(MediaFormat.KEY_MIME) ?: throw NoCompatible("Formato desconocido")
            val duracionUs = if (formato.containsKey(MediaFormat.KEY_DURATION)) formato.getLong(MediaFormat.KEY_DURATION) else 0L

            codec = try {
                MediaCodec.createDecoderByType(mime).also { it.configure(formato, null, null, 0) }
            } catch (e: Exception) {
                throw NoCompatible("No hay decodificador para $mime")
            }
            codec.start()

            val info = MediaCodec.BufferInfo()
            var entradaTerminada = false
            var salidaTerminada = false
            var preparado = false
            var canalesOrigen = 0
            var frecuenciaOrigen = 0
            var codificacion = AudioFormat.ENCODING_PCM_16BIT
            var canalesSalida = 0
            var remuestreador: Remuestreador? = null
            var muestras = FloatArray(8192)
            var mezcla = FloatArray(8192)
            var vueltasSinNada = 0

            fun leerFormato(f: MediaFormat) {
                canalesOrigen = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                frecuenciaOrigen = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                codificacion = if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) f.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
            }

            while (!salidaTerminada) {
                if (cancelado()) throw Cancelado()
                var algo = false
                if (!entradaTerminada) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val tam = extractor.readSampleData(buf, 0)
                        if (tam < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            entradaTerminada = true
                        } else {
                            codec.queueInputBuffer(i, 0, tam, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                        algo = true
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        leerFormato(codec.outputFormat)
                        algo = true
                    }
                    o >= 0 -> {
                        algo = true
                        if (info.size > 0) {
                            if (canalesOrigen == 0) leerFormato(codec.getOutputFormat(o))
                            if (!preparado) {
                                if (canalesOrigen < 1) throw Danado("Sin canales de audio")
                                canalesSalida = if (canalesOrigen > 2) 2 else canalesOrigen
                                val fsSalida = Remuestreador.frecuenciaSalida(frecuenciaOrigen)
                                if (fsSalida != frecuenciaOrigen) remuestreador = Remuestreador(canalesSalida, frecuenciaOrigen, fsSalida)
                                preparar(fsSalida, canalesSalida)
                                preparado = true
                            }
                            val buf = codec.getOutputBuffer(o)!!
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val n = aFloat(buf.slice().order(ByteOrder.nativeOrder()), codificacion, muestras).let {
                                if (it.second !== muestras) muestras = it.second
                                it.first
                            }
                            val frames = n / canalesOrigen
                            var datos = muestras
                            if (canalesOrigen > 2) {
                                if (mezcla.size < frames * 2) mezcla = FloatArray(frames * 2)
                                Mezclador.aEstereo(muestras, frames, canalesOrigen, mezcla)
                                datos = mezcla
                            }
                            val r = remuestreador
                            if (r != null) r.procesar(datos, frames, consumir) else consumir(datos, frames)
                            if (duracionUs > 0) progreso((info.presentationTimeUs.toDouble() / duracionUs).coerceIn(0.0, 1.0))
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) salidaTerminada = true
                    }
                }
                vueltasSinNada = if (algo) 0 else vueltasSinNada + 1
                if (vueltasSinNada > 3000) throw Danado("El decodificador se ha quedado parado")
            }
            if (!preparado) throw Danado("No contiene audio")
            remuestreador?.vaciar(consumir)
        } catch (e: Cancelado) {
            throw e
        } catch (e: NoCompatible) {
            throw e
        } catch (e: Danado) {
            throw e
        } catch (e: Exception) {
            throw Danado(e.message ?: e.javaClass.simpleName, e)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            extractor.release()
        }
    }

    /** Convierte el PCM de [buf] a float en [destino] (lo agranda si hace falta). Devuelve cuántas muestras. */
    private fun aFloat(buf: ByteBuffer, codificacion: Int, destino: FloatArray): Pair<Int, FloatArray> {
        val bytes = buf.remaining()
        val n = when (codificacion) {
            AudioFormat.ENCODING_PCM_FLOAT -> bytes / 4
            AudioFormat.ENCODING_PCM_8BIT -> bytes
            PCM_24 -> bytes / 3
            PCM_32 -> bytes / 4
            else -> bytes / 2
        }
        val d = if (destino.size >= n) destino else FloatArray(n)
        when (codificacion) {
            AudioFormat.ENCODING_PCM_FLOAT -> buf.asFloatBuffer().get(d, 0, n)
            AudioFormat.ENCODING_PCM_8BIT -> for (i in 0 until n) d[i] = ((buf.get().toInt() and 0xFF) - 128) / 128f
            PCM_24 -> for (i in 0 until n) {
                val b0 = buf.get().toInt() and 0xFF
                val b1 = buf.get().toInt() and 0xFF
                val b2 = buf.get().toInt()
                d[i] = ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
            }
            PCM_32 -> {
                val ib = buf.asIntBuffer()
                for (i in 0 until n) d[i] = ib.get() / 2147483648f
            }
            else -> {
                val sb = buf.asShortBuffer()
                for (i in 0 until n) d[i] = sb.get() / 32768f
            }
        }
        return n to d
    }

    private fun pistaDeAudio(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return null
    }

    companion object {
        // AudioFormat.ENCODING_PCM_24BIT_PACKED y ENCODING_PCM_32BIT (Android 12+)
        private const val PCM_24 = 21
        private const val PCM_32 = 22
    }
}
