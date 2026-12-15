# Android releases

CamOverlay publishes signed APKs using stable asset names.

| App | Asset | Android package |
| --- | --- | --- |
| Android TV | `CamOverlay-TV.apk` | `com.local.camoverlay.intercom` |
| Android phone | `CamOverlay-Remote.apk` | `com.local.camoverlay.remote` |

[Open CamOverlay directly in Komi Store](https://komistore.app/app/?repo=pastukhov%2Fcamoverlay) or view the [latest release](https://github.com/pastukhov/camoverlay/releases/latest) on GitHub. Select the APK corresponding to the installed package. In Obtainium, set the APK filter to `CamOverlay-TV\.apk$` or `CamOverlay-Remote\.apk$`.

## Pull requests and branch protection

PRs targeting `main` run both Android test suites and unsigned builds, release checks, and CodeQL for GitHub Actions, Java and Python. Only ready PRs from branches in this repository qualify for automatic merging. The write-enabled job checks the current PR head and branch rules without checking out PR code. GitHub waits for required checks, a current base and resolved conversations. Drafts and fork PRs still receive checks.

From a reviewed checkout, a repository administrator can apply the rules and enable native auto-merge with GitHub CLI and jq.

```bash
bash release/configure-github.sh
```

This creates or replaces the two named rulesets in [main-rules.json](../.github/main-rules.json) and [codex-rules.json](../.github/codex-rules.json) on `pastukhov/camoverlay`. Other rulesets are unchanged. Keep the required job names in sync with the workflows. Use advanced CodeQL setup for this public repository. If the bootstrap PR was opened before the rules were active, rerun **Enable auto-merge** after configuration.

The required **Codex review** job waits up to 30 minutes for the official Codex bot summary on the current head SHA. Only a completed code review with no findings passes. Resolving conversations alone is insufficient. After a push, request `@codex review` if automatic reviews are disabled. After a timeout, rerun failed jobs once the summary appears. The second ruleset enforces this for manual merges and already queued PRs.

## Automatic Android releases

**Prepare Android release** runs on pushes to `main` and every 20 minutes to catch merges that do not trigger a push workflow. Each run selects the oldest first-parent change since the latest published release affecting either Android app's code, resources, assets, manifest, build scripts, remote dependencies or version mapping. Docs, tests and standalone Home Assistant changes do not trigger APK publication.

The workflow increments the patch version and tags that commit directly. Both Android builds already derive their versions from the tag. A workflow dispatch on the tag starts **Build and release Android APKs** because a push made by GitHub Actions may suppress the tag event. Signing remains restricted to the tag environment.

If a build fails, rerun that tag's workflow. If dispatch failed after tag creation, manually run **Prepare Android release** on `main`. Scheduled runs leave a pending tag alone. A tag pointing at another commit stops preparation. For a manual major or minor release, push an increasing stable tag on the reviewed main commit before automatic preparation starts.

On this fork, the workflow runs both test suites, builds both APKs, and signs them with the existing TV and phone certificates. It verifies the package IDs, versions, certificates and checksums, then uploads both APKs, `SHA256SUMS` and `revision.txt` to a draft. The release becomes public after the workflow verifies the uploaded files. Rerunning the workflow can finish an interrupted draft or verify an existing public release. Branch builds produce unsigned APK artifacts for testing.

## Versioning

Both APKs derive Android `versionName` from the tag without its leading `v`. The common `versionCode` is `MAJOR * 1000000 + MINOR * 1000 + PATCH`. Tag `v1.3.2` gives version `1.3.2` and code `1003002`. Minor and patch must be at most 999, and the code must be at most 2100000000. Rebuilding the same tag produces the same version metadata. The published `v1.3.0` uses its original version codes 113 and 2. New release tags must be newer than `v1.3.0`.

## Signing environment

The fork uses the GitHub Actions environment `android-release`, scoped to tags matching `v*`. Configure these environment secrets before enabling publication in another repository, and adjust the repository check in the workflow.

| Secret | Value |
| --- | --- |
| `CAMOVERLAY_TV_KEYSTORE_BASE64` | Base64-encoded existing TV keystore |
| `CAMOVERLAY_TV_KEYSTORE_PASSWORD` | TV keystore password |
| `CAMOVERLAY_REMOTE_KEYSTORE_BASE64` | Base64-encoded existing phone keystore |
| `CAMOVERLAY_REMOTE_KEYSTORE_PASSWORD` | Phone keystore password |

Keep trusted backups of both keystores. The workflow loads them only in the signing step and verifies their certificate fingerprints before publication. For local signing, export the key paths and passwords as documented in [TV build](../android/README.md) and [phone build](../remote/README.md). Run `release/sign-apks.sh <artifact-dir> <tag> <full-reviewed-sha> <new-output-dir>` with the unsigned artifact from that tag.

## PR quality checks

The required **Release checks** job runs actionlint and ShellCheck, requires immutable references for external workflow actions and reusable workflows, scans the PR commit range with Gitleaks, checks whitespace and runs Ruff. It checks JSON keys, Home Assistant translation placeholders and service options, and validates MQTT v2 examples against the published schemas. If a credential is committed, revoke it and remove it from the PR history.

**Build and test both APKs** checks the packaged permission lists, launcher, debug flag, archive integrity and alignment. It signs disposable copies with a temporary key and verifies both signatures. Production keys stay in the tag-only signing environment. When intentionally changing permissions, explain the need in the PR and update the corresponding sorted `aapt dump permissions` output under `release/tests`.
