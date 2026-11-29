package io.github.batutamonio.gnormvolumen.models

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/** Una pasada de normalización sobre una carpeta: es cada fila del historial. */
@Entity(tableName = "ejecuciones", indices = [Index(value = ["uuid"], unique = true)])
data class Ejecucion(
    @PrimaryKey(autoGenerate = true) var id: Long = 0,
    @ColumnInfo(name = "uuid") var uuid: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "carpeta") var carpeta: String = "",
    @ColumnInfo(name = "carpeta_uri") var carpetaUri: String = "",
    @ColumnInfo(name = "subcarpetas") var subcarpetas: Boolean = false,
    @ColumnInfo(name = "creada") var creada: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "modificada") var modificada: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "borrada") var borrada: Boolean = false,
    @ColumnInfo(name = "normalizados") var normalizados: Int = 0,
    @ColumnInfo(name = "saltados") var saltados: Int = 0,
    @ColumnInfo(name = "errores") var errores: Int = 0,
    @ColumnInfo(name = "final") var final: String = Final.EN_CURSO.name
)
