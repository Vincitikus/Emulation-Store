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

# The rar library is called from native code by name.
-keep class me.zhanghai.android.libarchive.** { *; }
# The 7z library refers to compressors and tools the app does not ship.
-dontwarn org.apache.commons.compress.**
-dontwarn org.apache.commons.io.**
-dontwarn org.apache.commons.lang3.**
-dontwarn org.apache.commons.codec.**
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**
