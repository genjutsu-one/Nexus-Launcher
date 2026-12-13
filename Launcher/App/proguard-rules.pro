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

# Shizuku user service is created by name in another process
-keep class com.threethan.launcher.helper.ShizukuShellService { *; }
