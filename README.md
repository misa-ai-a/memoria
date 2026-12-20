# Memoria

An Android gallery: browse, search, edit, and keep a copy of your photos, without an account and
without anything leaving the phone unless you ask it to.

Built for a 4 GB Android 9 phone and up. No heavy frameworks, no native libraries, and no
machine learning of any kind - there is no face grouping, no scene detection, no "enhance", and
nothing is sent anywhere to be analysed.

## What it does

- **Gallery** - day-sectioned grid, albums, favourites, search by name, album or date, and a map
  of the places you have taken photos.
- **Viewer** - pinch zoom and pan, swipe between photos, video playback, details, and a share sheet.
- **Editor** - crop, straighten, rotate, filters, markup, and text, saved as a new copy.
- **Video** - trim and compress, with a filmstrip you drag.
- **Compress** - target a size, choose JPEG, WebP or PNG, strip metadata, with a before/after
  slider showing the real output before you commit.
- **Upscale** - a larger copy with the same pixels, with an honest note about what that does and
  does not add.
- **Collage** - eight layouts, canvas ratios, background, spacing and corner radius.
- **Trash** - a real recycle bin, 30 days by default, restore or delete permanently.
- **Vault** - a PIN-locked folder whose files are encrypted on disk.
- **Backup** - optional, to a private Hugging Face dataset you own, encrypted with a passphrase
  you set.
- **Logs** - everything the app did, readable and shareable from Settings, and a crash screen that
  shows what went wrong instead of the app closing silently.

Four themes, each in dark and light.

## Building

You need a JDK (17), the Android SDK build-tools and platform 34, and a signing keystore of your
own. There is no Gradle; the build is a single script.

```
export KEYSTORE_PATH=/path/to/your.jks   # must live outside this tree
export KEYSTORE_PASS=…                   # store password
export KEY_ALIAS=…                       # key alias inside it
export KEY_PASS=…                        # optional, when it differs from the store password

VCODE=1 VNAME=1.0.0 ./build.sh
```

`build.sh` reads the SDK from `~/android` and the JDK from `~/jdk`; adjust those paths at the top
if yours differ. It fails loudly if any of the three signing variables is missing - the signing
material is deliberately never part of this tree.

To make your own keystore:

```
keytool -genkeypair -keystore my-release.jks -alias memoria \
  -keyalg RSA -keysize 2048 -validity 10950
```

Keep that file and its password out of version control. Anyone who has both can sign an update
that installs over yours.

## Layout

```
src/com/divya/memoria/   the app: activities, views, stores, and the save paths
res/                     drawables, strings, styles
AndroidManifest.xml      components and permissions
build.sh                 aapt2 + javac + d8 + apksigner
```

## Notes

- Minimum Android 9 (API 28) in practice; the manifest allows API 24.
- Nothing is uploaded unless cloud backup is switched on, and then only encrypted, to a dataset
  the user owns.
- The app keeps its own log in private storage; nothing in it is personal beyond device model and
  the operations performed.
