# R8 configuration for the release build.
#
# Compose, Hilt, Room, WorkManager, Coil, OkHttp and kotlinx.serialization
# ship their own consumer rules; the entries below cover what this app adds on
# top of them.

# ---- kotlinx.serialization -------------------------------------------------
# The wire contract with Komga and the trackers is property names, so the
# @Serializable models and their generated serializers must keep their members.
-keepclassmembers @kotlinx.serialization.Serializable class com.kmworks.kmreader.** { *; }
-keepclassmembers class com.kmworks.kmreader.**$$serializer { *; }
-keepnames class com.kmworks.kmreader.core.api.model.**

# Enum constant names are serialized verbatim; never rename them.
-keepclassmembers enum * { *; }
-keepnames enum com.kmworks.kmreader.**

# ---- Application code ------------------------------------------------------
# Keep the application's own names while still allowing unused code to shrink:
# serialized enum values, WorkManager worker lookups and stack traces all
# benefit, and the names cost little next to the library code R8 rewrites.
-keep,allowshrinking class com.kmworks.kmreader.** { *; }

# ---- Retrofit --------------------------------------------------------------
# Retrofit reflects over the generated service interfaces, so annotations,
# generic signatures and parameter names have to survive shrinking.
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,Signature
-keep,allowshrinking interface com.kmworks.kmreader.core.api.** { *; }

# ---- ONNX Runtime ----------------------------------------------------------
# libonnxruntime4j_jni.so looks up ai.onnxruntime.* classes (TensorInfo,
# MapInfo, SequenceInfo, OnnxTensor, ...) by name with FindClass/GetMethodID
# and caches the IDs. R8 cannot see those reflective JNI references and the
# library's own consumer rules only cover telemetry, so without this rule
# release builds abort with "JNI DETECTED ERROR IN APPLICATION:
# java_class == null in call to GetMethodID" on the first OrtSession.run().
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# ---- OkHttp ----------------------------------------------------------------
# Optional TLS providers probed at runtime; safe to be absent.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ---- PDFBox Android --------------------------------------------------------
# PDFBox's JPXFilter references the optional Gemalto JPEG2000 codec. Outline
# parsing never decodes page pixels, and the codec artifact is not bundled.
-dontwarn com.gemalto.jp2.JP2Decoder
