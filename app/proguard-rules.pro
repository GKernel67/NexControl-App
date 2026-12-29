# kotlinx.serialization: keep generated serializers for persisted/backup models.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class com.nexcontrol.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.nexcontrol.**$$serializer { *; }

# Strip verbose logging calls from release builds entirely (defence in depth for secrets).
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# JDBC drivers load SSL factories, authentication plugins and codecs by class name.
-keep class org.postgresql.** { *; }
-keep class org.mariadb.jdbc.** { *; }
-dontwarn org.postgresql.**
-dontwarn org.mariadb.jdbc.**

# SshSecurity replaces Android's "BC" provider with the full BouncyCastle one, which loads every algorithm by class
# name. Without these classes the replacement is empty: SSH fails, and so does everything else in the process that
# needs "BC" (the BKS key store behind every TLS context, PBKDF2 for PostgreSQL SCRAM logins).
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }

# JNI: libfreerdp-android.so and libnexrdp.so find these classes, their constructor and their callbacks by name.
-keep class com.freerdp.freerdpcore.services.LibFreeRDP { *; }
-keep class com.nexcontrol.protocol.freerdp.NexRdpBridge { *; }
