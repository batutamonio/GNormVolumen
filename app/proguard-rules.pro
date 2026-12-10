# Conserva la información de tipos genéricos que usan algunas librerías
-keepattributes Signature
-keepattributes *Annotation*

# Quita el aviso «You are using a fake version of the app» de Fossify Commons
-assumenosideeffects class org.fossify.commons.extensions.ActivityKt {
    void showModdedAppWarning(org.fossify.commons.activities.BaseSimpleActivity);
}

# Fossify Commons no consulta otras apps: para la librería la app «Thank You» de Fossify nunca
# está instalada, así que no lee ni escribe los colores compartidos entre apps Fossify
-assumenosideeffects class org.fossify.commons.extensions.ContextKt {
    boolean isThankYouInstalled(android.content.Context) return false;
}

# Los estados se guardan por nombre en la base de datos
-keepclassmembers enum io.github.batutamonio.gnormvolumen.models.** { *; }
