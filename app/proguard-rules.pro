# ML Kit creates these by name, and its own rules keep the classes but not their constructors.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
