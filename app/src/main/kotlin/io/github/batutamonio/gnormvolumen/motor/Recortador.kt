package io.github.batutamonio.gnormvolumen.motor

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import io.github.batutamonio.gnormvolumen.helpers.Escaner
import io.github.batutamonio.gnormvolumen.helpers.PREFIJO_CACHE
import io.github.batutamonio.gnormvolumen.helpers.SUFIJO_TEMPORAL
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Recorta un audio por delante y por detrás.
 * Los .m4a/.m4b/.mp4 con AAC se cortan copiando los bloques tal cual, sin recodificar; el corte
 * cae en el bloque más cercano (1024 muestras, unos 23 ms). El resto se decodifica y se
 * recodifica a AAC, con el corte exacto a la muestra.
 * Las etiquetas, la carátula y la marca de GNormVolumen se conservan. El original solo se
 * borra con la copia ya escrita y comprobada.
 */
class Recortador(private val context: Context, private val escaner: Escaner, private val kbps: Int) {
    private val resolver = context.contentResolver

    /** Tamaño y fecha de modificación del archivo, para saber si ha cambiado. Null si ya no está. */
    fun huella(documentoId: String): Pair<Long, Long>? = try {
        resolver.query(escaner.uriDe(documentoId), arrayOf(Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
            if (c.moveToFirst()) (if (c.isNull(0)) -1L else c.getLong(0)) to (if (c.isNull(1)) -1L else c.getLong(1)) else null
        }
    } catch (e: Exception) {
        null
    }

    /** ¿Se puede cortar sin recodificar? */
    fun sinPerdida(documentoId: String, nombre: String): Boolean {
        val ext = nombre.substringAfterLast('.', "").lowercase()
        if (ext !in EXTENSIONES_SIN_PERDIDA) return false
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, escaner.uriDe(documentoId), null)
            val pista = pistaDeAudio(extractor) ?: return false
            extractor.getTrackFormat(pista).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC
        } catch (e: Exception) {
            false
        } finally {
            extractor.release()
        }
    }

    /**
     * Deja solo el tramo de [inicioMs] a [finMs]. [huellaAlAbrir] es la de [huella] al abrir la
     * pantalla. Devuelve el nombre final del archivo.
     */
    fun recortar(
        documentoId: String,
        carpetaId: String,
        nombre: String,
        huellaAlAbrir: Pair<Long, Long>,
        inicioMs: Long,
        finMs: Long,
        progreso: (Double) -> Unit
    ): String {
        val uri = escaner.uriDe(documentoId)
        val ahora = huella(documentoId) ?: throw IOException("El archivo ya no está en la carpeta")
        if (ahora != huellaAlAbrir) throw IOException("El archivo ha cambiado desde que lo abriste. Vuelve a abrirlo.")
        comprobarEspacio(ahora.first, finMs - inicioMs)

        val etiquetas = EtiquetasMp4.leer(context, uri)
        val marca = EtiquetasMp4.leerMarca(context, uri)
        val cache = File(context.cacheDir, PREFIJO_CACHE + UUID.randomUUID() + ".m4a")
        var temporal: Uri? = null
        var originalBorrado = false
        try {
            val copiar = sinPerdida(documentoId, nombre)
            val duracionUs = if (copiar) copiarTramo(uri, cache, inicioMs * 1000, finMs * 1000, progreso)
            else recodificar(uri, cache, inicioMs, finMs, progreso)
            comprobarDuracion(cache, duracionUs)

            val nombreFinal = if (copiar) nombre else nombre.substringBeforeLast('.') + ".m4a"
            if (!nombre.equals(nombreFinal, ignoreCase = true) && existeEnCarpeta(carpetaId, nombreFinal)) {
                throw IOException("En la carpeta ya existe «$nombreFinal».")
            }
            temporal = DocumentsContract.createDocument(resolver, escaner.uriDe(carpetaId), "application/octet-stream", nombreFinal + SUFIJO_TEMPORAL)
                ?: throw IOException("No se puede crear el archivo nuevo en la carpeta")
            val bytes = resolver.openOutputStream(temporal, "w")?.use { EtiquetasMp4.copiarConEtiquetas(cache, it, etiquetas, marca) }
                ?: throw IOException("No se puede escribir en la carpeta")
            val escrito = tamanoDe(temporal)
            if (escrito != null && escrito != bytes) throw IOException("La copia en la carpeta está incompleta")
            cache.delete()

            if (!DocumentsContract.deleteDocument(resolver, uri)) throw IOException("No se puede borrar el original")
            originalBorrado = true
            val renombrado = try {
                DocumentsContract.renameDocument(resolver, temporal, nombreFinal)
            } catch (e: Exception) {
                null
            }
            temporal = null
            if (renombrado == null) {
                throw OriginalSustituido("El recorte quedó como «$nombreFinal$SUFIJO_TEMPORAL». Se recuperará al volver a abrir la carpeta.")
            }
            return nombreDe(renombrado) ?: nombreFinal
        } catch (e: Exception) {
            if (e !is SinEspacio && esFaltaDeEspacio(e)) throw SinEspacio("No queda espacio")
            throw e
        } finally {
            cache.delete()
            val t = temporal
            if (t != null && !originalBorrado) {
                try { DocumentsContract.deleteDocument(resolver, t) } catch (_: Exception) {}
            }
        }
    }

    /** Copia los bloques AAC del tramo sin recodificar. Devuelve la duración resultante en µs. */
    private fun copiarTramo(uri: Uri, destino: File, inicioUs: Long, finUs: Long, progreso: (Double) -> Unit): Long {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var iniciado = false
        try {
            extractor.setDataSource(context, uri, null)
            val pista = pistaDeAudio(extractor) ?: throw NoCompatible("No tiene pista de audio")
            extractor.selectTrack(pista)
            val formato = extractor.getTrackFormat(pista)
            val frecuencia = formato.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val bloqueUs = 1024L * 1_000_000L / frecuencia
            val mitad = bloqueUs / 2
            val tamano = if (formato.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) formato.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
            val buf = ByteBuffer.allocate(max(tamano, 256 * 1024))
            val info = MediaCodec.BufferInfo()

            val m = MediaMuxer(destino.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            val salida = m.addTrack(formato)
            m.start()
            iniciado = true

            extractor.seekTo(inicioUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var t0 = -1L
            var ultimo = 0L
            var bloques = 0
            while (true) {
                buf.clear()
                val n = extractor.readSampleData(buf, 0)
                if (n < 0) break
                val t = extractor.sampleTime
                // Cada bloque entra si su centro cae dentro del tramo
                if (t + mitad >= finUs) break
                if (t + mitad >= inicioUs) {
                    if (t0 < 0) t0 = t
                    val clave = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    info.set(0, n, t - t0, clave)
                    m.writeSampleData(salida, buf, info)
                    ultimo = t - t0
                    bloques++
                    if (bloques % 200 == 0) progreso(((t - inicioUs).toDouble() / (finUs - inicioUs)).coerceIn(0.0, 1.0))
                }
                extractor.advance()
            }
            if (bloques == 0) throw Danado("El tramo elegido no tiene audio")
            m.stop()
            iniciado = false
            progreso(1.0)
            return ultimo + bloqueUs
        } finally {
            if (iniciado) try { muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            extractor.release()
        }
    }

    /** Decodifica, se queda con el tramo exacto y lo codifica a AAC. Devuelve la duración en µs. */
    private fun recodificar(uri: Uri, destino: File, inicioMs: Long, finMs: Long, progreso: (Double) -> Unit): Long {
        var frecuencia = 0
        var canales = 0
        var codificador: CodificadorAac? = null
        var posicion = 0L
        var desde = 0L
        var hasta = 0L
        var escritos = 0L
        var tramo = FloatArray(0)
        fun pasado() = hasta > 0 && posicion >= hasta
        try {
            try {
                FuenteAudio(context, uri).leer({ pasado() }, progreso, { f, c ->
                    frecuencia = f
                    canales = c
                    desde = inicioMs * f / 1000
                    hasta = finMs * f / 1000
                    codificador = CodificadorAac(f, c, kbps, destino)
                }) { d, n ->
                    val a = max(posicion, desde)
                    val b = min(posicion + n, hasta)
                    if (b > a) {
                        val frames = (b - a).toInt()
                        val desplazamiento = ((a - posicion) * canales).toInt()
                        if (desplazamiento == 0) {
                            codificador!!.escribir(d, frames)
                        } else {
                            if (tramo.size < frames * canales) tramo = FloatArray(frames * canales)
                            System.arraycopy(d, desplazamiento, tramo, 0, frames * canales)
                            codificador!!.escribir(tramo, frames)
                        }
                        escritos += frames
                    }
                    posicion += n
                }
            } catch (e: Cancelado) {
                // Se para de leer en cuanto se pasa del final del tramo
                if (!pasado()) throw e
            }
            val c = codificador ?: throw Danado("No contiene audio")
            if (escritos == 0L) throw Danado("El tramo elegido no tiene audio")
            c.terminar()
            progreso(1.0)
            return escritos * 1_000_000L / frecuencia
        } catch (e: Exception) {
            codificador?.liberar()
            throw e
        }
    }

    private fun comprobarEspacio(tamanoOriginal: Long, duracionMs: Long) {
        val salida = max(tamanoOriginal, duracionMs / 1000 * kbps * 125)
        val necesario = salida * 2 + 25L * 1024 * 1024
        val libre = StatFs(context.cacheDir.path).availableBytes
        if (libre < necesario) throw SinEspacio("Hacen falta unos ${necesario / 1_048_576} MB y quedan ${libre / 1_048_576} MB")
    }

    private fun comprobarDuracion(archivo: File, esperadoUs: Long) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(archivo.absolutePath)
            if (extractor.trackCount < 1) throw Danado("La copia no tiene audio")
            val formato = extractor.getTrackFormat(0)
            val duracion = if (formato.containsKey(MediaFormat.KEY_DURATION)) formato.getLong(MediaFormat.KEY_DURATION) else -1L
            val tolerancia = max(500_000L, esperadoUs / 100)
            if (duracion < 0 || abs(duracion - esperadoUs) > tolerancia) throw Danado("La copia no dura lo esperado")
        } catch (e: Danado) {
            throw e
        } catch (e: Exception) {
            throw Danado("La copia no se puede leer", e)
        } finally {
            extractor.release()
        }
    }

    private fun pistaDeAudio(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return null
    }

    private fun tamanoDe(uri: Uri): Long? = try {
        resolver.query(uri, arrayOf(Document.COLUMN_SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    } catch (e: Exception) {
        null
    }

    private fun nombreDe(uri: Uri): String? = try {
        resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    private fun existeEnCarpeta(carpetaId: String, nombre: String): Boolean =
        try {
            escaner.hijos(carpetaId).any { it.nombre.equals(nombre, ignoreCase = true) }
        } catch (e: Exception) {
            false
        }

    private fun esFaltaDeEspacio(e: Throwable): Boolean {
        var t: Throwable? = e
        while (t != null) {
            val m = t.message ?: ""
            if (m.contains("ENOSPC") || m.contains("No space", ignoreCase = true)) return true
            t = t.cause
        }
        return false
    }

    companion object {
        private val EXTENSIONES_SIN_PERDIDA = setOf("m4a", "m4b", "mp4")
    }
}
