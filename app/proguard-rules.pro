# NourTube release R8 rules (Round 7 size/perf pass).
#
# Philosophy: keep exactly the stacks that use reflection/JNI/dynamic dispatch R8 can't see;
# let everything else (our code, Compose, Hilt, Media3, WorkManager — all of which ship their
# own consumer rules) shrink freely.

# --- libVLC: JNI callbacks resolve Java classes/methods by name at runtime. ---
-keep class org.videolan.** { *; }
-dontwarn org.videolan.**

# --- NewPipeExtractor: parses YouTube via reflection-adjacent patterns and runs deobfuscation
#     JavaScript through Mozilla Rhino; shrinking either breaks extraction at runtime only. ---
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.schabi.newpipe.extractor.**
-keep class org.mozilla.javascript.** { *; }
-dontwarn org.mozilla.javascript.**
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**

# --- ics-openvpn engine (de.blinkt.openvpn): native process + AIDL + reflection config. ---
-keep class de.blinkt.openvpn.** { *; }
-dontwarn de.blinkt.openvpn.**

# --- EventBus: the OpenVPN service posts sticky events through it, and EventBus resolves
#     subscriber methods reflectively by annotation, which R8 can't see. Publisher's own rules. ---
-keepattributes *Annotation*
-keepclassmembers class * {
    @org.greenrobot.eventbus.Subscribe <methods>;
}
-keep enum org.greenrobot.eventbus.ThreadMode { *; }
-dontwarn org.greenrobot.eventbus.**

# --- SpongyCastle: bundled inside the OpenVPN AAR (PEM/Base64 for inline certs), reached only
#     from the library's own code paths. ---
-dontwarn org.spongycastle.**

# --- kotlinx.serialization runtime (JsonElement navigation only — no @Serializable codegen in
#     this project, but the runtime's own internals need their standard keeps). ---
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-dontwarn kotlinx.serialization.internal.**

# --- OkHttp/Okio (Coil network + NewPipe downloader): standard published rules. ---
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**

# Silence harmless missing-classes warnings from desugared/optional paths rather than failing
# the build; anything genuinely missing at runtime would have to be added as a -keep above.
-dontwarn java.lang.invoke.StringConcatFactory
