# Fork workflow

Create each feature branch from the upstream base, using the `codex/` prefix. Keep each branch independently reviewable and push it to the personal fork for upstream pull requests. Merge feature branches into the fork's `main` so the personal build includes them together. Keep personal signing, release versions, and download publication configuration on `main` rather than in upstream feature PRs.

Keep `upstream` pointing at `an1ndra/Messages` and `origin` at `CamilleHbp/Messages`. Fetch upstream updates, integrate them into `main`, and rebase unpublished feature work as needed. Do not force-push published feature branches without authorization. The scripts submodule follows matching branch names in `CamilleHbp/Messages-scripts`; publish its commits before updating app pointers.

Every UI feature includes JVM tests, a rerunnable emulator regression, and before/after captures using synthetic messages. Build and verify both APK variants after final Android input changes. Publish qualifying combined releases to the shared download site. Do not install on a physical phone unless requested.

Use three numeric components for every public Messages version (`X.Y.Z`, for example `1.0.31`). Increment the patch number for routine releases. Derive Android `versionCode` as `X * 1_000_000 + Y * 1_000 + Z`. Pad the minor and patch components to three digits each in the code only. For example, `1.0.32` gives `1000032`. Increase the public version for each release, rolling `1.0.999` to `1.1.0` and `1.999.999` to `2.0.0`. Verify that the result exceeds previously distributed codes, including the live catalogue, and fits platform limits. Never increment the code independently. Only the download catalogue ID combines the version and build code.
