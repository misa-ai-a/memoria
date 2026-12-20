# Known defects

Things that are wrong in the code and not fixed yet, written down so they are not lost.
Each entry says what happens, where, and what the fix is.

## 1. Deleting a photo on Android 10 or later needs the system's consent, and the app does not ask for it

**What happens.** `TrashStore.canDelete()` returns `true` unconditionally on API 29 and above, on
the assumption that "MediaStore handles its own consent". It does not handle it for us: removing a
photo the app did not create needs `MediaStore.createDeleteRequest()` and the user's tap on the
system dialog (Android 11+), or a `RecoverableSecurityException` flow (Android 10).

So on a 10+ phone every delete of someone else's photo fails the way it did on the test phone
before the card fix: the resolver throws, the exception is caught, `rows` stays 0, the file is
still there, the Trash copy is thrown away, and the run ends with "Nothing could be moved".

**Why it is not fixed yet.** The test phone is Android 9, where this path cannot be exercised.
Shipping an untested consent flow would replace a known failure with an unknown one.

**What the fix looks like.** In `TrashStore.deleteFile()`, catch `RecoverableSecurityException`
and the `createDeleteRequest` refusal, collect the URIs, ask the activity to launch the system
request, and retry the deletes when the answer comes back. `canDelete()` stops lying: it returns
"yes", "no", or "needs the user's consent".

## 2. A photo restored from a memory card does not go back to the card

**What happens.** `TrashStore.restore()` puts the file back in the folder it came from only when
that folder is writable. A card folder never is, so a photo that came off the card is restored to
`Pictures/Memoria` on the phone instead. The photo comes back and the Trash entry is cleared, so
nothing is lost - but it is not where he left it, and a recovery feature that quietly changes
where a file lives is the kind of small dishonesty that erodes trust in it.

**Why it is not fixed yet.** It needs the card grant extended from deleting to writing, which is
the same `DocumentsContract` route but a different operation (`createDocument` plus a byte copy),
and the test phone is mid-test on the delete fix.

**What the fix looks like.** In `TrashStore.restore()`, when the original folder is on a removable
volume and `CardStore.covers()` holds, create the document in that folder through
`DocumentsContract.createDocument()`, write the bytes to its descriptor, then scan the path. When
the grant is missing, keep the current fallback and say so on screen instead of only in the log.

## 3. Emptying the Trash runs on the drawing thread, one item at a time, with no count and no stop

**What happens.** `TrashActivity.confirmDeleteSelected()` loops over the selected entries inside the
dialog's click listener, calling `TrashStore.deleteForever()` for each on the UI thread. The same
screen calls `TrashStore.purge()` from `refresh()`, also on the UI thread, and purge removes every
expired entry. This is the exact defect the delete job was built to fix - a loop of file work on the
drawing thread, no numbers, no way to stop - still present in the one screen whose job is removal.
On a phone with a few hundred trashed videos it will freeze, and a freeze during a permanent delete
looks exactly like a crash.

**Why it is not fixed yet.** It is the Trash screen, not the gallery, and the delete job it should
reuse already exists (`DeleteJob` / `JobSheet`), so the work is small; it simply has not been the
bug he reported.

**What the fix looks like.** A `PurgeJob` with the same shape as `DeleteJob`: its own thread, the
shared sheet with "N of M" and Stop, a per-item log line, an honest end line ("12 removed for good,
stopped - 4 still in Trash"), and the list reloaded when it ends. `purge()` moves behind the same
job and out of `refresh()`.

## 4. The delete log writes a file into Pictures and DCIM/Camera on every run

**What happens.** `TrashStore.probe()` tests whether the app can write where photos live by creating
a one-byte file and deleting it, in both `Pictures` and `DCIM/Camera`, at the start of every delete
run. It was built to answer one question - is the permission effective - and that question is now
answered. Leaving it in means the app touches two of his folders on every delete, which is not
something a gallery should keep doing once it has learned what it needed to know.

**Why it is not fixed yet.** It is a build change, and the next build is whatever he reports.

**What the fix looks like.** Keep the read-only facts (permission, the phone's app-ops answer, the
volume the item is on, whether the item's own folder is listable) and drop the two writes.

## Resolved: "nothing could be moved to Trash" on the Android 9 test phone

Kept for the record, because the wrong answers are worth remembering. The permission was granted
and working - the app could delete files on the phone's own storage and could not delete files on
the memory card. Since API 19 an app cannot write to removable storage through a plain `File`,
whatever its storage permission says, so both the MediaStore row delete and `File.delete()`
failed on the same card files the app could read perfectly.

The fix is in 1.20.8: `Volumes` names the volume of each file, `CardStore` reaches the card through
the folder picker (`ACTION_OPEN_DOCUMENT_TREE` with a persisted grant) and deletes through
`DocumentsContract.deleteDocument`, and no copy is paid before the delete is known to be possible.
The probe in the delete log now tests the volume the item is actually on, not the convenient one.
