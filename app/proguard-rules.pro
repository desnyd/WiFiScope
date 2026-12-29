# Keep the Compose runtime and lifecycle callbacks intact.
-keepattributes *Annotation*, InnerClasses, Signature

# The data models are reflected over by the JSON exporter only through explicit
# property access, so no model keep rules are required.

# Silence noisy warnings from the material icon set.
-dontwarn androidx.compose.**
