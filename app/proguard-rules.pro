# Project-specific R8 rules. Room, Hilt and kotlinx.serialization ship their own consumer rules.

# Guava (pulled in via CameraX) references compile-time-only annotations that are never
# shipped; they have no effect at runtime.
-dontwarn com.google.j2objc.annotations.**

# ML Kit finds its parts when it starts by reading class names from the manifest and creating them by reflection
# (Firebase-style component registrars). R8 removed their no-argument constructors, so text recognition never
# started in release builds ("Could not instantiate ...TextRegistrar", found on the S26, Dec 2026).
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class com.google.mlkit.**.*Registrar { <init>(); }
