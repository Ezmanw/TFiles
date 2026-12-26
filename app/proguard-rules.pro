# Started by name inside the Shizuku process.
-keep class dev.tfiles.app.shizuku.FileService { public <init>(...); }
-keep class dev.tfiles.app.shizuku.IFileService** { *; }
-keepattributes SourceFile,LineNumberTable
