# Release-only R8 rules (the "lite" debug build shares proguard-rules.pro but keeps full logging).

# Strip verbose / debug / info logging from release builds (AHP payloads may include
# tool inputs and local file paths). Warnings and errors are kept for diagnostics.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
