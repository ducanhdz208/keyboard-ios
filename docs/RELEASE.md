# Release and verification

## Current distribution status

Signed GitHub Release APKs for Keyboard iOS (`io.github.ducanhdz208.keyboardios`, starting with
`v1.0.0`) are published at https://github.com/ducanhdz208/keyboard-ios/releases. Because Keyboard
iOS uses its own application ID, it is not an update for the original
[iOS Keyboard for Android](https://github.com/Yxonyx/ios-keyboard-for-android) releases, and that
project's release signing certificate does not apply here.

Expected maintainer signing certificate SHA-256:

```text
B9:ED:76:E5:ED:7C:C2:1D:34:0D:A9:8C:03:78:6C:2E:2A:A7:DF:45:A3:1F:49:28:72:2B:1D:3D:68:92:82:A7
```

## Candidate checks

1. Use a clean checkout and the pinned toolchain in [BUILD.md](BUILD.md).
2. Run source/license verification, translation verification and generated-data
   reproduction. Review added assets and dependencies for licensing and secrets.
3. Build debug and release APKs, run unit tests and both lint variants, then run
   `tools/verify_apk_compatibility.py` on both APKs.
4. Run the full emulator workflow for the candidate commit. Earlier green commits
   are useful history, not proof for a changed candidate.
5. Check the IME on a real device with synthetic text, including emoji paging and
   search, language switching, private editors and speech refusal. Record exact
   device/software/build details and remaining gaps in COMPATIBILITY.md.
6. Review the changelog, screenshots, known limitations and version. Commit the
   result; tag only the reviewed commit.

## Release in one command

Set the version in `ui-demo/app/build.gradle`, the changelog and the README, commit, and run this from
the branch to release:

```sh
tools/release.sh /absolute/private/release.properties
```

It runs the source checks, unit tests and lint, builds the signed APK, checks its contents and compares
its certificate with the one above. It then stops and asks. Only after a "y" does it move `main` to
this commit, push it with the tag and create the GitHub release with the changelog section, the
checksum and the certificate. It does not run the emulator workflow or try the app on a device; steps 4
and 5 above stay manual.

## Before publishing a signed APK

Choose a dedicated release key and keep it outside Git and ordinary build output.
Back it up securely: an update must retain the application ID and signing identity.
Configure signing without checking passwords or key material into source. Record
the APK checksum and signing-certificate SHA-256 in the release notes so users can
verify the artifact. Verify a clean install and an in-place update preserving user
settings on a disposable device. Never uninstall a user’s keyboard to bypass a
certificate mismatch.

A release should include its source tag, build instructions, APK SHA-256,
certificate SHA-256, supported Android/CPU targets, tested configurations, and
known issues. Add an update channel only after this identity is established.

## Inspect an APK

Use `apksigner` from the pinned Android build-tools installation:

```sh
apksigner verify --verbose --print-certs keyboard.apk
shasum -a 256 keyboard.apk
```

A successful signature check only establishes that the APK has a valid signature.
Compare its certificate fingerprint with one published through a trusted maintainer
channel. The expected preview-release fingerprint is published above.

Reproducible APK equality must be tested separately. Do not claim bit-for-bit
reproducibility merely because generated dictionaries and layout assets reproduce.
