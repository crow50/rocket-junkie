# CI

What runs when. Everything is in `.github/workflows`; the Android and backend workflows are described in
[README.md](../README.md) and [security.md](security.md). Every job runs on a GitHub-hosted runner.

## When things run

Checks run on pull requests, not on pushes: a branch with an open pull request used to run everything twice, and
nothing here deploys from Actions (the Worker is deployed by Cloudflare's Git integration, [cloudflare.md](cloudflare.md)).
A new commit cancels the older run on the same pull request.

| Workflow | When |
|---|---|
| Android (`android.yml`) | a pull request that touches `app/`, the Gradle files, `docs/api.md` or the shared push fixtures; or by hand |
| Backend (`backend.yml`) | a pull request that touches `backend/` or `docs/api.md`; or by hand |
| Gitleaks (`gitleaks.yml`) | every pull request (quick: its commits only); every Sunday (the whole history); or by hand |
| Semgrep (`semgrep.yml`) | every Sunday; or by hand |
| SBOM (`sbom.yml`) | every Sunday; when a release is published; or by hand |

A pull request that changes only documentation therefore runs nothing but the Gitleaks scan. The two unit tests that
read `docs/api.md` (and the backend tests that read it) are why that file is on the Android and Backend lists.

Android and Backend run from a pull request, so the APK to install is the artifact of the newest green run on a pull
request, or of a run started by hand with "Run workflow" on any branch ([README.md](../README.md)). A branch without a
pull request is no longer built on its own. The Android build stamps the pull request's head commit, not the merge
commit, so the commit shown in the app is one that exists in the history.

The full Semgrep scan, the SBOM and the full-history Gitleaks scan are weekly because a rule or an advisory can
change without a commit. Renovate keeps the pinned Semgrep image current (`.github/renovate.json`).
