-keepattributes *Annotation*, InnerClasses, Signature
-keep class br.unir.sigaa.sdk.** { *; }
-keep class br.unir.sigaa.app.data.** { *; }
-keep class br.unir.sigaa.app.notifications.** { *; }
-keep class br.unir.sigaa.app.widget.** { *; }

# Kotlinx Serialization
-keepclassmembers class * {
    @kotlinx.serialization.Serializable *;
}
-keep,includedescriptorclasses class br.unir.sigaa.**$$serializer { *; }
-keepclassmembers class br.unir.sigaa.** {
    *** Companion;
}

# OkHttp / Jsoup / WorkManager safe rules
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
