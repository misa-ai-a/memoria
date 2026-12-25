# Memoria

A gallery for photos and videos on Android, built for one hand and a slow phone.

Memoria is a fork of [Aves](https://github.com/deckerst/aves). It keeps that
project's engine, its format support and its editor, and rebuilds the surface:
one design language, three switchable looks, and settings that change the app
rather than sitting in a list.

## What it does

- Browses photos and videos from the device, grouped by day, with albums,
  folders, favourites, a bin and search.
- Opens photos and videos in a viewer with zoom, and videos with playback.
- Edits in place: crop, rotate, mirror, filters, draw, blur, text, compress and
  upscale, with undo and redo.
- Backs up to a server you own (Immich, Nextcloud, ownCloud, WebDAV, SMB, SFTP).
- Themes itself: light, auto or dark, an AMOLED black mode, an accent colour,
  and three complete styles (Editorial, Glass, Compact) that can be switched
  while the app is running.

## What is finished, and what is not

Finished means seen working in a build, not written.

| Area | State |
| --- | --- |
| Photo grid, day grouping, thumbnails | working |
| Editor entry points and tool row | working |
| Settings list, Appearance page | working |
| Theme, accent, AMOLED, styles | wired live; styles still being polished screen by screen |
| Albums, search, viewer, video player | inherited and working; being restyled |
| Cloud backup upload | works against a test server; restore not yet exercised |
| In-app updater | not built yet |
| Crash reporting | not configured in this build |
| Small screens (dialogs, sheets, empty states) | not yet given the three styles |
| Internal Dart package name | still `aves`; invisible to users, renaming every import is deferred |
| Launcher icon and in-app logo | still the upstream artwork; replaced once the new mark is chosen |

The honest summary: the engine is mature because it comes from Aves; the surface
is being rebuilt and most screens have not yet been walked in every style.

## Building

You need Flutter (stable, 3.50.x) and the Android SDK.

```sh
flutter pub get
flutter build apk --release --target-platform android-arm64 --flavor izzy
```

The release build is signed with the project keystore, and the CI verifies the
signing certificate fingerprint before it publishes anything.

## Continuous integration, and why it is not here

The build and the screenshot runs use GitHub Actions on a public mirror of this
repository, `misa-ai-a/memoria`: a public repository gets unlimited Actions
minutes on the free plan and a private one spends the owner's quota, so the
mirror is public and this repository is the source of truth.
This repository is the source of truth; the mirror only runs the workflow in
`.github/workflows/android.yml` against the same commits. Nothing about the app
depends on the mirror.

The workflow has three jobs that matter:

- `analyze` - the compile gate, about two minutes. It can run alone.
- `apk` - builds and signs the release, checks the certificate and the version
  code, and optionally publishes a release.
- `compare` - boots two emulators, walks the app screen by screen in a release
  build and stores the frames, so a change can be looked at rather than assumed.

A capture run is never started on a commit that has not passed `analyze` first.

## Checking

`docs/CHECK-MATRIX.md` is the list every pass is walked against: 51 screens and
states crossed with the three styles, 153 rows. Three consecutive passes with
zero failures is what "done" means here, and a single defect resets the count.

Every change here follows the four rules in `coding-guidelines/SKILL.md`, taken
from github.com/multica-ai/andrej-karpathy-skills.

## Releases

Releases are GitHub releases with an APK asset. Every release installs over the
previous one: the application id is unchanged, it is signed with the same key,
and the version code is strictly higher. Never uninstall to update - the app's
bin and its contents live in app storage.

## Licence and attribution

Memoria is distributed under the BSD 3-Clause licence, the same licence as the
project it comes from. The original copyright notice is kept in `LICENSE`, and
`NOTICE` states what this project is and what it is built on. The About screen
links to both this repository and the upstream project.
