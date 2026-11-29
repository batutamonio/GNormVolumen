package io.github.batutamonio.gnormvolumen.motor

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Codifica muestras float a AAC-LC dentro de un .m4a, con el códec de Android. */
class CodificadorAac(
    private val frecuencia: Int,
    private val canales: Int,
    kbps: Int,
    archivo: File
) {
    private val codec: MediaCodec
    private val muxer = MediaMuxer(archivo.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val info = MediaCodec.BufferInfo()
    private var pista = -1
    private var muxerIniciado = false
    /** El códec ya ha devuelto el fin del audio (puede llegar mientras aún se envían datos). */
    private var finRecibido = false
    private var framesEnviados = 0L
    private var pendiente = ByteBuffer.allocate(65536).order(ByteOrder.nativeOrder())

    init {
        val formato = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, frecuencia, canales).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, kbps * 1000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536)
        }
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            codec.configure(formato, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        } catch (e: Exception) {
            codec.release()
            muxer.release()
            throw e
        }
    }

    /** Añade [frames] frames de [datos] (float intercalado). */
    fun escribir(datos: FloatArray, frames: Int) {
        val muestras = frames * canales
        if (pendiente.remaining() < muestras * 2) {
            val nuevo = ByteBuffer.allocate(pendiente.position() + muestras * 2 + 65536).order(ByteOrder.nativeOrder())
            pendiente.flip()
            nuevo.put(pendiente)
            pendiente = nuevo
        }
        for (i in 0 until muestras) {
            val v = (datos[i] * 32767f).coerceIn(-32768f, 32767f)
            pendiente.putShort(Math.round(v).toShort())
        }
        enviar(false)
    }

    /** Cierra el archivo. Devuelve los frames codificados. */
    fun terminar(): Long {
        enviar(true)
        try {
            if (muxerIniciado) muxer.stop()
        } finally {
            liberar()
        }
        return framesEnviados
    }

    /** Suelta el códec sin terminar el archivo (al cancelar o si algo falla). */
    fun liberar() {
        try { codec.stop() } catch (_: Exception) {}
        try { codec.release() } catch (_: Exception) {}
        try { muxer.release() } catch (_: Exception) {}
    }

    private fun enviar(final: Boolean) {
        pendiente.flip()
        val bytesFrame = 2 * canales
        var finEnviado = false
        var vueltas = 0
        while (pendiente.remaining() >= bytesFrame || (final && !finEnviado)) {
            val i = codec.dequeueInputBuffer(10_000)
            if (i >= 0) {
                val buf = codec.getInputBuffer(i)!!
                buf.clear()
                val cabe = minOf(buf.remaining(), pendiente.remaining()) / bytesFrame * bytesFrame
                val pts = framesEnviados * 1_000_000L / frecuencia
                if (cabe > 0) {
                    val limite = pendiente.limit()
                    pendiente.limit(pendiente.position() + cabe)
                    buf.put(pendiente)
                    pendiente.limit(limite)
                    framesEnviados += cabe / bytesFrame
                }
                val esFin = final && pendiente.remaining() < bytesFrame
                codec.queueInputBuffer(i, 0, cabe, pts, if (esFin) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                if (esFin) finEnviado = true
                vueltas = 0
            } else if (++vueltas > 3000) {
                throw IllegalStateException("El codificador AAC no acepta datos")
            }
            sacar(false)
        }
        pendiente.compact()
        if (final) sacar(true)
    }

    private fun sacar(hastaElFinal: Boolean) {
        var vueltas = 0
        while (!finRecibido) {
            val o = codec.dequeueOutputBuffer(info, if (hastaElFinal) 10_000 else 0)
            when {
                o == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!hastaElFinal) return
                    if (++vueltas > 3000) throw IllegalStateException("El codificador AAC no termina")
                }
                o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    pista = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerIniciado = true
                }
                o >= 0 -> {
                    val buf = codec.getOutputBuffer(o)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && muxerIniciado) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        muxer.writeSampleData(pista, buf, info)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        finRecibido = true
                        return
                    }
                    vueltas = 0
                }
            }
        }
    }
}
