# R8 / ProGuard keep rules for pure-SDK Android TV Files app
-keep public class * extends android.app.Activity
-keep public class * extends android.content.ContentProvider
-keep public class * extends android.provider.DocumentsProvider

-keep public class com.abdullah.android.tv.documentary.FolderPickerActivity {
    <init>();
}

-keep public class com.abdullah.android.tv.documentary.StorageDocumentsProvider {
    <init>();
}

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Kotlin stdlib references optional JDK / reflection classes not present on Android
-dontwarn kotlin.**
-dontwarn org.jetbrains.annotations.**
-dontwarn java.lang.invoke.**
-dontwarn javax.lang.model.**
-dontwarn sun.misc.Unsafe
