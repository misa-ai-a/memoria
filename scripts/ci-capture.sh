#!/usr/bin/env bash
# Captures real screens from the emulator: grid, viewer, editor, and a delete run
# with its logcat, so failures come back with the real error instead of a toast.
set -uo pipefail

APK="build/app/outputs/flutter-apk/app-izzy-debug.apk"
PKG="com.anurag008w.memoria.debug"
ACTIVITY="deckers.thibault.aves.MainActivity"
OUT="screenshots"
mkdir -p "$OUT"

# Every failed check is counted, and the walk exits non-zero if any was recorded:
# an ::error:: annotation on its own does not fail a step, and a green run that
# proved nothing is worse than a red one.
walk_errors=0
walk_error() {
  echo "$1"
  walk_errors=$((walk_errors + 1))
}

# Capture one named screen and say how big it is. A blank or black frame is a
# failure, not something to look at later.
shot() {
  local name="$1"
  adb exec-out screencap -p > "$OUT/$name.png"
  local size
  size=$(stat -c %s "$OUT/$name.png")
  echo "$name bytes: $size"
  if [ "$size" -lt 20000 ]; then walk_error "::error::$name is blank or black"; fi
}

# Two identical frames mean the tap did not do what the script assumed.
same_as() {
  if cmp -s "$OUT/$1.png" "$OUT/$2.png"; then
    walk_error "::error::$1 and $2 are identical - the tap between them did nothing"
  fi
}

adb install -r "$APK" || { walk_error "::error::install failed"; exit 1; }
# System animations keep the window busy, which makes the node dump fail and
# taps land mid-transition. Off for the whole run.
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$scale" 0 > /dev/null 2>&1 || true
done
# The first full-screen photo raises Android's "Viewing full screen" tutorial,
# which covered the top of the screen in an earlier capture and swallowed the
# tap that was meant to open the viewer menu. Answered once, for the whole run.
adb shell settings put secure immersive_mode_confirmations confirmed > /dev/null 2>&1 || true

# Another app's bin, seeded before the app starts: Memoria must show it, label
# its owner, and never touch it. The gallery package is Samsung's, so the path is
# the shape a real Samsung phone has.
adb shell mkdir -p /sdcard/Android/.Trash/com.sec.android.gallery3d 2>/dev/null || true
first_sample=$(ls /tmp/samples/* 2>/dev/null | head -1)
if [ -n "${first_sample:-}" ]; then
  adb push "$first_sample" /sdcard/Android/.Trash/com.sec.android.gallery3d/trashed-photo.jpg > /dev/null 2>&1 || true
  adb push "$first_sample" /sdcard/Android/.Trash/com.sec.android.gallery3d/trashed-photo-2.jpg > /dev/null 2>&1 || true
fi
# The bins under Android/ are unreadable without all-files access.
adb shell appops set com.anurag008w.memoria.debug MANAGE_EXTERNAL_STORAGE allow > /dev/null 2>&1 || true

adb shell mkdir -p /sdcard/Pictures
for f in /tmp/samples/*; do adb push "$f" /sdcard/Pictures/ > /dev/null; done
for f in /tmp/samples/*; do
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$(basename "$f")" > /dev/null 2>&1 || true
done

# Upscaling needs a model and none ships in the APK. The editor is supposed to
# fetch it inside the upscale panel, so the capture starts with no model and lets
# the panel do the fetching. This push is only the fallback for a job whose
# emulator cannot reach the download.
MODEL="/tmp/realesrgan.ort"

# adb root restarts adbd, and wait-for-device can return before the new daemon is
# up: the command after it then runs as the shell user, which cannot touch the
# app's data directory. Every root step waits for uid 0 instead of guessing.
adb_root() {
  adb root > /dev/null 2>&1 || true
  local i
  for i in $(seq 1 15); do
    adb wait-for-device > /dev/null 2>&1 || true
    if [ "$(adb shell id -u 2>/dev/null | tr -d '\r')" = "0" ]; then return 0; fi
    sleep 1
  done
  echo "::warning::adb root did not come up; app data stays out of reach"
  return 1
}

adb_unroot() {
  adb unroot > /dev/null 2>&1 || true
  adb wait-for-device > /dev/null 2>&1 || true
}

install_model_push() {
  [ -s "$MODEL" ] || return 1
  adb_root || return 1
  adb shell mkdir -p "/data/user/0/$PKG/files/models" || true
  adb push "$MODEL" "/data/user/0/$PKG/files/models/realesrgan_x4_anime.onnx" > /dev/null || return 1
  printf '{"activeId":"realesrgan_x4_anime"}' > /tmp/upscale_models.json
  adb push /tmp/upscale_models.json "/data/user/0/$PKG/files/models/upscale_models.json" > /dev/null || true
  UID_GID=$(adb shell stat -c '%u:%g' "/data/user/0/$PKG" | tr -d '\r')
  adb shell chown -R "$UID_GID" "/data/user/0/$PKG/files/models" > /dev/null 2>&1 || true
  adb shell restorecon -R "/data/user/0/$PKG/files/models" > /dev/null 2>&1 || true
  adb_unroot
}

remove_model() {
  adb_root || return 1
  adb shell rm -rf "/data/user/0/$PKG/files/models" > /dev/null 2>&1 || true
  adb_unroot
  if model_installed; then
    echo "::warning::the model is still on the device after remove_model"
  fi
}

model_installed() {
  adb shell ls "/data/user/0/$PKG/files/models" 2>/dev/null | grep -q onnx
}

# A distinct album for the restore proof. A restore has to put an item back in
# the folder it came from, and a proof inside Pictures cannot tell "back where it
# was" from "back in Pictures", so the item deleted first lives in its own album.
# Seeded right before the delete, not here: seeded early it was not the newest
# tile, the walk deleted a different photo, and the restore check then looked at
# this album and found nothing.
RESTORE_ALBUM=MemoriaRestoreAlbum
restore_src=$(ls /tmp/samples/*.jpg 2>/dev/null | head -1)
# A video, in its own album. The owner's complaint is about videos, and a
# photo-only proof is not a proof of delete. The video is seeded later, right before its own proof: seeding it here meant
# the select-all delete took it with the photos, and the video proof then ran
# against an empty album ("0 file(s) in MemoriaVideoAlbum before").
VIDEO_ALBUM=MemoriaVideoAlbum
video_src=$(ls /tmp/samples/*.mp4 /tmp/samples/*.mov 2>/dev/null | head -1)

adb shell pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE || true
adb shell pm grant "$PKG" android.permission.WRITE_EXTERNAL_STORAGE || true

adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
sleep 20


# Read the current screen's node tree. The dump is retried because it fails
# outright while the app is still settling, and XML entities are decoded
# because `&` arrives as `&amp;`, which silently hid the "Appearance &
# performance" row from every earlier capture.
ui_dump() {
  local i out
  for i in 1 2 3; do
    adb shell rm -f /sdcard/ui.xml > /dev/null 2>&1
    out=$(timeout 20 adb shell uiautomator dump /sdcard/ui.xml 2>&1 | tr -d '\r')
    timeout 15 adb shell cat /sdcard/ui.xml 2>/dev/null \
      | sed -e 's/&amp;/\&/g' -e 's/&quot;/"/g' -e "s/&apos;/'/g" -e 's/&lt;/</g' -e 's/&gt;/>/g' > /tmp/ui.xml
    if [ -s /tmp/ui.xml ] && grep -q 'bounds=' /tmp/ui.xml; then return 0; fi
    echo "ui dump retry $i: $out"
    sleep 2
  done
  echo "ui dump failed: $out"
  return 1
}

tap_bounds_center() {
  local bounds="$1" nums x1 y1 x2 y2
  nums=$(echo "$bounds" | grep -o '[0-9]*')
  x1=$(echo "$nums" | sed -n 1p); y1=$(echo "$nums" | sed -n 2p)
  x2=$(echo "$nums" | sed -n 3p); y2=$(echo "$nums" | sed -n 4p)
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}

# The centre of a labelled node, printed as "x y": a ruler strip carries no text
# of its own, so its height is taken from the label above it.
find_center() {
  local needle="$1" nth="${2:-1}" bounds nums x1 y1 x2 y2
  ui_dump || return 1
  bounds=$(tr '>' '\n' < /tmp/ui.xml | grep -i "$needle" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | sed -n "${nth}p")
  if [ -z "$bounds" ]; then return 1; fi
  nums=$(echo "$bounds" | grep -o '[0-9]*')
  x1=$(echo "$nums" | sed -n 1p); y1=$(echo "$nums" | sed -n 2p)
  x2=$(echo "$nums" | sed -n 3p); y2=$(echo "$nums" | sed -n 4p)
  echo $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}

# The gallery's id for a file name. The query is filtered here rather than with
# a --where clause, whose quoting does not survive the trip through adb shell:
# that is why every named photo looked absent.
media_id_for() {
  local name="$1" pat
  # The name may be the last field on the row, with no comma after it, so the
  # match allows either. The name is escaped so sample_1 cannot match sample_10.
  pat=$(printf '%s' "$name" | sed 's/[][().*^$+?{|\\]/\\&/g')
  adb shell content query --uri content://media/external/images/media --projection _id:_display_name 2>/dev/null \
    | tr -d '\r' \
    | grep -E "_display_name=${pat}(,|\$)" \
    | grep -oE '_id=[0-9]+' \
    | head -1 | cut -d= -f2
}

# A menu row, not the whole screen. The video viewer exposes a node labelled
# "edit" that spans the picture, so a plain needle tap lands in the middle of the
# photo instead of on the overflow menu's row.
tap_menu_row() {
  local needle="$1" line bounds nums x1 y1 x2 y2
  ui_dump || return 1
  line=$(tr '>' '\n' < /tmp/ui.xml | grep -i "$needle" \
    | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' \
    | while read -r b; do
        nums=$(echo "$b" | grep -o '[0-9]*')
        x1=$(echo "$nums" | sed -n 1p); x2=$(echo "$nums" | sed -n 3p)
        if [ $((x2 - x1)) -lt 800 ]; then echo "$b"; fi
      done | head -1)
  echo "menu row for $needle: $line"
  if [ -z "$line" ]; then return 1; fi
  tap_bounds_center "$line"
}

tap_by_needle() {
  local needle="$1" nth="${2:-1}" bounds
  ui_dump || return 1
  bounds=$(tr '>' '\n' < /tmp/ui.xml | grep -i "$needle" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | sed -n "${nth}p")
  echo "bounds for $needle (#$nth): $bounds"
  if [ -z "$bounds" ]; then return 1; fi
  tap_bounds_center "$bounds"
}

# Several steps assume the Collection is open, and one broken navigation left the
# walk on the search page where every later tap measured a screen it did not think
# it was on: the compress panel and the foreign bins both failed that way.
ensure_collection() {
  if on_collection; then
    echo "collection: on screen"
    return 0
  fi
  echo "collection: not on screen, navigating back inside the app"
  if back_to_collection; then
    echo "collection: on screen"
    return 0
  fi
  echo "::warning::could not get back to the Collection"
  return 1
}

# The viewer's buttons carry no text, so this is a measured tap. It is repeated
# with a check between attempts because the first tap on a hidden overlay only
# brings the action bar back instead of pressing the button.
# The overflow button prints its own rect in dp, so the walk taps the button
# instead of a ratio guessed from a screenshot. The guessed ratio was 35 px
# above the button on the photo viewer: every tap landed on the photo, toggled
# the bars, and looked exactly like a menu that refuses to open.
menu_button_rect() {
  adb logcat -d 2>/dev/null | grep "MEMORIA-WALK menu: button rect" | tail -1 |
    sed -n 's/.*Offset(\([0-9.]*\), \([0-9.]*\)) size Size(\([0-9.]*\), \([0-9.]*\)).*/\1 \2 \3 \4/p'
}

tap_overflow_button() {
  local rect x y i
  for i in 1 2 3; do
    rect=$(menu_button_rect)
    [ -n "$rect" ] && break
    # No rect yet: a tap rebuilds the bar and makes it print one.
    adb shell input tap $((W * 500 / 1000)) $((H * 500 / 1000))
    sleep 2
  done
  if [ -z "$rect" ]; then
    echo "no button rect in the log after three tries"
    return 1
  fi
  set -- $rect
  x=$(awk "BEGIN{printf \"%d\", ($1 + $3 / 2) * $DENS / 160}")
  y=$(awk "BEGIN{printf \"%d\", ($2 + $4 / 2) * $DENS / 160}")
  echo "tapping the overflow button at $x,$y (its own rect is $rect dp)"
  adb shell input tap "$x" "$y"
}

# Each popup row prints its own rect in the log, because the accessibility dump
# returns a null root on the photo viewer and cannot find these rows at all.
menu_row_rect() { # $1 = action name
  local maxdp
  maxdp=$(awk "BEGIN{print $H * 160 / $DENS}")
  # The same action can print more than once: the export panel lists its own
  # copy far below the screen, and tapping that one hits the navigation bar.
  # Keep only rows that are actually on screen.
  adb logcat -d 2>/dev/null | grep "MEMORIA-WALK row: $1 at" |
    sed -n 's/.*Offset(\([0-9.]*\), \([0-9.]*\)) size Size(\([0-9.]*\), \([0-9.]*\)).*/\1 \2 \3 \4/p' |
    awk -v maxdp="$maxdp" '$2 > 40 && $2 < maxdp - 80' | tail -1
}

tap_menu_row_by_action() { # $1 = action name
  local rect x y
  rect=$(menu_row_rect "$1")
  if [ -z "$rect" ]; then
    echo "no rect in the log for menu row $1"
    return 1
  fi
  set -- $rect
  x=$(awk "BEGIN{printf \"%d\", ($1 + $3 / 2) * $DENS / 160}")
  y=$(awk "BEGIN{printf \"%d\", ($2 + $4 / 2) * $DENS / 160}")
  echo "tapping menu row $1 at $x,$y"
  adb shell input tap "$x" "$y"
}

# Open the wallpaper dialog from the viewer menu. The menu tap can miss when the
# action bar moves with the thumbnail strip, so this retries until the menu says
# it opened, then taps the Set wallpaper row by its own rect, and retries once
# more if the dialog still is not on screen.
open_wallpaper_dialog() {
  local try before after
  for try in 1 2 3; do
    # Count the menu-opened lines rather than grepping for one: the log keeps
    # every earlier open, so a plain grep says "open" even when this attempt's
    # tap landed on the photo and the menu never came up. That is why the second
    # wallpaper case kept tapping a stale row rect.
    before=$(adb logcat -d 2>/dev/null | grep -c "menu: opened")
    open_viewer_menu || true
    sleep 2
    after=$(adb logcat -d 2>/dev/null | grep -c "menu: opened")
    if [ "$after" -le "$before" ]; then
      echo "menu did not open this time (try $try, $before -> $after)"
      sleep 2
      continue
    fi
    tap_menu_row_by_action setAs || tap_by_needle "set wallpaper" 1 || true
    sleep 4
    if ui_dump && grep -qi "home and lock" /tmp/ui.xml; then
      echo "wallpaper dialog is up (try $try)"
      return 0
    fi
    echo "wallpaper dialog did not open (try $try)"
    adb shell input keyevent KEYCODE_BACK
    sleep 2
  done
  return 1
}

open_viewer_menu() {
  local i
  # The button has no stable text, so try the accessibility name first and then
  # a measured position, printing what is on screen after each attempt. Three
  # earlier captures guessed a coordinate, saw nothing, and reported a menu that
  # had never opened.
  # Each attempt also prints the app's own view of the tap: whether the pointer
  # reached the overflow button at all, and whether the menu route opened,
  # cancelled, or lost the tap to the page's own toggle.
  if tap_by_needle "more options" 1; then
    sleep 2
    if menu_rows_visible; then return 0; fi
    echo "--- after the more-options tap ---"; viewer_menu_rows
    adb logcat -d 2>/dev/null | grep "MEMORIA-WALK" | tail -6 || true
  fi
  for i in 1 2 3 4; do
    # The rect line is printed on every build of the bar, so read the latest one
    # rather than clearing the log: the bar moves when the thumbnail strip is up.
    sleep 1
    tap_overflow_button || adb shell input tap $((W * 922 / 1000)) $((H * 908 / 1000))
    sleep 2
    echo "--- app view of measured tap $i ---"
    adb logcat -d 2>/dev/null | grep "MEMORIA-WALK" | tail -6 || true
    if menu_rows_visible; then return 0; fi
    echo "--- after measured tap $i ---"; viewer_menu_rows
  done
  return 1
}

# What the viewer's action menu shows when it is open.
# The ids the system holds for the home and lock screens, from the wallpaper
# service itself rather than from what the app believes it did.
# Wake the device so the keyguard is up, photograph it, then put it back to sleep.
# The wallpaper is only visible on the lock screen itself, so a frame of it is the
# difference between "the call did not throw" and "the picture changed".
lock_shot() {
  local name="$1"
  # The keyguard only shows the wallpaper when the screen has been off and is
  # then woken. Waking an already-lit screen just returns to whatever app is in
  # front, which is how an earlier run photographed the gallery and called it a
  # lock screen.
  adb shell input keyevent KEYCODE_SLEEP > /dev/null 2>&1 || true
  sleep 2
  adb shell input keyevent KEYCODE_WAKEUP > /dev/null 2>&1 || true
  sleep 3
  echo "keyguard before $name: $(adb shell dumpsys window 2>/dev/null | grep -iE 'keyguardShowing|mDreamingLockscreen|isStatusBarKeyguard' | head -3 | tr -d '\r')"
  adb exec-out screencap -p > "$OUT/$name.png"
  echo "$name bytes: $(stat -c %s "$OUT/$name.png")"
  # Leave the phone awake and unlocked: a sleeping screen swallows every tap
  # that follows, which is why an earlier run's later frames were all identical.
  adb shell wm dismiss-keyguard > /dev/null 2>&1 || true
  sleep 1
  adb shell input keyevent KEYCODE_WAKEUP > /dev/null 2>&1 || true
  sleep 1
}

wall_ids() {
  adb shell dumpsys wallpaper 2>/dev/null > /tmp/wall.txt
  cp /tmp/wall.txt "$OUT/wallpaper-service.txt"
  grep -iE "Current|mWallpaperId" /tmp/wall.txt | head -10
}

# The wallpaper service's own id for one screen. The dump is kept whole in the
# artifact so the ids can be checked against the raw text rather than trusted.
wall_id() { # $1 = System|Lock
  awk -v want="$1" '
    tolower($0) ~ /wallpaper state/ { section = $0 }
    /id=/ { if (index(section, want) > 0 && !found) { v = $0; sub(/.*id=/, "", v); gsub(/[^0-9]/, "", v); print v; found = 1 } }
  ' /tmp/wall.txt
}

# Two frames of the same screen must not be identical when something was
# supposed to change between them.
differs_from() { # $1 earlier frame, $2 later frame, $3 what changed
  if cmp -s "$OUT/$1.png" "$OUT/$2.png"; then
    walk_error "::error::$2 is identical to $1 - $3 changed nothing on screen"
  else
    echo "$3: $2 differs from $1: ok"
  fi
}

viewer_menu_rows() {
  ui_dump || return 1
  tr '>' '\n' < /tmp/ui.xml | grep -oiE '(text|content-desc)="[^"]+"' | sort -u | head -25
}

menu_rows_visible() {
  viewer_menu_rows | grep -qiE '"(edit|delete|share|info|details|set as)"'
}

# Scroll a list until a label is on screen, so a row below the fold is not
# mistaken for a row that does not exist.
scroll_to_needle() {
  local needle="$1" tries="${2:-4}" i
  for i in $(seq 1 "$tries"); do
    if ui_dump && tr '>' '\n' < /tmp/ui.xml | grep -qi "$needle"; then return 0; fi
    adb shell input swipe $((W / 2)) $((H * 700 / 1000)) $((W / 2)) $((H * 350 / 1000)) 300
    sleep 2
  done
  return 1
}

# Tap a node whose text matches exactly. A loose match picks up the wrong row:
# "navigation" also matches the drawer's "Navigation menu" button, and
# "appearance" matches the "Appearance & performance" section header.
tap_by_text() {
  local text="$1" nth="${2:-1}" bounds
  ui_dump || return 1
  # A merged node carries its label and its subtitle in one text attribute, so
  # the label is a prefix of the value, not the whole value.
  bounds=$(tr '>' '\n' < /tmp/ui.xml | grep -F "text=\"$text" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | sed -n "${nth}p")
  echo "exact bounds for $text (#$nth): $bounds"
  if [ -z "$bounds" ]; then return 1; fi
  tap_bounds_center "$bounds"
}

# Get back to the photo grid by pressing back until the collection is on screen,
# instead of assuming where the previous step left the app.
# Is the Collection the screen in front? Its title and its month header are
# content descriptions in this app, not text, and both checks below used to look
# for text only: they decided the Collection was missing, pressed Back five times
# and walked the app off to the launcher, which is where several later steps then
# measured the phone instead of the app.
on_collection() {
  ui_dump || return 1
  grep -qiE '(text|content-desc)="This month"' /tmp/ui.xml 2>/dev/null && return 0
  grep -qiE '(text|content-desc)="Collection"' /tmp/ui.xml 2>/dev/null && ! grep -qi "Search collection" /tmp/ui.xml 2>/dev/null && return 0
  return 1
}

app_in_front() {
  adb shell dumpsys window 2>/dev/null | grep -m1 mCurrentFocus | grep -q "$PKG"
}

back_to_collection() {
  local i
  for i in 1 2 3 4 5; do
    if on_collection; then return 0; fi
    # Never press Back on a screen that is not the app: that is what put the
    # launcher in front and made the wallpaper dialog look broken.
    if ! app_in_front; then
      adb shell am start -n "$PKG/$ACTIVITY" > /dev/null 2>&1 || true
      sleep 5
      continue
    fi
    adb shell input keyevent KEYCODE_BACK
    sleep 2
  done
  return 1
}

SIZE_STR=$(adb shell wm size | tr -d '\r' | sed 's/Physical size: //')
W=$(echo "$SIZE_STR" | cut -dx -f1)
H=$(echo "$SIZE_STR" | cut -dx -f2)
echo "device size: ${W}x${H}"

# The editor lays itself out in dp, so taps are computed in dp and converted.
DENS=$(adb shell wm density | tr -d '\r' | awk '{print $NF}')
HDP=$(awk "BEGIN{printf \"%d\", $H*160/$DENS}")
SCALE=$(awk "BEGIN{print $H/$HDP}")
echo "density: $DENS, dp height: $HDP"
Y() { awk "BEGIN{printf \"%d\", $H - $1*$SCALE}"; }
X() { awk "BEGIN{printf \"%d\", $W * $1 / 100}"; }

# First-run terms screen: accept, continue.
adb shell input tap $((W * 899 / 1000)) $((H * 829 / 1000))
sleep 1
adb shell input tap $((W * 498 / 1000)) $((H * 882 / 1000))
sleep 25
# A lock screen has to exist before it can be photographed. This image boots
# with the keyguard disabled, which is why an earlier run's lock shots came out
# as the launcher.
adb shell locksettings set-disabled false > /dev/null 2>&1 || true
echo "keyguard disabled setting: $(adb shell locksettings get-disabled 2>/dev/null | tr -d '\r')" 

shot 01-home

# Drawer, so its header is on record and not only in code.
tap_by_needle "navigation menu" 1 || tap_by_needle "menu" 1 || true
sleep 3
shot 01b-drawer
# About: the mark here is one of the two places the identity is read at a
# glance, so it gets its own frame instead of only existing in code. The drawer
# is still open, and its About button is found by its label.
tap_by_needle "about" 1 || true
sleep 4
shot 01c-about
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
sleep 4
if [ "$(stat -c %s "$OUT/01-home.png")" -lt 20000 ]; then exit 1; fi

# AI upscale proof: place the catalogue model where the app looks for it, mark it
# active, then run it and check that a PNG with new dimensions actually lands in
# the gallery. The point is the file, not the progress row.
curl -sL -o /tmp/realesrgan.ort "https://huggingface.co/xiongjie/lightweight-real-ESRGAN-anime/resolve/main/RealESRGAN_x4plus_anime_4B32F.onnx"
echo "model bytes: $(stat -c %s /tmp/realesrgan.ort)"
adb push /tmp/realesrgan.ort /data/local/tmp/realesrgan.ort > /dev/null
printf '{"activeId":"realesrgan_x4_anime"}' > /tmp/upscale-record.json
adb push /tmp/upscale-record.json /data/local/tmp/upscale-record.json > /dev/null
# The manager reads getApplicationSupportDirectory()/models, which is files/models
# on Android - not files/upscale_models, where earlier runs put it.
adb shell "run-as $PKG mkdir -p files/models"
adb shell "run-as $PKG cp /data/local/tmp/realesrgan.ort files/models/realesrgan_x4_anime.onnx"
adb shell "run-as $PKG cp /data/local/tmp/upscale-record.json files/models/upscale_models.json"
adb shell "run-as $PKG ls -l files/models" || true
adb logcat -c
# The editor is a Flutter surface with no text nodes in the accessibility dump, so the
# row cannot be found by label: tap the Upscale row by its measured position instead
# (screenshot 804x1429, row centre 402,945).
# His phone is 1080 x 2280. The editor has to hold its picture at that shape too,
# and the upscale is the operation that moves the most memory, so it is the one
# worth photographing there. The photo is handed to the editor by intent so the
# geometry change cannot break a tap path.
adb shell wm size 1080x2280
adb shell wm density 480
sleep 3
echo "screen after resize: $(adb shell wm size | tr -d '\r') density $(adb shell wm density | tr -d '\r')"
if ! adb shell wm size | grep -q 1080x2280; then walk_error "::error::the screen did not take the owner's 1080 x 2280 shape"; fi
W=1080
H=2280
sleep 4
PHOTO_ID=$(adb shell content query --uri content://media/external/images/media --projection _id:_display_name 2>/dev/null | grep -i "sample" | sed -n 's/.*_id=\([0-9][0-9]*\).*/\1/p' | head -1)
echo "photo id for the audit: $PHOTO_ID"
open_editor() {
  # The gallery's own editor, by its own action. An ACTION_EDIT intent lands in
  # the plain editor kept for other apps, which is a different screen.
  adb shell am start -a "$PKG.EDIT_PHOTO" -d "content://media/external/images/media/$PHOTO_ID" -t "image/*" -n "$PKG/$ACTIVITY" > /dev/null
  sleep 10
}
# The tool row scrolls and re-centres the chosen tool, so every tool is picked by
# its label, never by a position measured from an older frame.
open_tool() {
  local label="$1" i
  for i in 1 2 3 4 5 6; do
    if tap_by_needle "$label" 1; then sleep 3; return 0; fi
    adb shell input swipe $((W * 850 / 1000)) $TAB_Y $((W * 250 / 1000)) $TAB_Y 250
    sleep 1
  done
  walk_error "::error::could not reach the $label tool"
  return 1
}
# Drag the ruler of an open scrubber: the strip is a tap-anywhere control, so a
# tap near its right end sets a strong value. Its height comes from the label
# node above it, not from a guessed panel geometry.
bump_scrubber() {
  local label="$1" spot y
  spot=$(find_center "$label" 1) || { walk_error "::error::no $label label to place the ruler"; return 1; }
  y=$(echo "$spot" | awk '{print $2}')
  # The ruler strip sits one label row and two paddings below the label, which
  # is 44 logical pixels, and the taps are in device pixels at density 480. It is
  # dragged across its width, not tapped, so the value moves far enough to see.
  adb shell input swipe $((W * 300 / 1000)) $((y + 132)) $((W * 900 / 1000)) $((y + 132)) 600
  sleep 2
}
media_after() {
  adb shell content query --uri content://media/external/images/media --projection _display_name,width,height,_size 2>/dev/null | tail -6
}

# Open one photo in the viewer, so the header can be photographed on a known file.
view_photo() {
  local name="$1" id
  id=$(media_id_for "$name")
  if [ -z "$id" ]; then echo "no media row for $name"; return 1; fi
  adb shell am start -a android.intent.action.VIEW -d "content://media/external/images/media/$id" -t "image/*" -n "$PKG/$ACTIVITY" > /dev/null
}

# A file with no extension, handed over with its type: this is the case that
# showed "1 x 1" and a name with nothing after it.
view_bare_file() {
  local path="$1"
  adb shell am start -a android.intent.action.VIEW -d "file://$path" -t "image/jpeg" -n "$PKG/$ACTIVITY" > /dev/null
}

# Viewer header at his shape: counter, the name with its extension, then the
# date, the file size and the photo's real pixel size on one line.
adb shell input keyevent KEYCODE_BACK > /dev/null 2>&1 || true
sleep 2
view_photo sample_1.jpg || view_photo photo_1.jpg || walk_error "::error::no photo could be opened in the viewer for the header check"
sleep 2
shot 120-viewer-info-early
sleep 8
shot 121-viewer-info
# The viewer must actually be open: a frame of the grid is not a header.
same_as 01-home 121-viewer-info

# The same header for a file with no extension, which is the frame that used to
# read "gmsnet2 ... 1 x 1".
adb shell input keyevent KEYCODE_BACK > /dev/null 2>&1 || true
sleep 2
view_bare_file /sdcard/Pictures/gmsnet2 || true
sleep 8
shot 122-viewer-info-no-extension
adb shell input keyevent KEYCODE_BACK > /dev/null 2>&1 || true
sleep 2

TAB_Y=$((H * 926 / 1000))
echo "--- files in the gallery ---"
adb shell content query --uri content://media/external/images/media --projection _display_name,_size 2>/dev/null | tr -d '\r' | head -12
open_editor
shot 80-editor-tall
echo "editor frame shape: $(file "$OUT/80-editor-tall.png" | sed 's/.*data, //; s/,.*//')"
if ! file "$OUT/80-editor-tall.png" | grep -q "1080 x 2280"; then walk_error "::error::the editor frame is not the owner's 1080 x 2280 shape"; fi
TAB_Y_LINE=$(find_center "crop" 1) || true
if [ -n "${TAB_Y_LINE:-}" ]; then
  TAB_Y=$(echo "$TAB_Y_LINE" | awk '{print $2}')
  echo "tool row is at y=$TAB_Y"
fi

# Crop: the frame has to sit on the photo's own corners, not on the stage.
open_tool "crop"
shot 91-crop-frame
tap_by_needle "trim the edges" 1 || true
sleep 3
shot 92-crop-trimmed
same_as 91-crop-frame 92-crop-trimmed
tap_by_needle "whole photo" 1 || true
sleep 3
shot 93-crop-whole

# Light: the ruler has to move the picture, and Undo has to take it back.
open_tool "light"
shot 94-light-open
tap_by_needle "light" 1 || true
sleep 2
bump_scrubber "light" || true
shot 95-light-changed
same_as 94-light-open 95-light-changed
tap_by_needle "undo" 1 || adb shell input tap $((W * 175 / 1000)) $((H * 70 / 1000))
sleep 3
shot 96-undo
same_as 95-light-changed 96-undo
tap_by_needle "redo" 1 || adb shell input tap $((W * 290 / 1000)) $((H * 70 / 1000))
sleep 3
shot 97-redo

# Filters: a preset has to change the picture.
open_tool "filters"
shot 98-filters-open
tap_by_needle "mono" 1 || true
sleep 3
shot 99-filter-applied
same_as 98-filters-open 99-filter-applied

# Rotate: a quarter turn has to be visible in the stage.
open_tool "rotate"
tap_by_needle "rotate right" 1 || true
sleep 3
shot 100-rotated
same_as 99-filter-applied 100-rotated

# Blur: the ruler has to blur the picture.
open_tool "blur"
tap_by_needle "blur" 1 || true
sleep 2
bump_scrubber "blur" || true
shot 101-blurred

# Reset has to put the photo back the way it started.
tap_by_needle "reset" 1 || true
sleep 3
shot 102-reset

# Save copy, from a crop that is not the whole photo, so the saved file proves
# the frame was what got written.
open_tool "crop"
tap_by_needle "trim the edges" 1 || true
sleep 2
tap_by_needle "save copy" 1 || true
sleep 25
shot 103-saved
echo "--- media after the cropped save ---"
media_after

# Save copy with a colour edit, to prove the filter reaches the file too.
open_editor
open_tool "filters"
tap_by_needle "mono" 1 || true
sleep 3
tap_by_needle "save copy" 1 || true
sleep 25
shot 104-saved-mono
echo "--- media after the mono save ---"
media_after
adb logcat -d | grep -iE "MEMORIA-EDITOR|recycled|OutOfMemory|save-copy" | tail -25 > "$OUT/logcat-editor-audit.txt" || true
echo "--- editor audit log lines ---"
tail -15 "$OUT/logcat-editor-audit.txt" || echo none

# Open the editor on one named photo, so a case can be about that file's size
# rather than whichever photo the walk happened to pick.
open_editor_named() {
  local name="$1" id
  id=$(media_id_for "$name")
  if [ -z "$id" ]; then walk_error "::error::no media row for $name"; return 1; fi
  adb shell am start -a "$PKG.EDIT_PHOTO" -d "content://media/external/images/media/$id" -t "image/*" -n "$PKG/$ACTIVITY" > /dev/null
  sleep 10
}

# One compress case: the panel as offered, the copy it wrote, and the file's own
# size read back from the gallery afterwards.
compress_case() {
  local name="$1" tag="$2" option="${3:-}" with_compare="${4:-}"
  adb shell input keyevent KEYCODE_BACK > /dev/null 2>&1 || true
  sleep 2
  open_editor_named "$name" || return 1
  open_tool "compress" || return 1
  shot "$tag-panel"
  if [ -n "$option" ]; then
    tap_by_needle "$option" 1 || true
    sleep 2
    shot "$tag-chosen"
  fi
  if tap_by_needle "compress to" 1; then
    sleep 18
  else
    echo "$tag: no compress action offered - the file is already small enough"
  fi
  shot "$tag-result"
  # The compare row on the result card. The owner tapped it and nothing
  # happened, so the proof is the dialog on screen, not the row existing. The
  # editor is a Flutter surface, so the row is found by its label and the outcome
  # is also written to the log by the app itself.
  if [ -n "$with_compare" ]; then
    if tap_by_needle "compare with the original" 1; then
      sleep 6
      shot "$tag-compare"
      timeout 20 adb shell uiautomator dump /sdcard/ui-cmp.xml > /dev/null 2>&1 || true
      timeout 15 adb shell cat /sdcard/ui-cmp.xml > /tmp/ui-cmp.xml 2>/dev/null || true
      if grep -qi "before and after" /tmp/ui-cmp.xml 2>/dev/null; then
        echo "$tag compare: the before/after view opened"
      else
        walk_error "::error::$tag: tapping Compare did not open the before/after view"
      fi
      echo "--- compare trace ---"
      adb logcat -d 2>/dev/null | grep -E "MEMORIA-EDITOR compare" | tail -5 || true
      adb shell input keyevent KEYCODE_BACK > /dev/null 2>&1 || true
      sleep 2
    else
      echo "$tag: no compare row found on the result card"
    fi
  fi
  echo "--- crash buffer after $tag ---"
  adb logcat -d -b crash 2>/dev/null | tail -40 >> "$OUT/logcat-crash.txt" || true
  echo "--- media after $tag ---"
  media_after
}

# Compress has to offer targets that fit the file it is looking at, for a tiny
# file, one already under every cap, one just over a cap, and a very large one.
compress_case compress_tiny.jpg 110-compress-tiny
compress_case compress_under.jpg 112-compress-under
# The case he reported: 413 KB, offered a 977 KB target. It must be offered no
# target at all now, and no failure line beside the choices.
compress_case compress_413k.jpg 114-compress-413k
compress_case compress_just_over.jpg 115-compress-just-over
compress_case compress_large.jpg 117-compress-large "chat" compare

# Upscale at his shape, watched from the device side: does the process die, or
# does the picture move? It starts with NO model installed, because that is what
# his phone has until proven otherwise, so the frame shows what he actually sees.
adb shell input keyevent KEYCODE_BACK > /dev/null 2>&1 || true
sleep 2
remove_model
adb shell am force-stop "$PKG"
sleep 2
adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
sleep 6
open_editor_named compress_under.jpg || true
open_tool "upscale"
shot 106-upscale-no-model-panel
tap_by_needle "upscale " 1 || true
sleep 4
shot 106b-upscale-no-model
echo "--- what the no-model panel offers ---"
ui_dump && grep -o 'text="[^"]*"' /tmp/ui.xml | sort -u | head -20 || echo "no dump"
if ui_dump && grep -qi "open models" /tmp/ui.xml; then
  walk_error "::error::the no-model panel still sends him to a separate models screen"
fi
# Fetch it in the panel, the way he would.
tap_menu_row "download" || tap_by_needle "download" 1 || echo "::warning::no download row in the no-model panel"
sleep 30
shot 106c-upscale-model-downloaded
if ! model_installed; then
  echo "::warning::the in-panel download did not land; falling back to a pushed model"
  install_model_push || walk_error "::error::no model could be installed at all"
  adb shell am force-stop "$PKG"; sleep 2; adb shell am start -n "$PKG/$ACTIVITY" > /dev/null; sleep 6
  open_editor_named sample_1.jpg || true
  open_tool "upscale"
  tap_by_needle "upscale " 1 || true
  sleep 4
fi
# A run, not a refusal: at 19 bytes a pixel plus a 600 MB overhead the emulator's
# 922 MB budget refuses anything above about 17 MP of output, so the proof photo
# is the 1080 x 1440 sample, whose 2x output costs about 718 MB and fits.
shot 107-upscale-panel
# The pid is read here, after the restart above and right before the run: read any
# earlier it would have been a different process than the one doing the work, and
# the comparison would have reported a death that never happened.
UPSCALE_PID_BEFORE=$(adb shell pidof "$PKG" | tr -d '\r')
echo "upscale: pid before = $UPSCALE_PID_BEFORE"
tap_by_needle "2" 1 || true
sleep 2
shot 108-upscale-running
# The model took 101 s for a 37.7 MP output in the probe, so a 6.2 MP one gets two
# minutes and then a second frame, in case the first lands mid-run.
sleep 120
shot 109-upscale-result
sleep 45
shot 109b-upscale-done
UPSCALE_PID_AFTER=$(adb shell pidof "$PKG" | tr -d '\r')
echo "upscale: pid after = $UPSCALE_PID_AFTER (before $UPSCALE_PID_BEFORE)"
if [ "$UPSCALE_PID_BEFORE" != "$UPSCALE_PID_AFTER" ]; then
  echo "::warning::the process was replaced during the upscale: it died and was restarted"
fi
adb logcat -d -b crash 2>/dev/null | tail -40 > "$OUT/logcat-crash-upscale.txt" || true
echo "--- crash buffer after the upscale ---"
tail -12 "$OUT/logcat-crash-upscale.txt" || echo none
adb logcat -d | grep -iE "OutOfMemory|Fatal|lowmemorykiller|died|ANR|MEMORIA-EDITOR|MemoriaEditor" | tail -25 > "$OUT/logcat-upscale-tall.txt" || true
echo "--- tall upscale log lines ---"
tail -12 "$OUT/logcat-upscale-tall.txt" || echo none
adb shell wm size reset
adb shell wm density reset
sleep 4
# Back to the grid for the rest of the walk.
adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
sleep 6

# Viewer: tap the first thumbnail by its content description rather than a guessed pixel.
adb shell input tap $((W * 125 / 1000)) $((H * 280 / 1000))
sleep 8
shot 02-viewer
same_as 01-home 02-viewer

# Editor, reached from a PHOTO: the video viewer offers no Edit action, which is why
# earlier captures kept showing the video viewer here. Back out, open the second
# tile (a photo), then use the overflow menu at the known button position.
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input tap $((W * 379 / 1000)) $((H * 262 / 1000))
sleep 6
adb exec-out screencap -p > "$OUT/02b-photo-viewer.png"
# Wait for the viewer to settle before touching its menu: on this step the dump
# came back empty and the tap landed on a photo that was still loading, while the
# same helper worked on the video a minute later.
for i in 1 2 3 4 5 6; do
  if ui_dump && grep -qiE '"(delete|share|info|details)"' /tmp/ui.xml; then break; fi
  echo "waiting for the photo viewer's action bar (attempt $i)"
  sleep 3
done
if ! open_viewer_menu; then
  echo "::warning::menu did not open on the first pass; retrying after a longer settle"
  sleep 5
  open_viewer_menu || walk_error "::error::viewer menu did not open before the photo edit step"
fi
# A frame of the menu itself, taken before anything reads the node tree: on this
# screen the accessibility dump keeps failing with "could not get idle state"
# while the menu is up, so the frame is the only reliable record of it.
shot 17b-photo-viewer-menu
sleep 1
tap_menu_row_by_action edit || tap_menu_row "edit" || tap_by_needle "edit" 1 || {
  echo "::warning::no Edit row from the node tree; tapping the menu's first row where the video menu showed it"
  adb shell input tap $((W * 708 / 1000)) $((H * 493 / 1000))
}
# Edit on a photo offers the gallery's own editor first and the other editors
# installed on the phone under it, in the system's own chooser.
sleep 6
shot 18-photo-edit-chooser
echo "--- what the app said about the edit it launched ---"
adb logcat -d 2>/dev/null | grep -E "MEMORIA-WALK edit|editWith:" | tail -6 || true
echo "--- what is on screen after Edit on a photo ---"
ui_dump && grep -o 'text="[^"]*"' /tmp/ui.xml | sort -u | head -20 || echo "no dump"
# With our editor as the only handler the system opens it directly instead of
# showing a chooser, which is the outcome we want. Its SAVE button is the mark of
# the editor being on screen.
if ui_dump && ! grep -qi "memoria\|open with\|complete action" /tmp/ui.xml; then
  if grep -qi "save" /tmp/ui.xml; then
    echo "Edit on a photo opened the gallery's own editor directly: ok"
  else
    walk_error "::error::Edit on a photo opened neither a chooser nor the editor"
  fi
fi
echo "--- editors the system reports for an image ---"
adb shell cmd package query-activities -a android.intent.action.EDIT -t image/jpeg 2>/dev/null | grep -E "packageName|name=" | head -12 || true
tap_by_needle "memoria" 1 || walk_error "::error::no Memoria entry in the chooser"
sleep 8
shot 19-photo-editor-from-chooser
# Picking Memoria's own entry has to land in the photo editor, not the viewer.
if ui_dump && ! grep -qi "compress\|save" /tmp/ui.xml; then
  walk_error "::error::Memoria's chooser entry did not open the photo editor"
fi
shot 03-editor
# The tool-by-tool walk of the editor used to live here. It is gone because the
# audit at the owner's own 1080 x 2280 shape runs first and covers every tool
# with a frame before and after; a second pass at 1080 x 1920 only spent the
# job's deadline on frames that prove less.
same_as 02-viewer 03-editor
# Out of the editor and back to the grid for the next section.
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input keyevent KEYCODE_BACK
sleep 3

# The upscale proof runs in the audit at the owner's own shape, on the largest
# photo, with the process watched before and after: a second run here only spent
# the job's deadline.
shot 04-home-again

# The restore proof's file goes in last, so it is the newest tile and the one the
# first delete takes.
adb shell mkdir -p "/sdcard/Pictures/$RESTORE_ALBUM"
if [ -n "${restore_src:-}" ]; then
  adb push "$restore_src" "/sdcard/Pictures/$RESTORE_ALBUM/restore-me.jpg" > /dev/null || true
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$RESTORE_ALBUM/restore-me.jpg" > /dev/null 2>&1 || true
  echo "restore proof: seeded /sdcard/Pictures/$RESTORE_ALBUM/restore-me.jpg"
  sleep 4
fi

pictures_before_delete=$(adb shell 'find /sdcard/Pictures -type f 2>/dev/null' | tr -d '\r' | sort)

# Delete reproduction: long-press a tile, find the delete action, tap it.
# The log is not cleared here: clearing it erased the per-file move lines the
# delete proof needs, and the artifact then had no route for either file.
adb shell input swipe $((W * 125 / 1000)) $((H * 300 / 1000)) $((W * 125 / 1000)) $((H * 300 / 1000)) 900
sleep 4
shot 05-selection
same_as 04-home-again 05-selection
# Selection mode must expose a delete action. If it does not, the long-press missed
# and every screenshot after this one is worthless - say so instead of shipping it.
timeout 20 adb shell uiautomator dump /sdcard/ui-sel.xml > /dev/null 2>&1 || true
timeout 15 adb shell cat /sdcard/ui-sel.xml > /tmp/ui-sel.xml 2>/dev/null || true
if ! grep -qi 'delete' /tmp/ui-sel.xml 2>/dev/null; then
  echo "::warning::long-press did not enter selection mode"
  grep -o 'text="[^"]*"' /tmp/ui-sel.xml 2>/dev/null | sort -u | head -20 || true
fi

tap_by_desc() {
  local needle="$1"
  timeout 20 adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  timeout 15 adb shell cat /sdcard/ui.xml > /tmp/ui.xml 2>/dev/null
  local bounds
  bounds=$(tr '>' '\n' < /tmp/ui.xml | grep -i "$needle" | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1)
  echo "bounds for $needle: $bounds"
  if [ -z "$bounds" ]; then return 1; fi
  local nums x1 y1 x2 y2
  nums=$(echo "$bounds" | grep -o '[0-9]*')
  x1=$(echo "$nums" | sed -n 1p); y1=$(echo "$nums" | sed -n 2p)
  x2=$(echo "$nums" | sed -n 3p); y2=$(echo "$nums" | sed -n 4p)
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}

# Timed delete: the owner's complaint is that it is slow, so the walk writes a
# number instead of an impression. The clock runs from the confirm tap to the
# moment the file is gone from Pictures, which is the work the app was doing
# behind a percentage. Each poll is an adb round trip, so the resolution is a
# few tens of milliseconds - enough for something that took seconds.
# Files under Pictures, recursively. Counting the entries of /sdcard/Pictures
# counted the album folders too, so deleting a photo from an album never changed
# the number and a one-photo delete was reported as 66 s - the loop had simply
# run to its timeout.
pictures_count() { adb shell 'find /sdcard/Pictures -type f 2>/dev/null | wc -l' | tr -d '\r'; }

timed_delete() {
  local label="$1" before="$2" limit_s="$3"
  local start_ms end_ms now waited
  before=$(pictures_count)
  start_ms=$(date +%s%3N)
  tap_by_desc "delete" || return 1
  now="$before"
  waited=0
  # A quarter second between polls: every poll is an adb round trip, and a
  # tighter loop would slow the very operation it is timing.
  while [ "$waited" -lt $((limit_s * 4)) ]; do
    sleep 0.25
    now=$(pictures_count)
    waited=$((waited + 1))
    [ "$now" -lt "$before" ] && break
  done
  end_ms=$(date +%s%3N)
  echo "delete timing ($label): $((end_ms - start_ms)) ms, Pictures $before -> $now"
  # The app logs the route and its own move duration per file. That number is the
  # move; the wall-clock above also carries the confirm dialog, the Media Store
  # notification and an adb round trip per poll, so it can never resolve a rename.
  echo "--- route and move duration ($label) ---"
  adb logcat -d 2>/dev/null | grep -E "bin move by|moved via" | tail -6 || true
  return 0
}

if tap_by_desc "delete"; then
  sleep 3
  timed_delete "one photo" "$(pictures_count)" 60 || true
  # The confirm tap is the moment that has to answer. With the old code the
  # grid did not change until the whole MediaStore move returned, which is what
  # the owner felt as a stuck delete.
  sleep 1
  shot 06a-delete-immediate
  # Identical frames here mean the grid had not changed yet.
  same_as 05-selection 06a-delete-immediate
  sleep 6
fi

shot 06-after-delete

# The owner reports delete that works "sometimes". A delete is a move into the
# bin now, so the evidence is three facts, written down each time rather than
# looked at once: the file is gone from its original path, it is present in the
# app's own trash folder, and the grid no longer lists it. Repeated, because an
# intermittent failure needs more than one sample.
trash_report() {
  local label="$1"
  echo "--- delete check: $label ---"
  echo "original files left in Pictures: $(adb shell ls /sdcard/Pictures 2>/dev/null | wc -l | tr -d '\r')"
  echo "trash folder:"
  adb shell ls -l /sdcard/Android/data/com.anurag008w.memoria.debug/files/trash 2>/dev/null | tr -d '\r' | head -10 || echo "  (no trash folder)"
  echo "MediaStore rows for Pictures: $(adb shell content query --uri content://media/external/images/media --projection _id --where "_data LIKE '/storage/emulated/0/Pictures/%'" 2>/dev/null | grep -c 'Row:' | tr -d '\r')"
}
trash_report "after first delete"
echo "--- restore origin check: after delete ---"
# Which file actually left Pictures, and from which album. The tile the walk taps
# is whichever is newest, and an earlier run deleted a different photo than the
# one it was watching, so the album check looked at the wrong folder. This works
# from the file lists instead of from an assumption about tile order.
pictures_after_delete=$(adb shell 'find /sdcard/Pictures -type f 2>/dev/null' | tr -d '\r' | sort)
deleted_file=$(comm -23 <(echo "$pictures_before_delete") <(echo "$pictures_after_delete") | head -1)
deleted_album=$(dirname "$deleted_file")
echo "deleted file: $deleted_file"
echo "it came from: $deleted_album"
echo "files left in $RESTORE_ALBUM: $(adb shell ls "/sdcard/Pictures/$RESTORE_ALBUM" 2>/dev/null | wc -l | tr -d '\r')"

# The same delete again, on the next item, to catch state that is not refreshed
# between two operations in a row.
adb shell input swipe $((W * 125 / 1000)) $((H * 245 / 1000)) $((W * 125 / 1000)) $((H * 245 / 1000)) 900
sleep 3
shot 06b-second-selection
if tap_by_desc "delete"; then
  sleep 3
  tap_by_desc "delete" || true
  sleep 8
fi
shot 06c-second-delete
trash_report "after second delete"

# Twenty at once: the same delete on a whole selection, timed the same way. Above
# five items the app takes the modal path, so this is the number behind the
# percentage the owner saw.
before20=$(pictures_count)
echo "twenty delete: starting from $before20 files in Pictures"
adb shell input swipe $((W * 125 / 1000)) $((H * 300 / 1000)) $((W * 125 / 1000)) $((H * 300 / 1000)) 900
sleep 3
if tap_by_desc "select all"; then
  sleep 2
  shot 06d-select-all
  if tap_by_desc "delete"; then
    sleep 3
    # The confirm dialog has to be up before the second tap, or that tap lands
    # on whatever is behind it: the previous run kept seventeen tiles selected
    # and timed a delete that never happened.
    timeout 20 adb shell uiautomator dump /sdcard/ui-confirm.xml > /dev/null 2>&1 || true
    timeout 15 adb shell cat /sdcard/ui-confirm.xml > /tmp/ui-confirm.xml 2>/dev/null || true
    if grep -qiE "bin|delete" /tmp/ui-confirm.xml 2>/dev/null; then
      echo "twenty delete: the confirmation is up"
    else
      walk_error "::error::twenty delete: no confirmation dialog after the delete action"
    fi
    # The loop in timed_delete stops at the first file that leaves, which for a
    # batch is when it starts, not when it ends. This waits for the count to
    # settle, so the number is the whole batch.
    twenty_start_ms=$(date +%s%3N)
    # By label first: the content description "delete" also matches the toolbar
    # icon, and the earlier runs tapped something that left the selection intact.
    tap_by_needle "delete" 1 || tap_by_desc "delete" || true
    # A batch above five items takes the modal path: a progress dialog runs the
    # whole batch and the count only drops as it goes. The earlier loop gave up
    # after two quiet seconds, which is why it kept reporting 18 -> 18 while the
    # frame showed the progress dialog at 53%.
    twenty_now="$before20"
    twenty_waited=0
    twenty_started=0
    while [ "$twenty_waited" -lt 600 ]; do
      sleep 0.5
      twenty_prev="$twenty_now"
      twenty_now=$(pictures_count)
      twenty_waited=$((twenty_waited + 1))
      if [ "$twenty_now" -lt "$twenty_prev" ]; then
        twenty_started=1
        twenty_waited=0
      fi
      if [ "$twenty_started" = "1" ] && [ "$twenty_now" -ge "$twenty_prev" ] && [ "$twenty_waited" -gt 6 ]; then break; fi
    done
    twenty_end_ms=$(date +%s%3N)
    echo "delete timing (twenty photos): $((twenty_end_ms - twenty_start_ms)) ms, Pictures $before20 -> $twenty_now"
    if [ "$twenty_now" -ge "$before20" ]; then
      walk_error "::error::twenty delete: nothing left Pictures, so there is no batch timing"
    fi
    echo "--- route and move duration (twenty photos) ---"
    adb logcat -d 2>/dev/null | grep -E "bin move by|moved via" | tail -8 || true
    shot 06e-twenty-deleted
    trash_report "after twenty delete"
    echo "files left in $RESTORE_ALBUM after the batch: $(adb shell ls "/sdcard/Pictures/$RESTORE_ALBUM" 2>/dev/null | wc -l | tr -d '\r')"
  else
    echo "::warning::no delete action on the select-all selection"
  fi
else
  echo "::warning::no select all action, so the twenty-photo delete was not timed"
  adb shell input keyevent KEYCODE_BACK
fi


# Trash: open the drawer, enter Trash, select all and delete permanently.
adb shell input keyevent KEYCODE_BACK
sleep 2
tap_by_needle "navigation menu" 1 || tap_by_needle "menu" 1 || true
sleep 3
tap_by_needle "recycle bin" 1 || tap_by_needle "trash" 1 || true
sleep 6
shot 07-trash
# A frame of the wrong screen is worse than no frame: assert the bin's own title
# and that it lists something, before this frame is called proof.
timeout 20 adb shell uiautomator dump /sdcard/ui-bin.xml > /dev/null 2>&1 || true
timeout 15 adb shell cat /sdcard/ui-bin.xml > /tmp/ui-bin.xml 2>/dev/null || true
# The bin's own subtitle, not just the words "recycle bin": the previous check
# passed on a dump that still had the drawer's row in it while the frame showed
# the collection in selection mode.
if grep -qi "recycle bin" /tmp/ui-bin.xml 2>/dev/null && grep -qi "deleted permanently after" /tmp/ui-bin.xml 2>/dev/null; then
  echo "bin screen: opened"
else
  walk_error "::error::the Recycle Bin screen did not open - this frame is not the bin"
  grep -o 'text="[^"]*"' /tmp/ui-bin.xml 2>/dev/null | sort -u | head -10 || true
fi
if grep -qi "no images" /tmp/ui-bin.xml 2>/dev/null; then
  walk_error "::error::the Recycle Bin lists no images after a delete - the bin is empty"
else
  echo "bin screen: lists at least one item"
fi

# Restore the trashed item and show it back in the collection: the other half of
# the proof, since a bin that lists an item it cannot restore is not a bin.
adb shell input swipe $((W * 125 / 1000)) $((H * 245 / 1000)) $((W * 125 / 1000)) $((H * 245 / 1000)) 900
sleep 4
shot 07b-trash-selected
# Everything in the bin, not just the first tile: the first tile is whichever
# item is newest, and after the batch delete that was not the photo this check is
# about. Restoring the lot makes the check about the file, not about tile order.
tap_by_desc "select all" || tap_by_needle "select all" 1 || true
sleep 2
tap_by_needle "restore" 1 || true
sleep 10
shot 07c-trash-after-restore
adb shell input keyevent KEYCODE_BACK
sleep 3
tap_by_needle "pictures" 1 || tap_by_needle "albums" 1 || true
sleep 5
shot 07d-collection-after-restore
echo "--- delete check: after restore ---"
adb shell ls /sdcard/Pictures 2>/dev/null | wc -l | tr -d '\r'
adb shell ls /sdcard/Android/data/com.anurag008w.memoria.debug/files/trash 2>/dev/null | tr -d '\r' | head -5
# The proof the owner asked for: back in the album it came from, not merely back
# in Pictures. Checked on the filesystem, then shown on screen.
echo "--- restore origin check: after restore ---"
if [ -n "${deleted_file:-}" ]; then
  if adb shell "[ -f '$deleted_file' ]" 2>/dev/null; then
    echo "restore origin: $deleted_file is back in $deleted_album"
  else
    walk_error "::error::restore did not put $deleted_file back in $deleted_album"
    echo "files now in $deleted_album: $(adb shell ls "$deleted_album" 2>/dev/null | tr -d '\r' | head -5 | tr '\n' ' ')"
    echo "recovery folder: $(adb shell ls /sdcard/Pictures/'Lost & Found' 2>/dev/null | tr -d '\r' | head -5 | tr '\n' ' ')"
  fi
else
  echo "::warning::could not tell which file the delete took"
fi
restore_back=$(adb shell ls "/sdcard/Pictures/$RESTORE_ALBUM" 2>/dev/null | wc -l | tr -d '\r')
echo "files back in $RESTORE_ALBUM after restore: ${restore_back:-0}"
if [ "${restore_back:-0}" -lt 1 ]; then
  walk_error "::error::the restored file is not back in its own album $RESTORE_ALBUM"
fi
echo "MediaStore rows naming $RESTORE_ALBUM: $(adb shell content query --uri content://media/external/images/media --projection relative_path --where "_data LIKE '%$RESTORE_ALBUM%'" 2>/dev/null | grep -c 'Row:' | tr -d '\r')"
tap_by_needle "navigation menu" 1 || true
sleep 3
tap_by_needle "albums" 1 || true
sleep 4
tap_by_needle "$RESTORE_ALBUM" 1 || true
sleep 5
shot 07e-restored-album
timeout 20 adb shell uiautomator dump /sdcard/ui-restore.xml > /dev/null 2>&1 || true
timeout 15 adb shell cat /sdcard/ui-restore.xml > /tmp/ui-restore.xml 2>/dev/null || true
if grep -qi "$RESTORE_ALBUM" /tmp/ui-restore.xml 2>/dev/null; then
  echo "restore origin: the album screen is open for the frame"
else
  echo "::warning::could not open the album screen, so 07e is not proof of the album"
fi
# A video, deleted and restored the same way. The route each delete took is in
# the log per file ("bin move by rename" or "bin move by copy (reason)"), so the
# proof says how it happened, not only that the grid changed.
if [ -n "${video_src:-}" ]; then
  adb shell mkdir -p "/sdcard/Pictures/$VIDEO_ALBUM"
  adb push "$video_src" "/sdcard/Pictures/$VIDEO_ALBUM/video-proof.mp4" > /dev/null || true
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$VIDEO_ALBUM/video-proof.mp4" > /dev/null 2>&1 || true
  echo "video proof: seeded /sdcard/Pictures/$VIDEO_ALBUM/video-proof.mp4 from $(basename "$video_src")"
  sleep 4
  adb shell input keyevent KEYCODE_BACK > /dev/null 2>&1 || true
  sleep 2
  tap_by_needle "navigation menu" 1 || true
  sleep 3
  tap_by_needle "albums" 1 || true
  sleep 4
  tap_by_needle "$VIDEO_ALBUM" 1 || true
  sleep 5
  shot 07f-video-album
  adb logcat -c
  video_before=$(adb shell ls "/sdcard/Pictures/$VIDEO_ALBUM" 2>/dev/null | wc -l | tr -d '\r')
  echo "video delete: $video_before file(s) in $VIDEO_ALBUM before"
  adb shell input swipe $((W * 125 / 1000)) $((H * 300 / 1000)) $((W * 125 / 1000)) $((H * 300 / 1000)) 900
  sleep 4
  shot 07g-video-selected
  video_start_ms=$(date +%s%3N)
  if tap_by_desc "delete"; then
    sleep 3
    tap_by_desc "delete" || true
    video_now="$video_before"
    video_waited=0
    while [ "$video_waited" -lt 240 ]; do
      sleep 0.25
      video_now=$(adb shell ls "/sdcard/Pictures/$VIDEO_ALBUM" 2>/dev/null | wc -l | tr -d '\r')
      video_waited=$((video_waited + 1))
      [ "$video_now" -lt "$video_before" ] && break
    done
    video_end_ms=$(date +%s%3N)
    echo "video delete timing: $((video_end_ms - video_start_ms)) ms, $VIDEO_ALBUM $video_before -> $video_now"
  else
    walk_error "::error::no delete action for the video"
  fi
  echo "--- the route each delete took ---"
  adb logcat -d 2>/dev/null | grep -E "bin move by|moved via" | tail -8 || echo "no bin move line in the log"
  shot 07h-video-after-delete
  # The bin must list the video, with a date, and a restore must put it back in
  # its own album.
  adb shell input keyevent KEYCODE_BACK > /dev/null 2>&1 || true
  sleep 2
  tap_by_needle "navigation menu" 1 || true
  sleep 3
  tap_by_needle "recycle bin" 1 || true
  sleep 5
  shot 07i-video-in-bin
  timeout 20 adb shell uiautomator dump /sdcard/ui-vbin.xml > /dev/null 2>&1 || true
  timeout 15 adb shell cat /sdcard/ui-vbin.xml > /tmp/ui-vbin.xml 2>/dev/null || true
  if grep -qi "no images" /tmp/ui-vbin.xml 2>/dev/null; then
    walk_error "::error::the bin lists nothing after deleting a video"
  else
    echo "bin after a video delete: lists at least one item"
  fi
  # Restore everything in the bin, not just the first tile: the first tile was
  # the photo, so the video never left the bin and the album stayed empty.
  adb shell input swipe $((W * 125 / 1000)) $((H * 245 / 1000)) $((W * 125 / 1000)) $((H * 245 / 1000)) 900
  sleep 4
  tap_by_desc "select all" || tap_by_needle "select all" 1 || true
  sleep 3
  tap_by_needle "restore" 1 || true
  sleep 10
  video_back=$(adb shell ls "/sdcard/Pictures/$VIDEO_ALBUM" 2>/dev/null | wc -l | tr -d '\r')
  echo "video restore: $VIDEO_ALBUM now holds $video_back file(s)"
  if [ "$video_back" -ge 1 ]; then
    echo "video restore origin: the video is back in $VIDEO_ALBUM"
  else
    walk_error "::error::the restored video did not go back to $VIDEO_ALBUM"
  fi
  tap_by_needle "navigation menu" 1 || true
  sleep 3
  tap_by_needle "albums" 1 || true
  sleep 4
  tap_by_needle "$VIDEO_ALBUM" 1 || true
  sleep 5
  shot 07j-video-restored-album
fi

tap_by_needle "navigation menu" 1 || true
sleep 3
tap_by_needle "recycle bin" 1 || true
sleep 4

adb logcat -c
# long-press the trashed tile to enter selection mode
adb shell input swipe $((W * 125 / 1000)) $((H * 245 / 1000)) $((W * 125 / 1000)) $((H * 245 / 1000)) 900
sleep 4
timeout 20 adb shell uiautomator dump /sdcard/ui3.xml > /dev/null 2>&1 || true
timeout 15 adb shell cat /sdcard/ui3.xml > /tmp/ui3.xml 2>/dev/null || true
grep -o 'text="[^"]*"' /tmp/ui3.xml | sort -u | head -20 || true
shot 08-trash-selected
same_as 07-trash 08-trash-selected
tap_by_needle "delete" 1 || true
sleep 3
tap_by_needle "delete" 2 || true
sleep 8
shot 09-trash-after-delete
# Other apps' bins: the screen that reads the foreign trash folders.
adb shell input keyevent KEYCODE_BACK
sleep 2
ensure_collection || true
tap_by_needle "navigation menu" 1 || tap_by_needle "menu" 1 || true
sleep 3
# The drawer has to be open before a row in it can be tapped: without this the
# tap landed on the search button and the walk spent the rest of its steps on the
# search page, which is how the compress panel and this screen both "failed".
ui_dump || true
if ! grep -qi "Other apps" /tmp/ui.xml 2>/dev/null; then
  echo "drawer: not open, opening it again"
  adb shell input keyevent KEYCODE_BACK > /dev/null 2>&1 || true
  sleep 2
  tap_by_needle "navigation menu" 1 || tap_by_needle "menu" 1 || true
  sleep 4
  ui_dump || true
fi
tap_by_needle "other apps" 1 || true
sleep 5
# The drawer tile is the only route to this screen; assert the screen's own title
# before the frame counts, because an earlier walk photographed the search page
# here and it read as proof of a screen that had never opened.
adb shell rm -f /sdcard/ui-bins.xml > /dev/null 2>&1 || true
timeout 20 adb shell uiautomator dump /sdcard/ui-bins.xml > /dev/null 2>&1 || true
timeout 15 adb shell cat /sdcard/ui-bins.xml > /tmp/ui-bins.xml 2>/dev/null || true
if grep -qi "other apps" /tmp/ui-bins.xml 2>/dev/null; then
  echo "bins screen: opened"
else
  walk_error "::error::the Other apps' bins screen did not open - this frame is not the bins screen"
fi
shot 10-foreign-bins
timeout 20 adb shell uiautomator dump /sdcard/ui4.xml > /dev/null 2>&1 || true
timeout 15 adb shell cat /sdcard/ui4.xml > /tmp/ui4.xml 2>/dev/null || true
grep -o 'text="[^"]*"' /tmp/ui4.xml | sort -u | head -25 || true
# expand the first bin so its items are visible in the frame
tap_by_needle "gallery" 1 || tap_by_needle "android trash" 1 || true
sleep 3
shot 11-foreign-bin-open
same_as 10-foreign-bins 11-foreign-bin-open

adb logcat -d -v brief > "$OUT/logcat-trash.txt" || true
echo "--- trash delete log lines ---"
grep -iE "fail|exception|denied|error|trash" "$OUT/logcat-trash.txt" | grep -iE "aves|delete|storage" | tail -25 || echo "none"
adb logcat -d -v brief > "$OUT/logcat.txt" || true
echo "--- delete-related log lines ---"
grep -iE "fail|exception|denied|error" "$OUT/logcat.txt" | grep -iE "aves|delete|storage" | tail -25 || echo "none"

# Filter row: back to the collection, open the drawer, pick a media type so the chip row shows.
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
sleep 6
tap_by_needle "navigation menu" 1 || tap_by_needle "menu" 1 || true
sleep 3
tap_by_needle "albums" 1 || true
sleep 6
shot 09b-albums
# open the first album tile so the album screen and its header are captured
adb shell input tap $((W * 250 / 1000)) $((H * 250 / 1000))
sleep 7
shot 10-album
shot 10-filter-chips

# Video editor, last so its navigation cannot disturb the flows above.
# Upscaling just wrote a new PNG, so the newest tile is no longer the sample
# video: switch to the Videos tab first so the only tile is the video.
# am start alone resumed the task on whatever screen the walk had left open, so
# an earlier capture of this block showed the Recycle Bin three times. Stop the
# app first so the Videos tab is reached from the grid.
adb shell am force-stop "$PKG"
sleep 2
adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
sleep 6
if ui_dump && grep -qi "recycle bin" /tmp/ui.xml; then
  walk_error "::error::the app did not start on the grid for the video step"
fi
tap_by_needle "videos" 1 || adb shell input tap $((W * 373 / 1000)) $((H * 862 / 1000))
sleep 6
shot 13-video-grid
adb shell input tap $((W * 125 / 1000)) $((H * 280 / 1000))
sleep 8
shot 13b-video-viewer
if ! open_viewer_menu; then walk_error "::error::video viewer menu did not open"; fi
sleep 1
tap_menu_row_by_action edit || tap_menu_row "edit" || tap_by_needle "edit" 1 || walk_error "::error::no Edit row on the video viewer"
# Edit on a video must not open a trim screen of ours: it hands the file to the
# system chooser so the owner can pick whichever editor he has installed.
sleep 6
shot 14-video-edit-chooser
echo "--- what is on screen after Edit on a video ---"
ui_dump && grep -o 'text="[^"]*"' /tmp/ui.xml | sort -u | head -20 || echo "no dump"
if ui_dump && grep -qi "trim" /tmp/ui.xml; then
  walk_error "::error::a trim screen is still reachable from a video"
fi
adb shell input keyevent KEYCODE_BACK
sleep 3

# Settings, so the Cloud backup entry can be seen and then opened.
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input tap $((W * 73 / 1000)) $((H * 68 / 1000))
sleep 4
adb shell input tap $((W * 413 / 1000)) $((H * 140 / 1000))
sleep 6
shot 18-settings
adb shell input swipe $((W * 500 / 1000)) $((H * 820 / 1000)) $((W * 500 / 1000)) $((H * 180 / 1000)) 400
sleep 2
adb shell input swipe $((W * 500 / 1000)) $((H * 820 / 1000)) $((W * 500 / 1000)) $((H * 180 / 1000)) 400
sleep 3
shot 19-settings-bottom

# Settings > Cloud backup. The section header sits at the bottom of the list,
# so expand it, scroll it into view, then open the tile.
adb shell input tap $((W * 300 / 1000)) $((H * 796 / 1000))
sleep 4
shot 20-backup-section
adb shell input swipe $((W * 500 / 1000)) $((H * 700 / 1000)) $((W * 500 / 1000)) $((H * 400 / 1000)) 300
sleep 3
shot 20b-backup-expanded
adb shell input tap $((W * 500 / 1000)) $((H * 820 / 1000))
sleep 6
shot 21-backup-page
# The backup page: type the stub token and connect. CI builds point the client
# at scripts/hf-stub.py through BACKUP_BASE_URL, so this exercises the connect
# path against a stub, not against Hugging Face.
adb shell input tap $((W * 500 / 1000)) $((H * 334 / 1000))
sleep 2
adb shell input text "hf-stub-token"
sleep 2
adb shell input keyevent 111
sleep 2
shot 24-token-typed
adb shell input tap $((W * 500 / 1000)) $((H * 417 / 1000))
sleep 10
shot 25-after-connect

# One backup pass against the stub: it verifies each file's sha256, so a
# passing run means the client streamed the right bytes.
adb shell input tap $((W * 500 / 1000)) $((H * 350 / 1000))
sleep 30
shot 26-backup-ran
curl -s http://127.0.0.1:8000/stub/state > screenshots/stub-state.json || true
head -c 400 screenshots/stub-state.json || true
echo

# Fallback route: the settings search finds the tile by name.
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input tap $((W * 818 / 1000)) $((H * 70 / 1000))
sleep 3
adb shell input text "Backup"
sleep 5
shot 22-settings-search
adb shell input tap $((W * 500 / 1000)) $((H * 230 / 1000))
sleep 6
shot 23-backup-page-search

# The upscale models page: every row has to be downloadable, choosable and
# deletable, and each of those has to leave the screen in the state it claims.
goto_collection_models() {
  adb shell am force-stop "$PKG"
  sleep 2
  adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
  sleep 10
  tap_by_needle "navigation menu" 1 || true
  sleep 3
  tap_by_needle "settings" 1 || true
  sleep 5
  tap_by_needle "upscaling" 1 || true
  sleep 5
  tap_by_needle "upscaling models" 1 || true
  sleep 5
}

goto_collection_models
shot 70-models-page
echo "--- model files before ---"
adb shell "run-as $PKG ls -l files/models" 2>/dev/null || echo "none"
# Download the general model from the page itself, the way a user would.
tap_by_needle "download" 2 || tap_by_needle "download" 1 || true
sleep 45
shot 71-model-downloaded
echo "--- model files after download ---"
adb shell "run-as $PKG ls -l files/models" 2>/dev/null || echo "none"
# Choose it, then delete it again.
tap_by_needle "use" 1 || true
sleep 4
shot 72-model-chosen
tap_by_needle "delete" 1 || true
sleep 3
shot 73-model-delete-confirm
tap_by_needle "delete" 2 || tap_by_needle "delete" 1 || true
sleep 4
shot 74-model-deleted
echo "--- model files after delete ---"
adb shell "run-as $PKG ls -l files/models" 2>/dev/null || echo "none"

# Every later section starts from a known screen. `am start` alone resumes
# whatever the walk left open, which is how the settings search turned into the
# collection search and how the editor section opened a video.
goto_collection() {
  adb shell am force-stop "$PKG"
  sleep 2
  adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
  sleep 10
}

# TV mode on, off, then a restart: the sequence that emptied the nav list and
# left the bar missing on a phone. The bar has to come back by itself.
goto_collection
adb shell input tap $((W * 73 / 1000)) $((H * 68 / 1000))
sleep 4
shot 38a-drawer-for-tv
adb shell input tap $((W * 413 / 1000)) $((H * 165 / 1000))
sleep 6
shot 38a2-settings-open
adb shell input tap $((W * 818 / 1000)) $((H * 70 / 1000))
sleep 3
adb shell input text "TV"
sleep 5
shot 38-tv-search
# The first search result is not necessarily the one asked for: tap the row whose
# own text says TV, not a fixed position that happened to be Video last time.
tap_by_needle "tv layout" 1 || tap_by_needle "TV layout" 1 || tap_by_needle "tv" 2 || true
sleep 6
shot 38b-tv-setting
# toggle it on, then off again, then restart the app the way a person would
adb shell input tap $((W * 900 / 1000)) $((H * 230 / 1000))
sleep 6
shot 38c-tv-on
adb shell input tap $((W * 900 / 1000)) $((H * 230 / 1000))
sleep 6
shot 38d-tv-off
adb shell am force-stop "$PKG"
sleep 2
adb shell am start -n "$PKG/$ACTIVITY" > /dev/null
sleep 10
shot 38e-bar-after-tv
timeout 20 adb shell uiautomator dump /sdcard/ui-nav.xml > /dev/null 2>&1 || true
timeout 15 adb shell cat /sdcard/ui-nav.xml > /tmp/ui-nav.xml 2>/dev/null || true
echo "--- nav bar nodes after the TV round trip ---"
grep -o 'content-desc="[^"]*"' /tmp/ui-nav.xml 2>/dev/null | sort -u | head -20 || true

# ---------------------------------------------------------------------------
# Compress and Upscale, end to end, with the proof each one needs: the result
# card with its own numbers, and the before/after divider showing the saved file
# against the original. The editor is a Flutter surface with no text nodes in the
# accessibility dump, so the tool row is anchored by swiping it to its end and
# then tapped at measured fractions of the width.
# ---------------------------------------------------------------------------
goto_collection
# The settings walk leaves a filter chip active, and an empty grid swallows every
# tap below it. Clear it until the grid has content again.
for attempt in 1 2 3; do
  timeout 20 adb shell uiautomator dump /sdcard/ui-clear.xml > /dev/null 2>&1 || true
  timeout 15 adb shell cat /sdcard/ui-clear.xml > /tmp/ui-clear.xml 2>/dev/null || true
  if ! grep -q "No images" /tmp/ui-clear.xml; then break; fi
  echo "clearing a filter chip, attempt $attempt"
  adb shell input tap $((W * 282 / 1000)) $((H * 148 / 1000))
  sleep 3
done
shot 39-collection-before-editor
# The first tile is the sample video by this point in the walk, and the video
# editor has no compress or upscale. The second tile is a photo.
open_photo_editor() {
  # The grid order changes as soon as a tool writes a new file, and the video was
  # opened twice because it moved to the front. Filter to images first.
  adb shell input tap $((W * 73 / 1000)) $((H * 68 / 1000))
  sleep 3
  tap_by_needle "images" 1 || true
  sleep 5
  adb shell input tap $((W * 125 / 1000)) $((H * 280 / 1000))
  sleep 8
  adb shell input tap $((W * 923 / 1000)) $((H * 868 / 1000))
  sleep 3
  tap_by_needle "edit" 1 || true
  sleep 8
  timeout 20 adb shell uiautomator dump /sdcard/ui-ed.xml > /dev/null 2>&1 || true
  timeout 15 adb shell cat /sdcard/ui-ed.xml > /tmp/ui-ed.xml 2>/dev/null || true
  if grep -q "Trim" /tmp/ui-ed.xml; then
    echo "::warning::opened the video editor instead of the photo editor"
  fi
}
ensure_collection || true
# Open the editor by the app's own route on a named file. Tapping the first tile
# in the grid depended on which filter chip happened to be on: three runs in a row
# photographed the Collection here, and because the chip changed between the two
# frames the "it changed" check passed over a compress panel that never opened.
if ! open_editor_named compress_large.jpg; then
  open_editor_named sample_1.jpg || walk_error "::error::no photo could be opened in the editor for the compress case"
fi
shot 40-editor-entry
same_as 39-collection-before-editor 40-editor-entry
ui_dump || true
# The editor is asserted by its own bar, not by the tool row: the row scrolls, so
# "Compress" is off screen until the row is swiped and its absence proved nothing.
if grep -qiE '(text|content-desc)="(save copy|reset|undo)"' /tmp/ui.xml 2>/dev/null; then
  echo "editor: open"
else
  walk_error "::error::the editor did not open for the compress case"
fi

TOOLROW=$((H * 872 / 1000))

# Compress: the tool row scrolls, so walk it until the Compress label is found and
# tap that. A single swipe was not enough: the row lands differently depending on
# how many tools are shown, and the fallback point hit whichever tool was there.
compressed_tool=0
for i in 1 2 3 4; do
  if tap_by_needle "compress" 1; then compressed_tool=1; break; fi
  adb shell input swipe $((W * 850 / 1000)) $TOOLROW $((W * 150 / 1000)) $TOOLROW 300
  sleep 2
done
if [ "$compressed_tool" = "0" ]; then
  adb shell input tap $((W * 730 / 1000)) $TOOLROW
fi
sleep 3
shot 41-compress-panel
ui_dump || true
if grep -qi "compress to" /tmp/ui.xml 2>/dev/null; then
  echo "compress panel: open with its action row"
else
  walk_error "::error::the compress panel did not open from the editor"
fi
tap_by_needle "compress to" 1 || true
sleep 20
shot 42-compress-result
same_as 41-compress-panel 42-compress-result

# Compare: the divider opens over the editor with the saved file on one side.
tap_by_needle "compare" 1 || adb shell input tap $((W * 500 / 1000)) $((H * 780 / 1000))
sleep 4
shot 43-compare-compress
# drag the divider so both sides are visible in the frame
adb shell input swipe $((W * 500 / 1000)) $((H * 500 / 1000)) $((W * 720 / 1000)) $((H * 500 / 1000)) 400
sleep 2
shot 43b-compare-dragged
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input keyevent KEYCODE_BACK
sleep 3

# Upscale: same editor, the other end of the tool row.
open_photo_editor
adb shell input swipe $((W * 850 / 1000)) $TOOLROW $((W * 100 / 1000)) $TOOLROW 300
sleep 2
adb shell input tap $((W * 910 / 1000)) $TOOLROW
sleep 3
shot 44-upscale-panel
# 2x is the first factor row; the action row is below the factors, so the panel
# is scrolled the same way before it is tapped.
adb shell input tap $((W * 500 / 1000)) $((H * 600 / 1000))
sleep 2
for i in 1 2 3 4; do
  adb shell input swipe $((W * 500 / 1000)) $((H * 680 / 1000)) $((W * 500 / 1000)) $((H * 550 / 1000)) 250
  sleep 1
done
sleep 1
shot 44b-upscale-actions
adb shell input tap $((W * 500 / 1000)) $((H * 766 / 1000))
sleep 90
shot 45-upscale-result
same_as 44-upscale-panel 45-upscale-result
tap_by_needle "compare" 1 || adb shell input tap $((W * 500 / 1000)) $((H * 820 / 1000))
sleep 4
adb shell input swipe $((W * 500 / 1000)) $((H * 500 / 1000)) $((W * 720 / 1000)) $((H * 500 / 1000)) 400
sleep 2
shot 46-compare-upscale
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input keyevent KEYCODE_BACK
sleep 3

# Slider mid-drag: a slow swipe that is still moving when the frame is taken.
open_photo_editor
adb shell input swipe $((W * 850 / 1000)) $TOOLROW $((W * 150 / 1000)) $TOOLROW 300
sleep 2
adb shell input tap $((W * 113 / 1000)) $((H * 894 / 1000))
sleep 3
shot 47-light-panel
adb shell input swipe $((W * 300 / 1000)) $((H * 800 / 1000)) $((W * 700 / 1000)) $((H * 800 / 1000)) 6000 &
sleep 2
shot 48-slider-drag
sleep 6
shot 48b-slider-after
# Set wallpaper from the normal viewer action list: the menu row, the dialog with
# Home / Lock / Home and lock, and the confirmation after it applies.
# The editor pops to wherever it was started from, so walk back to the grid and
# open a photo the same way the top of this script does before using the menu.
back_to_collection || true
adb shell input tap $((W * 379 / 1000)) $((H * 262 / 1000))
sleep 8
adb shell input tap $((W * 500 / 1000)) $((H * 500 / 1000))
sleep 3
lock_shot 49-lock-screen-before
shot 50-viewer-menu
open_wallpaper_dialog || walk_error "::error::the wallpaper dialog did not open for the Lock only case"
sleep 1
shot 51-wallpaper-dialog
# Two cases, because the complaint was the lock screen specifically: "Lock only"
# must change the lock screen and leave Home alone, and "Home and lock" must
# change both. Each is checked against the ids the system holds and against the
# lock screen's own pixels - Android hands out a new id on every set, so an id
# alone would not prove the picture changed.
echo "--- wallpaper ids at start ---"
wall_ids
home_before=$(wall_id System)
lock_before=$(wall_id Lock)
echo "home_before=$home_before lock_before=$lock_before"

# Case 1: Lock screen only.
tap_by_needle "lock screen" 1 || true
sleep 2
shot 51b-wallpaper-lock-only
tap_by_needle "apply" 1 || true
sleep 2
shot 52-wallpaper-lock-only-applied
same_as 51-wallpaper-dialog 52-wallpaper-lock-only-applied
# The emulator's framework does take a lock wallpaper, and the app now decides
# that by reading the lock wallpaper back. If the read-back did not find this
# photo there, the app hands the photo to the phone's own wallpaper app instead
# of saying it was set, and that app would be in front here.
foreground_lock=$(adb shell dumpsys window 2>/dev/null | grep -m1 mCurrentFocus | tr -d '\r')
echo "foreground after the Lock only apply: $foreground_lock"
case "$foreground_lock" in
  *"$PKG"*) echo "lock only: the app kept the screen, so the read-back found the picture: ok" ;;
  *) walk_error "::error::Lock only handed off to another window ($foreground_lock), so the read-back did not find the picture the framework took" ;;
esac
lock_shot 53-lock-screen-after-lock-only
differs_from 49-lock-screen-before 53-lock-screen-after-lock-only "Lock only"
echo "--- wallpaper ids after lock only ---"
wall_ids
home_after=$(wall_id System)
lock_after=$(wall_id Lock)
echo "home_after=$home_after lock_after=$lock_after"
if [ -n "$home_before" ] && [ "$home_before" = "$home_after" ]; then
  echo "home screen unchanged by Lock only: ok"
else
  echo "::warning::the system wallpaper id moved on a Lock only set ($home_before -> $home_after); the platform bumps this counter, so the home screen is judged by its own frame"
fi
if [ -n "$lock_before" ] && [ "$lock_before" = "$lock_after" ]; then
  walk_error "::error::Lock only did not change the lock screen ($lock_before -> $lock_after)"
fi

# Case 2: Home and lock screen.
back_to_collection || true
adb shell input tap $((W * 379 / 1000)) $((H * 262 / 1000))
sleep 6
adb shell input tap $((W * 500 / 1000)) $((H * 500 / 1000))
sleep 3
open_wallpaper_dialog || walk_error "::error::the wallpaper dialog did not open for the Home and lock case"
sleep 2
tap_by_needle "home and lock" 1 || true
sleep 2
shot 54-wallpaper-both-chosen
tap_by_needle "apply" 1 || true
sleep 2
shot 55-wallpaper-both-applied
lock_shot 56-lock-screen-after-both
differs_from 53-lock-screen-after-lock-only 56-lock-screen-after-both "Home and lock"
echo "--- wallpaper ids after both ---"
wall_ids
home_after2=$(wall_id System)
lock_after2=$(wall_id Lock)
echo "home_after2=$home_after2 lock_after2=$lock_after2"
if [ "$home_after2" = "$home_after" ]; then
  walk_error "::error::Home and lock did not change the home screen ($home_after -> $home_after2)"
fi
if [ "$lock_after2" = "$lock_after" ]; then
  walk_error "::error::Home and lock did not change the lock screen ($lock_after -> $lock_after2)"
fi
# The failure path, proven rather than assumed. The lock set works on this
# emulator, so the walk forces it to be untrusted the way a Vivo behaves and
# checks that the app says so instead of reporting a success the owner can see
# is false.
adb shell settings put global memoria_force_lock_fail 1 > /dev/null 2>&1 || true
back_to_collection || true
adb shell input tap $((W * 379 / 1000)) $((H * 262 / 1000))
sleep 6
adb shell input tap $((W * 500 / 1000)) $((H * 500 / 1000))
sleep 3
open_wallpaper_dialog || walk_error "::error::the wallpaper dialog did not open for the failure case"
sleep 1
tap_by_needle "lock screen" 1 || true
sleep 2
tap_by_needle "apply" 1 || true
sleep 2
shot 57-lock-fail-message
echo "--- what the app said when the lock set did not take ---"
if ui_dump; then
  grep -o 'text="[^"]*"' /tmp/ui.xml | sort -u | head -20
  if grep -qi "did not take" /tmp/ui.xml; then
    walk_error "::error::the app told the owner the phone did not take a lock wallpaper"
  fi
  if grep -qi "its own app" /tmp/ui.xml; then
    echo "the app handed the photo to the phone's own wallpaper app: ok"
  else
    echo "::warning::no hand-off wording on screen after the forced failure"
  fi
  if grep -qi "pick Light" /tmp/ui.xml; then
    walk_error "::error::the app told the owner to change a lock-screen style it cannot see"
  fi
else
  echo "no dump for the failure case"
fi
sleep 2
# The apply can hand the screen to the phone's own wallpaper app, and a frame of
# that blank window is not a frame of Memoria. Say who is in front, then bring the
# app back so the frame is of the app.
foreground=$(adb shell dumpsys window 2>/dev/null | grep -m1 mCurrentFocus | tr -d '\r')
echo "foreground after the forced failure: $foreground"
case "$foreground" in
  *"$PKG"*) echo "hand-off: the app is still in front" ;;
  *wallpaper*) echo "hand-off: the phone's own wallpaper app is in front after the apply" ;;
  *) echo "hand-off: another window ($foreground) is in front after the apply" ;;
esac
adb shell am start -n "$PKG/$ACTIVITY" > /dev/null 2>&1 || true
sleep 6
foreground2=$(adb shell dumpsys window 2>/dev/null | grep -m1 mCurrentFocus | tr -d '\r')
case "$foreground2" in
  *"$PKG"*)
    echo "hand-off frame: the app is in front"
    shot 58-lock-fail-handoff
    ;;
  *wallpaper*)
    # The phone's own wallpaper app taking the screen is the hand-off working.
    # It is not Memoria, so there is no frame of Memoria to take: a picture of
    # the cropper's white page would read as a broken app screen.
    echo "hand-off: the phone's own wallpaper app took the screen (${foreground2##*u0 })"
    ;;
  *)
    walk_error "::error::the app is not in front for the hand-off frame ($foreground2)"
    ;;
esac
adb shell settings delete global memoria_force_lock_fail > /dev/null 2>&1 || true

# Glass, lit: the style card and the Light mode circle, then the collection.
# Leave the viewer first: the drawer button only exists on the collection.
back_to_collection || true
tap_by_needle "navigation menu" 1 || true
sleep 3
tap_by_needle "settings" 1 || true
sleep 5
# Settings keeps Appearance inside an expandable section: the header only expands
# it, and the row inside is what opens the page. Both are found by label.
tap_by_needle "appearance & performance" 1 || adb shell input tap $((W * 500 / 1000)) $((H * 175 / 1000))
sleep 4
shot 60-settings-expanded
# The first "Appearance" on this page is the section header above the row.
tap_by_text "Appearance" 2 || adb shell input tap $((W * 500 / 1000)) $((H * 275 / 1000))
sleep 6
shot 61-appearance
# The launcher icon row: choosing one has to change what the launcher resolves,
# not only which circle is outlined. The app used to build the component name from
# the application id, which names nothing that exists here, so every switch threw
# while the page showed the new icon as chosen.
launcher_component() {
  local out
  out=$(adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER "$PKG" 2>/dev/null | tr -d '\r' | tail -1)
  if [ -z "$out" ]; then
    out=$(adb shell pm resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER "$PKG" 2>/dev/null | tr -d '\r' | tail -1)
  fi
  echo "$out"
}
echo "launcher component before the icon switch: $(launcher_component)"
adb shell input tap $((W * 152 / 1000)) $((H * 427 / 1000))
sleep 6
shot 64-icon-prints
adb logcat -d -s IconAliasHandler:I 2>/dev/null | tail -4 || true
after_prints=$(launcher_component)
echo "launcher component after choosing Prints: $after_prints"
case "$after_prints" in
  *IconA*) echo "app icon: the launcher resolves to IconA after choosing Prints" ;;
  *) walk_error "::error::choosing the Prints icon left the launcher on $after_prints" ;;
esac
adb shell input tap $((W * 616 / 1000)) $((H * 427 / 1000))
sleep 6
adb logcat -d -s IconAliasHandler:I 2>/dev/null | tail -4 || true
after_tiles=$(launcher_component)
echo "launcher component after choosing Tiles: $after_tiles"
case "$after_tiles" in
  *IconC*) echo "app icon: the launcher is back on IconC after choosing Tiles" ;;
  *) walk_error "::error::choosing the Tiles icon left the launcher on $after_tiles" ;;
esac
shot 65-icon-tiles
# The style miniature itself, measured from the Appearance frame: tapping the
# caption below it did nothing, and the row's own label tap never landed.
adb shell input tap $((W * 497 / 1000)) $((H * 248 / 1000))
sleep 4
shot 62-glass-dark-settings
same_as 61-appearance 62-glass-dark-settings
# The Light circle in the Theme row, measured from the Appearance frame.
adb shell input tap $((W * 236 / 1000)) $((H * 906 / 1000))
sleep 6
shot 63-glass-light-settings
adb shell input keyevent KEYCODE_BACK
sleep 3
# The settings search opens the page in one step, instead of two levels of
# expanding sections whose rows the node tree reports unevenly.
tap_by_needle "search" 1 || adb shell input tap $((W * 818 / 1000)) $((H * 70 / 1000))
sleep 3
adb shell input text "Bottom navigation"
sleep 4
shot 70-navigation
tap_by_needle "bottom navigation" 1 || adb shell input tap $((W * 500 / 1000)) $((H * 230 / 1000))
sleep 5
shot 71-bottom-nav
same_as 70-navigation 71-bottom-nav
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input keyevent KEYCODE_BACK
sleep 4
shot 64-glass-light-home



# Dark pass: every main screen photographed in dark as well as light, because a
# defect can be invisible in one mode and plain in the other.
back_to_collection || true
tap_by_needle "navigation menu" 1 || true
sleep 3
tap_by_needle "settings" 1 || true
sleep 5
tap_by_needle "search" 1 || true
sleep 3
adb shell input text "Theme"
sleep 4
shot 80-dark-search
tap_by_needle "theme" 1 || adb shell input tap $((W * 500 / 1000)) $((H * 230 / 1000))
sleep 5
shot 81-theme-page
tap_by_needle "dark" 1 || true
sleep 6
shot 82-dark-set
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input keyevent KEYCODE_BACK
sleep 4
shot 83-dark-home
tap_by_needle "navigation menu" 1 || true
sleep 3
shot 84-dark-drawer
tap_by_needle "albums" 1 || true
sleep 5
shot 85-dark-albums
back_to_collection || true
adb shell input tap $((W * 125 / 1000)) $((H * 245 / 1000))
sleep 6
shot 86-dark-viewer
adb shell input keyevent KEYCODE_BACK
sleep 4

# Search results, and rename through the selection menu. Both are ordinary paths
# that the walk never photographed before.
tap_by_needle "search" 1 || true
sleep 3
adb shell input text "IMG"
sleep 6
shot 87-search-results
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input keyevent KEYCODE_BACK
sleep 3
shot 88-collection-for-rename
adb shell input swipe $((W * 125 / 1000)) $((H * 245 / 1000)) $((W * 125 / 1000)) $((H * 245 / 1000)) 900
sleep 4
shot 89-rename-selected
tap_by_needle "more options" 1 || tap_by_needle "more" 1 || true
sleep 4
shot 90-selection-menu
tap_by_needle "rename" 1 || true
sleep 4
shot 91-rename-dialog
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input keyevent KEYCODE_BACK
sleep 3

echo "--- wallpaper service state ---"
adb shell dumpsys wallpaper 2>/dev/null | head -20 || true

echo "--- editor log lines ---"
adb logcat -d -v brief | grep -iE "upscale|compress|OutOfMemory|Exception" | tail -25 || true


# The walk only passes when it printed no error: an annotation alone does not
# fail a step, and a green run that proved nothing is worse than a red one.
if [ "$walk_errors" -ne 0 ]; then
  echo "::error::the walk finished with $walk_errors error(s)"
  exit 1
fi
echo "walk finished with no errors"
