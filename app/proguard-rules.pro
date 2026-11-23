# Project-specific R8 rules. Room, Hilt and kotlinx.serialization ship their own consumer rules.

# Guava (pulled in via CameraX) references compile-time-only annotations that are never
# shipped; they have no effect at runtime.
-dontwarn com.google.j2objc.annotations.**
