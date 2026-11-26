# Sunshine PC selection patch

This patch is based on MobinYengejehi/Artemis `dev` at
`737235af3e093375c373209ce0a731f1a27ee0be`, the source branch containing the
Cloudgame code in the distributed `ArtemisCloudgame.apk`. The upstream default
branch and release tag point to older code without that integration.

## Failure and fix

After PIN pairing with a normal Sunshine host, opening the PC starts the app-list
poller. It unconditionally constructed `CloudgameService` before checking whether
the host supports Cloudgame. Normal Sunshine hosts have no `cloudgameAddress`,
so the constructor dereferenced null and terminated the Android process.

The original APK reproduces this failure on an Android 16 / API 36 emulator
using the Pixel 7 device profile, with a separate local Sunshine
2026.1123.40502 instance, both after pairing and on subsequent PC selection:

```text
FATAL EXCEPTION: App list polling thread for Artemis Sunshine Test
java.lang.NullPointerException: Attempt to read from field
'java.lang.String ...ComputerDetails$AddressTuple.address' on a null object reference
    at ...CloudgameService.<init>(CloudgameService.java:54)
    at ...ComputerManagerService$ApplistPoller$1.run(ComputerManagerService.java:889)
```

The poller now constructs the optional client only when both the advertised
Cloudgame capability and its address are present. Otherwise it loads the list
through the existing certificate-pinned Sunshine HTTPS connection. Host-status
polling also checks the endpoint and token before constructing a Cloudgame client.
Cloudgame functionality and all original author credits remain present.

## Verification

- Reproduced the original APK's crash after pairing and when reopening the paired PC.
- Installed the signed release APK on the API 36 emulator, paired it with the real
  isolated Sunshine host, and verified that both configured applications appeared.
- Reopened the PC three times and restarted the Android app process; the app list
  loaded each time with no fatal exceptions in logcat.
- All three Android instrumentation tests passed.
- Confirmed the signed release Settings screen keeps the ClassicOldSong credit and
  appends exactly `patched by ClydeGluten using Codex`.
- Android release lint passed with zero errors (364 warnings remain in the report).
- APK v1/v2/v3 signatures and ZIP alignment verified. The release is not debuggable,
  contains ARM64 support for Pixel 7, and the ARM64 native library uses 16 KB alignment.

The physical Pixel 7 and full video streaming were not tested. The isolated Sunshine
instance had no working display capture; pairing, app-list retrieval and artwork
loading were tested against its real HTTP/HTTPS services.

## Build and test

Requirements: JDK 17 or 21, Android SDK platform 34, build tools 34.0.0,
NDK 27.0.12077973, and an Android emulator or ADB device for instrumentation tests.
Set `ANDROID_HOME` to the SDK directory, or put `sdk.dir` in `local.properties`.

```sh
git submodule update --init --recursive
./gradlew :app:assembleNonRoot_gameRelease
./gradlew :app:connectedNonRoot_gameDebugAndroidTest
```

The instrumentation tests exercise the actual app-list polling service against
local mock servers, covering a paired Sunshine host with pinned TLS, an incomplete
Cloudgame endpoint, and an advertised Cloudgame service with bearer authentication.
The GitHub Actions `test` job builds the release and runs these tests on API 36.

The unsigned release is written to
`app/build/outputs/apk/nonRoot_game/release/app-nonRoot_game-release-unsigned.apk`.
Sign it with your own key using the Android SDK `apksigner`; never commit a private
signing key or its password. The supplied `Artemis.apk` uses a separate local
ClydeGluten signing key. Keep that key for future updates.

## Installation

The release package is `com.limelight.noir.clydegluten`, version
`12.1.250118-clydegluten.1` (44), with the original Artemis launcher name.
It installs alongside the original APK. Add the PC and enter its new PIN in
Sunshine once; the original app's pairings and settings are separate.

The requested attribution is appended to the existing localized release credit
in Settings and to the end of the README.

patched by ClydeGluten using Codex
