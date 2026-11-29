# Conserva la información de tipos genéricos que usan algunas librerías
-keepattributes Signature
-keepattributes *Annotation*

# Quita el aviso «You are using a fake version of the app» de Fossify Commons
-assumenosideeffects class org.fossify.commons.extensions.ActivityKt {
    void showModdedAppWarning(org.fossify.commons.activities.BaseSimpleActivity);
}

# Los estados se guardan por nombre en la base de datos
-keepclassmembers enum io.github.batutamonio.gnormvolumen.models.** { *; }
