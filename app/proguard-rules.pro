# R8 rules added per phase as needed.

# Phase 6: LiteRT-LM calls back into Kotlin classes by name from native code (JNI) and serialises messages with Gson,
# and its AAR ships no consumer rules, so shrinking or renaming any of it would break inference in release builds.
-keep class com.google.ai.edge.litertlm.** { *; }
-keepclasseswithmembernames class * { native <methods>; }

# Phase 13: the speech engine's native library looks up its Kotlin classes (configs, streams, results) by name through
# JNI, and its vendored sources carry no consumer rules (voice/provider-sherpa/vendor/sherpa-onnx/VENDORED.md).
-keep class com.k2fsa.sherpa.onnx.** { *; }
# Phase 14: the engine's native code calls the speech callback's invoke(float[]) by name (a lambda would lack it).
-keep class com.personal.edgeagent.voice.sherpa.TtsCallback { *; }

# Phase 7: Koog brings Ktor, which looks up JVM-only management classes to detect a debugger; Android has none, and the
# code path is never reached. These are the warnings R8 itself asks to suppress.
-dontwarn java.lang.management.ManagementFactory
-dontwarn java.lang.management.RuntimeMXBean
