package io.github.batutamonio.gnormvolumen.models

/** Qué ha pasado (o pasará) con cada audio. */
enum class Estado {
    PENDIENTE,
    EN_CURSO,
    NORMALIZADO,
    YA_MARCADO,
    YA_A_OBJETIVO,
    CORTO,
    NOMBRE_REPETIDO,
    NO_COMPATIBLE,
    DANADO,
    ERROR;

    val esError get() = this == NO_COMPATIBLE || this == DANADO || this == ERROR
    val esSaltado get() = this == YA_MARCADO || this == YA_A_OBJETIVO || this == CORTO || this == NOMBRE_REPETIDO
}

/** Cómo terminó una ejecución. */
enum class Final {
    EN_CURSO,
    TERMINADO,
    CANCELADO,
    SIN_ESPACIO,
    TIEMPO_AGOTADO,
    INTERRUMPIDO
}
