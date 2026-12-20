# kotlinx.serialization keeps its generated serializers via the bundled rules.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

# SMB and FTP clients look up classes by name and reference optional dependencies.
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**
-dontwarn org.slf4j.**
-dontwarn com.sun.jna.**
-dontwarn org.bouncycastle.**
-dontwarn org.apache.commons.net.**
