# Keep everything that is loaded by name or read by reflection, so optimising can't break it.
# Fitch's own code (serializable data, Room, workers):
-keep class com.chanuka.fitch.** { *; }
# youtubedl-android, ffmpeg and aria2c, and the JSON and file libraries they use:
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class org.apache.commons.io.** { *; }
# youtubedl-android unpacks Python and yt-dlp with Commons Compress on the first start after install.
# Its ExtraFieldUtils creates zip "extra field" classes with Class.newInstance(): without this rule R8
# removed their constructors, so a fresh install could never start the engine and the app closed.
-keep class org.apache.commons.compress.** { *; }
-dontwarn org.apache.commons.compress.**
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.io.**
-dontwarn java.beans.**
-dontwarn org.w3c.dom.bootstrap.**
# WorkManager workers are created by name:
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*, SourceFile, LineNumberTable
