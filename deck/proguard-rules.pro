# The manifest keep rules come from aapt2 (--proguard). Everything else may shrink.
-allowaccessmodification
-repackageclasses
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# 2.30: the real adb client is created by name (AdbBridgeLoader), so shrinking must keep it and its constructor.
# The public build leaves the class out, and R8 only notes that this rule matched nothing.
-keep class com.nokoding.deck.AdbBridgeReal { <init>(android.content.Context); }
# 2.44: libdeckair.so finds these by name. The public build has neither, and R8 only notes that the rules matched nothing.
-keep class com.nokoding.deck.AirNative { *; }
-keep interface com.nokoding.deck.AirNative$Callbacks { *; }
# 2.45: app_process starts this by name from adb. The public build leaves it out.
-keep class com.nokoding.deck.MiceBeacon { public static void main(java.lang.String[]); }
# 2.53: the one tap routes are found by name (PhoneAdbDoors), and app_process starts the helper by name. Not in the public build.
-keep class com.nokoding.deck.TvAdbServe { <init>(); }
-keep class com.nokoding.deck.TvAdbHelper { public static void main(java.lang.String[]); }
# 2.62: mouse and keyboard is found by name (PointerDoors), and app_process starts its helper by name. Not in the public build.
-keep class com.nokoding.deck.VmkServe { <init>(); }
-keep class com.nokoding.deck.VmkHelper { public static void main(java.lang.String[]); }
# 2.54: phone music is found by name (MusicDoors). The public build leaves it out.
-keep class com.nokoding.deck.PhoneMusicServe { <init>(); }
# 2.50: the zip route is found by name (UploadDoors). The public build leaves it out.
-keep class com.nokoding.deck.ZipServe { <init>(); }
# 2.50: the Windows beacon's Context. getOpPackageName is hidden from the SDK, so R8 cannot see that it overrides one
-keep class com.nokoding.deck.MiceShellContext { *; }
# 2.55: PC Spotify is found by name, so the public build can leave it out.
-keep class com.nokoding.deck.SpotTile { <init>(android.content.Context); }
-keep class com.nokoding.deck.SpotServe { <init>(); }
# 2.57: the knock too
-keep class com.nokoding.deck.KnockServe { static com.nokoding.deck.KnockServe get(); }
# 2.63: play on TV is found by name (PlayDoors). The public build leaves it out.
-keep class com.nokoding.deck.PtvServe { <init>(); }
# 2.65: TV STEPS is found by name (StepDoor). The public build leaves it out.
-keep class com.nokoding.deck.TvStepServe { <init>(); }
# 2.64: iPhone and iPad alerts are found by name (IosDoors). The public build leaves them out.
-keep class com.nokoding.deck.AncsKeep { <init>(); }
