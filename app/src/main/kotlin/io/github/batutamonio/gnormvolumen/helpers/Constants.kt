package io.github.batutamonio.gnormvolumen.helpers

const val REPOSITORY_NAME = "GNormVolumen"

// Claves de Config (valores en décimas para poder guardar -1,5 como entero)
const val OBJETIVO_DECIMAS = "objetivo_decimas"
const val TECHO_DECIMAS = "techo_decimas"
const val KBPS = "kbps"
const val SUBIDA_MAXIMA = "subida_maxima"

// Valores por defecto: la receta de ffmpeg loudnorm=I=-16:TP=-1.5 con AAC a 192k
const val OBJETIVO_POR_DEFECTO = -160
const val TECHO_POR_DEFECTO = -15
const val KBPS_POR_DEFECTO = 192
const val SUBIDA_POR_DEFECTO = 20

// Opciones de Ajustes
val OPCIONES_OBJETIVO = listOf(-140, -160, -180, -200, -230)
val OPCIONES_TECHO = listOf(-10, -15, -20)
val OPCIONES_KBPS = listOf(128, 160, 192, 256)
val OPCIONES_SUBIDA = listOf(10, 15, 20, 30)

/** Margen alrededor del objetivo dentro del cual un audio ya se da por normalizado. */
const val MARGEN_YA_NORMALIZADO = 1.0

/** Duración mínima para medir la sonoridad de forma fiable. */
const val DURACION_MINIMA_MS = 3000L

/** Sufijo de los archivos temporales que se escriben junto al original. */
const val SUFIJO_TEMPORAL = ".gnvtmp"

/** Prefijo de los temporales en la caché de la app. */
const val PREFIJO_CACHE = "gnv_"

/** Nombre de la marca que se guarda dentro de cada .m4a normalizado. */
const val NOMBRE_MARCA = "GNORMVOLUMEN"

/** Extensiones que Android sabe leer. */
val EXTENSIONES_COMPATIBLES = setOf("mp3", "m4a", "m4b", "mp4", "aac", "flac", "ogg", "oga", "opus", "wav", "3gp", "amr", "mka")

/** Audio que Android no sabe leer: aparece en el informe como «No compatible». */
val EXTENSIONES_NO_COMPATIBLES = setOf("wma", "ape", "aif", "aiff", "wv", "dsf", "dff", "mpc", "ac3", "dts", "ra", "tta", "alac")

// Extras de las pantallas y del servicio
const val EXTRA_CARPETA = "carpeta"
const val EXTRA_SUBCARPETAS = "subcarpetas"
const val EXTRA_EJECUCION = "ejecucion"
const val EXTRA_SEGUIR = "seguir"
const val EXTRA_DOCUMENTO = "documento"
const val EXTRA_CARPETA_ID = "carpeta_id"
const val EXTRA_NOMBRE = "nombre"

/** Duración mínima de un recorte. */
const val RECORTE_MINIMO_MS = 1000L

const val CANAL_NOTIFICACION = "normalizacion"
const val ID_NOTIFICACION = 1
