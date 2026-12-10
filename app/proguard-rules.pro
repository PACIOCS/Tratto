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
