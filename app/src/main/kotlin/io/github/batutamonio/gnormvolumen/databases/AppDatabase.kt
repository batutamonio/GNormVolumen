package io.github.batutamonio.gnormvolumen.databases

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.migration.Migration
import io.github.batutamonio.gnormvolumen.models.Ejecucion
import io.github.batutamonio.gnormvolumen.models.Resultado

@Dao
abstract class HistorialDao {
    @Query("SELECT * FROM ejecuciones WHERE borrada = 0 ORDER BY creada DESC, id DESC")
    abstract fun ejecuciones(): List<Ejecucion>

    @Query("SELECT * FROM ejecuciones WHERE uuid = :uuid LIMIT 1")
    abstract fun ejecucion(uuid: String): Ejecucion?

    @Query("SELECT * FROM resultados WHERE ejecucion_uuid = :uuid AND borrada = 0 ORDER BY orden")
    abstract fun resultados(uuid: String): List<Resultado>

    @Insert
    abstract fun insertarEjecucion(ejecucion: Ejecucion): Long

    @Update
    abstract fun actualizarEjecucion(ejecucion: Ejecucion)

    @Insert
    abstract fun insertarResultados(resultados: List<Resultado>): List<Long>

    @Update
    abstract fun actualizarResultado(resultado: Resultado)

    @Transaction
    open fun crear(ejecucion: Ejecucion, resultados: List<Resultado>) {
        ejecucion.id = insertarEjecucion(ejecucion)
        val ids = insertarResultados(resultados)
        resultados.forEachIndexed { i, r -> r.id = ids[i] }
    }

    @Query("UPDATE ejecuciones SET borrada = 1, modificada = :ahora WHERE uuid IN (:uuids)")
    abstract fun borrarEjecuciones(uuids: List<String>, ahora: Long)

    @Query("UPDATE resultados SET borrada = 1, modificada = :ahora WHERE ejecucion_uuid IN (:uuids)")
    abstract fun borrarResultados(uuids: List<String>, ahora: Long)

    @Transaction
    open fun borrar(uuids: List<String>) {
        val ahora = System.currentTimeMillis()
        borrarEjecuciones(uuids, ahora)
        borrarResultados(uuids, ahora)
    }

    @Query("UPDATE ejecuciones SET borrada = 1, modificada = :ahora WHERE borrada = 0 AND id NOT IN (SELECT MAX(id) FROM ejecuciones WHERE borrada = 0 GROUP BY carpeta_uri)")
    abstract fun borrarRepetidas(ahora: Long)

    @Query("UPDATE resultados SET borrada = 1, modificada = :ahora WHERE borrada = 0 AND ejecucion_uuid IN (SELECT uuid FROM ejecuciones WHERE borrada = 1)")
    abstract fun borrarResultadosHuerfanos(ahora: Long)

    /** Deja una sola fila por carpeta, la más reciente. Las anteriores se marcan como borradas. */
    @Transaction
    open fun juntarPorCarpeta() {
        val ahora = System.currentTimeMillis()
        borrarRepetidas(ahora)
        borrarResultadosHuerfanos(ahora)
    }

    /** Las que se quedaron a medias porque el sistema cerró la app. */
    @Query("UPDATE ejecuciones SET final = 'INTERRUMPIDO', modificada = :ahora WHERE final = 'EN_CURSO' AND uuid != :actual")
    abstract fun marcarInterrumpidas(actual: String, ahora: Long)
}

/**
 * Base de datos de la app. Versión 1.
 * Cada cambio en las tablas debe subir [version] y añadir su Migration en [MIGRACIONES].
 * Nunca usar fallbackToDestructiveMigration: borraría los datos del usuario.
 */
@Database(entities = [Ejecucion::class, Resultado::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun historial(): HistorialDao

    companion object {
        private val MIGRACIONES = arrayOf<Migration>()

        @Volatile
        private var instancia: AppDatabase? = null

        fun get(context: Context): AppDatabase {
            return instancia ?: synchronized(this) {
                instancia ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "gnormvolumen.db")
                    .addMigrations(*MIGRACIONES)
                    .build()
                    .also { instancia = it }
            }
        }
    }
}
