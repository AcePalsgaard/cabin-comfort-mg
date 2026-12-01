---
name: play-console
description: Check or change Google Play releases for Cabin Comfort for MG from the CLI (no browser). Use when asked what is on the Play tracks (production, open/beta, closed/alpha, internal), whether a release is live, or to promote/publish a release.
---

# Play Console via CLI

App: `dk.rhea.cabincomfort`. Everything uses the Play Developer API with the service account key
(outside the repo: `%USERPROFILE%\.keys\`, or `PLAY_CREDENTIALS` / `local.properties`). Never print, copy or commit the key.

## Read (no confirmation needed)

- List tracks and releases: `node tools/play/play-tracks.mjs` (read-only; opens and deletes a temporary edit).
- Output: release name, versionCode, status, rollout %.
- Caveat: the API says `completed` even while production is "in review" in Play Console. Review state is only visible in the console.

## Change (always ask Christian first)

- Publish new build to open testing (beta): `.\gradlew publishReleaseBundle` (bump versionCode/versionName and release notes first, see CLAUDE.md). Never `publishBundle`.
- Promote beta to production, no rebuild: `.\gradlew promoteReleaseArtifact --from-track beta --promote-track production`. Staged: add `--user-fraction 0.2`. Ask full or staged before running.
- Check production release notes first: `app/src/main/play/release-notes/{en-GB,da-DK}/production.txt` (max 500 chars).
- After a promote, run the read command to verify, then update the Status section in CLAUDE.md.

## Rules

- Internal and closed testing are not used. Do not promote from them: they hold older builds (internal 1.7, alpha 1.4) and would downgrade.
- Don't commit or push; show the diff and let Christian commit.
