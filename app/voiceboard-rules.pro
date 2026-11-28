# VoiceBoard: sherpa-onnx's native code reads its Kotlin config classes' fields by name over JNI,
# so they must not be renamed or removed by R8.
-keep class com.k2fsa.sherpa.onnx.** { *; }
