# Shrink and optimise, but keep the real names: errors stay readable, and the widget's saved
# buttons and WorkManager's waiting jobs find their classes again after an update.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# Started by name, not from code.
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
-keep class * extends androidx.work.ListenableWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }
