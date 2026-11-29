package io.github.batutamonio.gnormvolumen.helpers

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import io.github.batutamonio.gnormvolumen.models.Estado
import io.github.batutamonio.gnormvolumen.models.Resultado
import io.github.batutamonio.gnormvolumen.motor.EtiquetasMp4

/**
 * Recorre la carpeta elegida con el selector de Android (SAF) y prepara la lista de audios,
 * ya clasificados: pendientes, ya marcados, no compatibles y nombres repetidos.
 */
class Escaner(private val context: Context, private val arbol: Uri) {
    private val resolver = context.contentResolver

    class Entrada(val id: String, val nombre: String, val mime: String, val tamano: Long)

    fun raiz(): String = DocumentsContract.getTreeDocumentId(arbol)

    /** Nombre visible de la carpeta elegida. */
    fun nombreCarpeta(): String {
        val uri = DocumentsContract.buildDocumentUriUsingTree(arbol, raiz())
        return try {
            resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: Exception) {
            null
        } ?: raiz().substringAfterLast(':').substringAfterLast('/').ifEmpty { raiz() }
    }

    fun hijos(carpetaId: String): List<Entrada> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(arbol, carpetaId)
        val columnas = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        val lista = ArrayList<Entrada>()
        resolver.query(uri, columnas, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                lista.add(Entrada(c.getString(0), c.getString(1) ?: "", c.getString(2) ?: "", if (c.isNull(3)) 0 else c.getLong(3)))
            }
        }
        return lista
    }

    /** Subcarpetas visibles de la carpeta elegida (las que empiezan por punto no cuentan). */
    fun subcarpetas(): List<String> = hijos(raiz()).filter { it.mime == Document.MIME_TYPE_DIR && !it.nombre.startsWith(".") }.map { it.nombre }

    fun uriDe(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(arbol, id)

    /**
     * Lista los audios. Por el camino limpia los temporales que dejara una ejecución cortada:
     * si el original sigue ahí, el temporal se borra; si no, se recupera con su nombre final.
     */
    fun escanear(conSubcarpetas: Boolean, cancelado: () -> Boolean = { false }): List<Resultado> {
        val salida = ArrayList<Resultado>()
        recorrer(raiz(), "", conSubcarpetas, salida, cancelado)
        val ordenados = salida.sortedWith(compareBy<Resultado> { it.subcarpeta.isNotEmpty() }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.ruta })
        ordenados.forEachIndexed { i, r -> r.orden = i }
        return ordenados
    }

    private fun recorrer(carpetaId: String, prefijo: String, conSubcarpetas: Boolean, salida: MutableList<Resultado>, cancelado: () -> Boolean) {
        if (cancelado()) return
        var hijos = hijos(carpetaId)
        hijos = limpiarTemporales(carpetaId, hijos)
        val nombres = hijos.map { it.nombre.lowercase() }.toSet()
        val basesUsadas = HashSet<String>()

        hijos.sortedBy { it.nombre.lowercase() }.forEach { e ->
            if (e.mime == Document.MIME_TYPE_DIR) return@forEach
            if (e.nombre.startsWith(".")) return@forEach
            val ext = e.nombre.substringAfterLast('.', "").lowercase()
            val compatible = ext in EXTENSIONES_COMPATIBLES
            val noCompatible = ext in EXTENSIONES_NO_COMPATIBLES || (!compatible && e.mime.startsWith("audio/"))
            if (!compatible && !noCompatible) return@forEach

            val r = Resultado(ruta = prefijo + e.nombre).apply {
                documentoId = e.id
                this.carpetaId = carpetaId
                tamano = e.tamano
            }
            val base = e.nombre.substringBeforeLast('.')
            r.nombreFinal = "$base.m4a"
            r.estado = when {
                noCompatible -> Estado.NO_COMPATIBLE.name
                ext == "m4a" && EtiquetasMp4.tieneMarca(context, uriDe(e.id)) -> Estado.YA_MARCADO.name
                ext != "m4a" && "${base.lowercase()}.m4a" in nombres -> Estado.NOMBRE_REPETIDO.name
                ext != "m4a" && !basesUsadas.add(base.lowercase()) -> Estado.NOMBRE_REPETIDO.name
                else -> Estado.PENDIENTE.name
            }
            if (r.estado == Estado.NOMBRE_REPETIDO.name) r.detalle = "$base.m4a"
            salida.add(r)
        }

        if (conSubcarpetas) {
            hijos.filter { it.mime == Document.MIME_TYPE_DIR && !it.nombre.startsWith(".") }
                .sortedBy { it.nombre.lowercase() }
                .forEach { recorrer(it.id, prefijo + it.nombre + "/", true, salida, cancelado) }
        }
    }

    private fun limpiarTemporales(carpetaId: String, hijos: List<Entrada>): List<Entrada> {
        val temporales = hijos.filter { it.nombre.endsWith(SUFIJO_TEMPORAL) }
        if (temporales.isEmpty()) return hijos
        val resto = hijos.filter { !it.nombre.endsWith(SUFIJO_TEMPORAL) }.toMutableList()
        temporales.forEach { t ->
            val final = t.nombre.removeSuffix(SUFIJO_TEMPORAL)
            val base = final.substringBeforeLast('.').lowercase()
            val originalSigue = resto.any { it.mime != Document.MIME_TYPE_DIR && it.nombre.substringBeforeLast('.').lowercase() == base }
            try {
                if (originalSigue) {
                    DocumentsContract.deleteDocument(resolver, uriDe(t.id))
                } else {
                    val nueva = DocumentsContract.renameDocument(resolver, uriDe(t.id), final)
                    val id = if (nueva != null) DocumentsContract.getDocumentId(nueva) else t.id
                    resto.add(Entrada(id, final, "audio/mp4", t.tamano))
                }
            } catch (_: Exception) {
            }
        }
        return resto
    }
}
