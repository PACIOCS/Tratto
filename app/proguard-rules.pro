# Regole di R8 per Tratto.
# Il codice dell'app non usa reflection; le librerie (ML Kit, Google Play services, androidx) portano le loro regole.
# Si tengono i numeri di riga per gli errori leggibili.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# WorkManager (usato da librerie di Google) crea il suo database Room per riflessione:
# senza queste regole R8 toglie le classi generate e l'app si chiude all'avvio.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class androidx.work.impl.** { *; }
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
-keep class * extends androidx.work.InputMerger { <init>(); }

# LiteRT-LM (modello sul dispositivo) e LiteRT: il codice nativo richiama classi e metodi Java per nome
# e la libreria non porta regole sue, quindi si tengono interi.
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }
-dontwarn com.google.ai.edge.**
# AICore (Gemini Nano) passa dati per riflessione
-keep class com.google.mlkit.genai.** { *; }

# Funzioni dei plugin (PluginAppActivity): la WebView chiama per nome i metodi @JavascriptInterface del ponte «Tratto».
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes RuntimeVisibleAnnotations
