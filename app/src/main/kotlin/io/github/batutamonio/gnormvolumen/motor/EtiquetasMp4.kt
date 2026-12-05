package io.github.batutamonio.gnormvolumen.motor

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import io.github.batutamonio.gnormvolumen.helpers.NOMBRE_MARCA
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Etiquetas que se copian del original al .m4a nuevo. */
data class Etiquetas(
    val titulo: String? = null,
    val artista: String? = null,
    val album: String? = null,
    val artistaAlbum: String? = null,
    val compositor: String? = null,
    val genero: String? = null,
    val anio: String? = null,
    val pista: Int? = null,
    val totalPistas: Int? = null,
    val disco: Int? = null,
    val totalDiscos: Int? = null,
    val caratula: ByteArray? = null
)

/**
 * Lee y escribe las etiquetas de un MP4/M4A (átomos moov › udta › meta › ilst), que Android
 * no copia al recodificar. También guarda y detecta la marca de GNormVolumen, un átomo
 * «----» con el nombre [NOMBRE_MARCA].
 */
object EtiquetasMp4 {

    /** Etiquetas del archivo original, sea del formato que sea. */
    fun leer(context: Context, uri: Uri): Etiquetas {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, uri)
            fun t(clave: Int) = r.extractMetadata(clave)?.trim()?.takeIf { it.isNotEmpty() }
            val (pista, totalPistas) = parNumeros(t(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER))
            val (disco, totalDiscos) = parNumeros(t(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER))
            val anio = t(MediaMetadataRetriever.METADATA_KEY_YEAR)
                ?: t(MediaMetadataRetriever.METADATA_KEY_DATE)?.take(4)?.takeIf { it.all(Char::isDigit) }
            Etiquetas(
                titulo = t(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artista = t(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = t(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                artistaAlbum = t(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                compositor = t(MediaMetadataRetriever.METADATA_KEY_COMPOSER),
                genero = t(MediaMetadataRetriever.METADATA_KEY_GENRE),
                anio = anio,
                pista = pista,
                totalPistas = totalPistas,
                disco = disco,
                totalDiscos = totalDiscos,
                caratula = r.embeddedPicture
            )
        } catch (e: Exception) {
            Etiquetas()
        } finally {
            try { r.release() } catch (_: Exception) {}
        }
    }

    private fun parNumeros(texto: String?): Pair<Int?, Int?> {
        if (texto == null) return null to null
        val partes = texto.split('/')
        return partes[0].trim().toIntOrNull() to partes.getOrNull(1)?.trim()?.toIntOrNull()
    }

    /** ¿Lleva la marca de GNormVolumen? Solo mira el átomo moov. */
    fun tieneMarca(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).channel.use { canal ->
                    val moov = leerMoov(canal) ?: return false
                    contiene(moov, NOMBRE_MARCA.toByteArray(Charsets.ISO_8859_1))
                }
            } ?: false
        } catch (e: Exception) {
            false
        }
    }

    private fun leerMoov(canal: FileChannel): ByteArray? {
        val tamano = canal.size()
        var pos = 0L
        val cabecera = ByteBuffer.allocate(16)
        while (pos + 8 <= tamano) {
            cabecera.clear()
            canal.read(cabecera, pos)
            cabecera.flip()
            if (cabecera.remaining() < 8) return null
            var largo = cabecera.int.toLong() and 0xFFFFFFFFL
            val tipo = String(ByteArray(4).also { cabecera.get(it) }, Charsets.ISO_8859_1)
            var cab = 8
            if (largo == 1L) {
                if (cabecera.remaining() < 8) return null
                largo = cabecera.long
                cab = 16
            } else if (largo == 0L) {
                largo = tamano - pos
            }
            if (largo < cab) return null
            if (tipo == "moov") {
                if (largo > MAX_MOOV) return null
                val datos = ByteBuffer.allocate(largo.toInt())
                canal.read(datos, pos)
                return datos.array()
            }
            pos += largo
        }
        return null
    }

    private fun contiene(datos: ByteArray, patron: ByteArray): Boolean = posicion(datos, patron, 0) >= 0

    private fun posicion(datos: ByteArray, patron: ByteArray, desde: Int): Int {
        outer@ for (i in desde..datos.size - patron.size) {
            for (j in patron.indices) if (datos[i + j] != patron[j]) continue@outer
            return i
        }
        return -1
    }

    /** Texto de la marca de GNormVolumen, o null si no la lleva. */
    fun leerMarca(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).channel.use { canal ->
                    leerMoov(canal)?.let { marcaDe(it) }
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Busca la marca dentro de un átomo moov ya leído. */
    internal fun marcaDe(moov: ByteArray): String? {
        val nombre = NOMBRE_MARCA.toByteArray(Charsets.ISO_8859_1)
        val i = posicion(moov, nombre, 0)
        if (i < 0) return null
        // Tras la caja «name» viene la caja «data»: tamaño, «data», tipo (4), idioma (4) y el texto
        val d = posicion(moov, "data".toByteArray(Charsets.ISO_8859_1), i + nombre.size)
        if (d < 4) return null
        val largo = leerInt(moov, d - 4)
        val inicio = d + 12
        val fin = d - 4 + largo
        return if (largo < 16 || fin > moov.size || fin < inicio) null else String(moov, inicio, fin - inicio, Charsets.UTF_8)
    }

    /**
     * Copia [origen] (el .m4a que acaba de escribir el codificador) en [destino], con las
     * [etiquetas] y la [marca] (si la hay) añadidas al átomo moov. Devuelve los bytes escritos.
     */
    fun copiarConEtiquetas(origen: File, destino: OutputStream, etiquetas: Etiquetas, marca: String?): Long {
        RandomAccessFile(origen, "r").use { raf ->
            val canal = raf.channel
            val cajas = cajasPrincipales(canal)
            val moov = cajas.firstOrNull { it.tipo == "moov" } ?: throw Danado("El archivo nuevo no tiene átomo moov")
            val mdat = cajas.firstOrNull { it.tipo == "mdat" }
            if (moov.largo > MAX_MOOV) throw Danado("Átomo moov demasiado grande")
            val viejo = ByteBuffer.allocate(moov.largo.toInt())
            canal.read(viejo, moov.inicio)
            val nuevo = moovConEtiquetas(viejo.array(), etiquetas, marca)
            val delta = (nuevo.size - moov.largo)
            if (mdat != null && moov.inicio < mdat.inicio && delta != 0L) desplazarOffsets(nuevo, delta)

            var escritos = 0L
            val bloque = ByteArray(256 * 1024)
            for (c in cajas) {
                if (c === moov) {
                    destino.write(nuevo)
                    escritos += nuevo.size
                } else {
                    raf.seek(c.inicio)
                    var quedan = c.largo
                    while (quedan > 0) {
                        val n = raf.read(bloque, 0, minOf(bloque.size.toLong(), quedan).toInt())
                        if (n <= 0) throw Danado("Fin de archivo inesperado")
                        destino.write(bloque, 0, n)
                        quedan -= n
                        escritos += n
                    }
                }
            }
            destino.flush()
            return escritos
        }
    }

    private class Caja(val tipo: String, val inicio: Long, val largo: Long)

    private fun cajasPrincipales(canal: FileChannel): List<Caja> {
        val lista = ArrayList<Caja>()
        val tamano = canal.size()
        var pos = 0L
        val cab = ByteBuffer.allocate(16)
        while (pos + 8 <= tamano) {
            cab.clear()
            canal.read(cab, pos)
            cab.flip()
            var largo = cab.int.toLong() and 0xFFFFFFFFL
            val tipo = String(ByteArray(4).also { cab.get(it) }, Charsets.ISO_8859_1)
            if (largo == 1L) largo = cab.long else if (largo == 0L) largo = tamano - pos
            if (largo < 8 || pos + largo > tamano) throw Danado("Estructura MP4 incorrecta")
            lista.add(Caja(tipo, pos, largo))
            pos += largo
        }
        return lista
    }

    /** moov sin su udta anterior y con uno nuevo al final. */
    private fun moovConEtiquetas(moov: ByteArray, e: Etiquetas, marca: String?): ByteArray {
        val salida = ByteArrayOutputStream(moov.size + 1024)
        var pos = 8
        while (pos + 8 <= moov.size) {
            val largo = leerInt(moov, pos).toLong() and 0xFFFFFFFFL
            val tipo = String(moov, pos + 4, 4, Charsets.ISO_8859_1)
            if (largo < 8 || pos + largo > moov.size) break
            if (tipo != "udta") salida.write(moov, pos, largo.toInt())
            pos += largo.toInt()
        }
        salida.write(udta(e, marca))
        val cuerpo = salida.toByteArray()
        return caja("moov", cuerpo)
    }

    private fun udta(e: Etiquetas, marca: String?): ByteArray {
        val ilst = ByteArrayOutputStream()
        fun texto(tipo: String, valor: String?) {
            if (valor != null) ilst.write(caja(tipo, dato(1, valor.toByteArray(Charsets.UTF_8))))
        }
        texto("©nam", e.titulo)
        texto("©ART", e.artista)
        texto("©alb", e.album)
        texto("aART", e.artistaAlbum)
        texto("©wrt", e.compositor)
        texto("©gen", e.genero)
        texto("©day", e.anio)
        if (e.pista != null) ilst.write(caja("trkn", dato(0, par(e.pista, e.totalPistas ?: 0, true))))
        if (e.disco != null) ilst.write(caja("disk", dato(0, par(e.disco, e.totalDiscos ?: 0, false))))
        e.caratula?.let { img ->
            val png = img.size > 4 && img[0] == 0x89.toByte() && img[1] == 'P'.code.toByte()
            ilst.write(caja("covr", dato(if (png) 14 else 13, img)))
        }
        // Marca de GNormVolumen
        if (marca != null) {
            val libre = ByteArrayOutputStream()
            libre.write(caja("mean", byteArrayOf(0, 0, 0, 0) + "com.apple.iTunes".toByteArray(Charsets.ISO_8859_1)))
            libre.write(caja("name", byteArrayOf(0, 0, 0, 0) + NOMBRE_MARCA.toByteArray(Charsets.ISO_8859_1)))
            libre.write(dato(1, marca.toByteArray(Charsets.UTF_8)))
            ilst.write(caja("----", libre.toByteArray()))
        }

        val hdlr = caja(
            "hdlr",
            byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0) + "mdirappl".toByteArray(Charsets.ISO_8859_1) + ByteArray(9)
        )
        val meta = caja("meta", byteArrayOf(0, 0, 0, 0) + hdlr + caja("ilst", ilst.toByteArray()))
        return caja("udta", meta)
    }

    private fun par(a: Int, b: Int, conCola: Boolean): ByteArray {
        val bb = ByteBuffer.allocate(if (conCola) 8 else 6)
        bb.putShort(0)
        bb.putShort(a.coerceIn(0, 65535).toShort())
        bb.putShort(b.coerceIn(0, 65535).toShort())
        if (conCola) bb.putShort(0)
        return bb.array()
    }

    private fun dato(tipo: Int, valor: ByteArray): ByteArray {
        val bb = ByteBuffer.allocate(8 + valor.size)
        bb.putInt(tipo)
        bb.putInt(0)
        bb.put(valor)
        return caja("data", bb.array())
    }

    private fun caja(tipo: String, cuerpo: ByteArray): ByteArray {
        val salida = ByteArrayOutputStream(cuerpo.size + 8)
        DataOutputStream(salida).apply {
            writeInt(cuerpo.size + 8)
            write(tipo.toByteArray(Charsets.ISO_8859_1))
            write(cuerpo)
        }
        return salida.toByteArray()
    }

    /** Suma [delta] a las posiciones de los trozos (stco/co64) cuando moov va antes que mdat. */
    private fun desplazarOffsets(moov: ByteArray, delta: Long) {
        fun recorrer(inicio: Int, fin: Int) {
            var pos = inicio
            while (pos + 8 <= fin) {
                val largo = leerInt(moov, pos).toLong() and 0xFFFFFFFFL
                if (largo < 8 || pos + largo > fin) return
                val tipo = String(moov, pos + 4, 4, Charsets.ISO_8859_1)
                when (tipo) {
                    "trak", "mdia", "minf", "stbl", "edts" -> recorrer(pos + 8, pos + largo.toInt())
                    "stco" -> {
                        val n = leerInt(moov, pos + 12)
                        for (i in 0 until n) {
                            val p = pos + 16 + i * 4
                            val v = (leerInt(moov, p).toLong() and 0xFFFFFFFFL) + delta
                            escribirInt(moov, p, v.toInt())
                        }
                    }
                    "co64" -> {
                        val n = leerInt(moov, pos + 12)
                        for (i in 0 until n) {
                            val p = pos + 16 + i * 8
                            val bb = ByteBuffer.wrap(moov, p, 8)
                            val v = bb.long + delta
                            ByteBuffer.wrap(moov, p, 8).putLong(v)
                        }
                    }
                }
                pos += largo.toInt()
            }
        }
        recorrer(8, moov.size)
    }

    private fun leerInt(b: ByteArray, p: Int) =
        ((b[p].toInt() and 0xFF) shl 24) or ((b[p + 1].toInt() and 0xFF) shl 16) or ((b[p + 2].toInt() and 0xFF) shl 8) or (b[p + 3].toInt() and 0xFF)

    private fun escribirInt(b: ByteArray, p: Int, v: Int) {
        b[p] = (v ushr 24).toByte()
        b[p + 1] = (v ushr 16).toByte()
        b[p + 2] = (v ushr 8).toByte()
        b[p + 3] = v.toByte()
    }

    private const val MAX_MOOV = 64L * 1024 * 1024
}
