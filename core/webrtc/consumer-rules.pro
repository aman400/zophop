# Preserve native WebRTC JNI dispatches and SurfaceViewRenderer reflection
-keep class org.webrtc.** { *; }
-keepclassmembers class org.webrtc.** { *; }
-dontwarn org.webrtc.**
