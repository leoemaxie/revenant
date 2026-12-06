# R8 rules for the release build. Debug builds are not minified.

# Entry points the system creates by name from the manifest.
-keep class io.github.leoemaxie.revenant.android.RevenantApplication { *; }
-keep class io.github.leoemaxie.revenant.android.MainActivity { *; }

# WorkManager creates workers by class name with this constructor.
-keep class io.github.leoemaxie.revenant.android.ScanWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Compose ships its own consumer rules; keep the runtime's annotations so tooling stays accurate.
-keep class androidx.compose.runtime.** { *; }
-dontwarn androidx.compose.**

# Revenant's own code is small and uses no reflection, but keep names readable in crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
