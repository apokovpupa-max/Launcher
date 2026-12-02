TEYES CC2+ RELEASE BUILD

This project is configured to build only the teyesRelease variant.
Gradle task: assembleTeyesRelease
Expected APK: app/build/outputs/apk/teyes/release/app-teyes-release.apk
Application ID: com.carlauncher.hu
minSdk: 21
 targetSdk: 28

The release APK is signed with carlau-test-debug.keystore included in this archive.
This key is a project test/release key, NOT the firmware's TEYES platform key.
It does not grant android.uid.system or signature-level firmware privileges.
An APK signed with this key can update only an installation signed with the same key.
If the currently installed launcher uses a different signing certificate, Android will
reject in-place update. Do not uninstall the existing launcher until its data is backed up.
