package io.github.batutamonio.gnormvolumen.models

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Un audio de una ejecución: lo que se encontró al revisar la carpeta y lo que pasó al normalizar.
 * Los campos ignorados solo hacen falta mientras se procesa.
 */
@Entity(tableName = "resultados", indices = [Index(value = ["uuid"], unique = true), Index(value = ["ejecucion_uuid"])])
data class Resultado(
    @PrimaryKey(autoGenerate = true) var id: Long = 0,
    @ColumnInfo(name = "uuid") var uuid: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "ejecucion_uuid") var ejecucionUuid: String = "",
    @ColumnInfo(name = "orden") var orden: Int = 0,
    /** Ruta dentro de la carpeta elegida, como «Historia/Roma 01.mp3». */
    @ColumnInfo(name = "ruta") var ruta: String = "",
    @ColumnInfo(name = "nombre_final") var nombreFinal: String = "",
    @ColumnInfo(name = "estado") var estado: String = Estado.PENDIENTE.name,
    @ColumnInfo(name = "duracion_ms") var duracionMs: Long = 0,
    @ColumnInfo(name = "lufs_antes") var lufsAntes: Double? = null,
    @ColumnInfo(name = "pico_antes") var picoAntes: Double? = null,
    @ColumnInfo(name = "lufs_despues") var lufsDespues: Double? = null,
    @ColumnInfo(name = "pico_despues") var picoDespues: Double? = null,
    @ColumnInfo(name = "ganancia") var ganancia: Double? = null,
    @ColumnInfo(name = "limitado") var limitado: Boolean = false,
    @ColumnInfo(name = "tope_subida") var topeSubida: Boolean = false,
    @ColumnInfo(name = "detalle") var detalle: String = "",
    @ColumnInfo(name = "creada") var creada: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "modificada") var modificada: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "borrada") var borrada: Boolean = false
) {
    @Ignore var documentoId: String = ""
    @Ignore var carpetaId: String = ""
    @Ignore var tamano: Long = 0
    /** Marcado en la revisión para normalizarlo. Solo cuenta en los pendientes. */
    @Ignore var elegido: Boolean = true

    val estadoEnum: Estado get() = runCatching { Estado.valueOf(estado) }.getOrDefault(Estado.ERROR)

    val nombre: String get() = ruta.substringAfterLast('/')

    val subcarpeta: String get() = if (ruta.contains('/')) ruta.substringBeforeLast('/') else ""
}
