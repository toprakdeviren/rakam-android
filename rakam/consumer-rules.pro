# Consumers of this AAR don't need any ProGuard/R8 rules; Rakam is a
# thin Kotlin wrapper over JNI and doesn't expose reflection-sensitive
# surfaces. Keeping this file empty on purpose so downstream apps can
# shrink and obfuscate freely.
