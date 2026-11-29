package io.github.batutamonio.gnormvolumen.motor

/** Android no sabe leer el formato de este archivo. */
class NoCompatible(mensaje: String) : Exception(mensaje)

/** El archivo no se puede leer entero. */
class Danado(mensaje: String, causa: Throwable? = null) : Exception(mensaje, causa)

/** No hay sitio para escribir el archivo nuevo. */
class SinEspacio(mensaje: String) : Exception(mensaje)

/** El usuario ha cancelado o el sistema ha pedido parar. */
class Cancelado : Exception("Cancelado")
