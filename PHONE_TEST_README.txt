Carlau TEYES test build

Target device: TEYES CC2+ / Android 10 (API 29), 1280x720.
Application ID: com.carlauncher.hu
minSdk: 21; targetSdk: 28; compileSdk: 34.
Build variant: teyesDebug.

This test build intentionally DOES NOT declare android:sharedUserId="android.uid.system".
A build signed with an ordinary debug/test certificate cannot join the firmware's system
shared UID; Android rejects it with INSTALL_FAILED_SHARED_USER_INCOMPATIBLE. The original
platform certificate is not available in this project. Consequently, signature/privileged
permissions (for example WRITE_SECURE_SETTINGS, BLUETOOTH_PRIVILEGED and INJECT_EVENTS)
will not be granted. The launcher UI and ordinary app functionality can be tested, but
system-only ActivityView/PIP behavior may be unavailable. This is not a full privileged
TEYES integration build.

A stable test-only keystore is included so repeated builds from this archive use the same
certificate and can update one another. It is not a production or firmware signing key.
If the already-installed com.carlauncher.hu was signed with a different certificate,
Android will reject an in-place update. Do not uninstall the existing app until its data
and current APK have been backed up.

UI in this archive:
- Wi-Fi and Bluetooth controls only; enlarged controls remain within the header.
- Track progress setting: Standard / Glass.
- Glass mode is a taller translucent seek bar with touch/drag seeking.
- The old comet/perimeter effect is removed.
- The separate seconds progress in the top header remains.

Build using build-teyes.yml in GitHub Actions. Upload this archive's contents to the
repository as project.zip (or adjust the workflow input path). The APK is produced as
CarLauncher-TEYES-test.apk. The APK has not been built in this environment because the
Android SDK and Gradle are not installed here; use the Actions result to confirm build.
