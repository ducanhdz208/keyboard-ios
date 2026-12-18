# Public source publication

This directory is the publication candidate. It is a source snapshot with a fresh
history, not a branch intended to be merged back over private development.

## Prepared

- GPL-3.0-only default license; component licenses and notices preserved.
- Dictionary binaries and editable wordlists pinned to the same OpenBoard commit.
- Unlicensed Portuguese patch excluded and replaced with the OpenBoard version.
- Reference screenshots, tracing scripts and extracted artwork excluded.
- Programmatic keyboard geometry and Inter labels; generated assets reproducible.
- Privacy, contribution, security, build and architecture documentation.
- Bundled license viewer, accessible offline from application settings.
- Separate debug application ID for side-by-side testing.
- CI checks for provenance, public-tree hygiene, generated assets, unit tests,
  lint and instrumentation.

## Publication and follow-up

1. Review the published snapshot and [validation evidence](VALIDATION.md).
2. The public repository is https://github.com/ducanhdz208/keyboard-ios. It is based on
   https://github.com/Yxonyx/ios-keyboard-for-android by Yxonyx and starts with a fresh history.
3. Private vulnerability reporting is not enabled yet; see [SECURITY.md](../SECURITY.md).
4. The original project's two-job CI and seven-job compatibility workflow passed; see the
   exact commits, configurations and counts in [validation evidence](VALIDATION.md). The
   same workflows have not run on this repository yet.

Public source may be released as a development preview. Full accessibility, broader correction accuracy measurement,
offline speech and a stable release remain separate product work. No signed APK
has been published from this repository yet; see [release verification](RELEASE.md).
An unsigned build artifact is not a signed maintainer APK.
