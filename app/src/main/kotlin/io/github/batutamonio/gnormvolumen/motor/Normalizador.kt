package io.github.batutamonio.gnormvolumen.motor

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import io.github.batutamonio.gnormvolumen.helpers.DURACION_MINIMA_MS
import io.github.batutamonio.gnormvolumen.helpers.Escaner
import io.github.batutamonio.gnormvolumen.helpers.MARGEN_YA_NORMALIZADO
import io.github.batutamonio.gnormvolumen.helpers.PREFIJO_CACHE
import io.github.batutamonio.gnormvolumen.helpers.SUFIJO_TEMPORAL
import io.github.batutamonio.gnormvolumen.models.Estado
import io.github.batutamonio.gnormvolumen.models.Resultado
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

/** Ajustes de una ejecución. */
data class Receta(val objetivo: Double, val techo: Double, val kbps: Int, val subidaMaxima: Double)

enum class Fase { MIDIENDO, CODIFICANDO, COMPROBANDO, SUSTITUYENDO }

/**
 * Normaliza un audio: mide su sonoridad, lo recodifica a AAC con la ganancia necesaria
 * (limitando picos si hace falta), comprueba la copia, le pone las etiquetas y la marca,
 * y solo entonces sustituye al original.
 */
class Normalizador(private val context: Context, private val escaner: Escaner, private val receta: Receta) {
    private val resolver = context.contentResolver

    fun procesar(r: Resultado, cancelado: () -> Boolean, aviso: (Fase, Double) -> Unit) {
        val uri = escaner.uriDe(r.documentoId)
        val fuente = FuenteAudio(context, uri)
        comprobarEspacio(fuente.duracionDeclaradaUs(), r.tamano)

        // 1. Medir
        var medidor: MedidorSonoridad? = null
        var frecuencia = 0
        var canales = 0
        aviso(Fase.MIDIENDO, 0.0)
        fuente.leer(cancelado, { aviso(Fase.MIDIENDO, it) }, { f, c ->
            frecuencia = f
            canales = c
            medidor = MedidorSonoridad(c, f)
        }) { d, n -> medidor!!.anadir(d, n) }
        val m = medidor ?: throw Danado("No contiene audio")
        m.terminar()
        val framesOriginales = m.frames
        r.duracionMs = framesOriginales * 1000 / frecuencia
        val sonoridad = m.sonoridad()
        r.lufsAntes = sonoridad
        r.picoAntes = m.picoReal()
        if (r.duracionMs < DURACION_MINIMA_MS || sonoridad == null) {
            r.estado = Estado.CORTO.name
            return
        }
        if (abs(sonoridad - receta.objetivo) <= MARGEN_YA_NORMALIZADO && m.picoReal() <= receta.techo + 0.05) {
            r.estado = Estado.YA_A_OBJETIVO.name
            return
        }
        var ganancia = receta.objetivo - sonoridad
        if (ganancia > receta.subidaMaxima) {
            ganancia = receta.subidaMaxima
            r.topeSubida = true
        }
        val lineal = 10.0.pow(ganancia / 20.0).toFloat()
        val limitador = if (m.picoReal() + ganancia > receta.techo) Limitador(canales, frecuencia, 10.0.pow(receta.techo / 20.0).toFloat()) else null

        // 2. Codificar
        val cache = File(context.cacheDir, PREFIJO_CACHE + r.uuid + ".m4a")
        var temporal: Uri? = null
        var originalBorrado = false
        try {
            val despues = MedidorSonoridad(canales, frecuencia)
            val codificador = CodificadorAac(frecuencia, canales, receta.kbps, cache)
            var escritos = 0L
            var conGanancia = FloatArray(8192)
            var limitado = FloatArray(8192)
            fun escribir(d: FloatArray, n: Int) {
                if (n <= 0) return
                despues.anadir(d, n)
                codificador.escribir(d, n)
                escritos += n
            }
            try {
                aviso(Fase.CODIFICANDO, 0.0)
                fuente.leer(cancelado, { aviso(Fase.CODIFICANDO, it) }, { f, c ->
                    if (f != frecuencia || c != canales) throw Danado("El archivo cambia al leerlo dos veces")
                }) { d, n ->
                    val muestras = n * canales
                    if (conGanancia.size < muestras) conGanancia = FloatArray(muestras)
                    for (i in 0 until muestras) conGanancia[i] = d[i] * lineal
                    if (limitador != null) {
                        val necesario = max(n, limitador.retardo + 1) * canales
                        if (limitado.size < necesario) limitado = FloatArray(necesario)
                        escribir(limitado, limitador.procesar(conGanancia, n, limitado))
                    } else {
                        escribir(conGanancia, n)
                    }
                }
                if (limitador != null) {
                    val necesario = (limitador.retardo + 1) * canales
                    if (limitado.size < necesario) limitado = FloatArray(necesario)
                    escribir(limitado, limitador.vaciar(limitado))
                }
                codificador.terminar()
            } catch (e: Exception) {
                codificador.liberar()
                throw e
            }
            despues.terminar()
            r.ganancia = ganancia
            r.limitado = (limitador?.actuaciones ?: 0L) > 0L
            r.lufsDespues = despues.sonoridad()
            r.picoDespues = despues.picoReal()

            // 3. Comprobar la copia
            aviso(Fase.COMPROBANDO, 0.0)
            if (escritos != framesOriginales) throw Danado("La segunda lectura no coincide con la primera")
            comprobarDuracion(cache, escritos * 1_000_000L / frecuencia)
            if (cancelado()) throw Cancelado()

            // 4. Escribir junto al original con etiquetas y marca
            aviso(Fase.SUSTITUYENDO, 0.0)
            val etiquetas = EtiquetasMp4.leer(context, uri)
            val marca = String.format(
                Locale.ROOT, "GNormVolumen %.1f LUFS %.1f dBTP AAC %d kbps; ganancia %.1f dB",
                receta.objetivo, receta.techo, receta.kbps, ganancia
            )
            val carpeta = escaner.uriDe(r.carpetaId)
            temporal = DocumentsContract.createDocument(resolver, carpeta, "application/octet-stream", r.nombreFinal + SUFIJO_TEMPORAL)
                ?: throw IOException("No se puede crear el archivo nuevo en la carpeta")
            val bytes = resolver.openOutputStream(temporal, "w")?.use { EtiquetasMp4.copiarConEtiquetas(cache, it, etiquetas, marca) }
                ?: throw IOException("No se puede escribir en la carpeta")
            val tamanoEscrito = tamanoDe(temporal)
            if (tamanoEscrito != null && tamanoEscrito != bytes) throw IOException("La copia en la carpeta está incompleta")
            cache.delete()

            // 5. Sustituir: el original solo se borra con la copia ya escrita y comprobada
            val mismoNombre = r.nombre.equals(r.nombreFinal, ignoreCase = true)
            if (!mismoNombre && existeEnCarpeta(r.carpetaId, r.nombreFinal)) {
                r.estado = Estado.NOMBRE_REPETIDO.name
                r.detalle = r.nombreFinal
                return
            }
            if (!DocumentsContract.deleteDocument(resolver, uri)) throw IOException("No se puede borrar el original")
            originalBorrado = true
            val renombrado = try {
                DocumentsContract.renameDocument(resolver, temporal, r.nombreFinal)
            } catch (e: Exception) {
                null
            }
            if (renombrado == null) {
                r.estado = Estado.ERROR.name
                r.detalle = "Quedó como «${r.nombreFinal}$SUFIJO_TEMPORAL». Se recuperará al volver a elegir la carpeta."
                temporal = null
                return
            }
            r.nombreFinal = nombreDe(renombrado) ?: r.nombreFinal
            temporal = null
            r.estado = Estado.NORMALIZADO.name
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

    private fun comprobarEspacio(duracionUs: Long, tamanoOriginal: Long) {
        val salida = if (duracionUs > 0) (duracionUs / 1e6 * receta.kbps * 1000 / 8 * 1.1).toLong() else tamanoOriginal
        val necesario = salida * 2 + 5L * 1024 * 1024 + 20L * 1024 * 1024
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
            if (duracion < 0 || abs(duracion - esperadoUs) > tolerancia) throw Danado("La copia no dura lo mismo que el original")
        } catch (e: Danado) {
            throw e
        } catch (e: Exception) {
            throw Danado("La copia no se puede leer", e)
        } finally {
            extractor.release()
        }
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
}
