# DataStore
-keep class androidx.datastore.** { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}
# RxJava
-keepclassmembers class rx.** { *; }
-keep class io.reactivex.** { *; }
-dontwarn io.reactivex.**
-keep class androidx.datastore.rxjava3.RxDataStore { *; }

# Own adb client
-keep class io.github.muntashirakon.adb.** { *; }
-keep class android.sun.security.x509.** { *; }
-dontwarn com.android.org.conscrypt.SSLParametersImpl
-dontwarn io.github.muntashirakon.adb.AdbProtocol$AuthType
-dontwarn org.apache.harmony.xnet.provider.jsse.SSLParametersImpl
