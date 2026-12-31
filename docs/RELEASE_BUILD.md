# APK release signing

The original LastPage release signing keystore is preserved in the GitHub Actions cache scoped to the `fix/accessibility-foreground-guard` branch. Release builds must run from this branch so the workflow restores the original signing identity. Do not generate a replacement keystore; installed v0.59 builds must remain update-compatible.
