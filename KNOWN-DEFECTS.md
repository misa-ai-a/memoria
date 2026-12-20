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

## Resolved: emptying the Trash ran on the drawing thread

Fixed in 1.21.3. Permanent removal now runs through `PurgeJob` - its own thread, the shared sheet
with "N of M", the current name and a Stop, a per-item log line, an end line that says how many went
and how many stayed, and the list rebuilt when it ends. `TrashStore.list()` no longer purges as a
side effect, which was the other half of the defect: every read of the bin deleted expired items on
whatever thread happened to be reading. Expired items are now removed on their own thread from
`onResume`, and the screen is rebuilt only if something went.

## Resolved: the delete log wrote into Pictures and DCIM/Camera on every run

Fixed in 1.21.3. The probe is read-only now: permission, the phone's app-ops answer, the storage
state, the volume the item is on, and whether its own folder is there, readable and writable. It no
longer creates or removes any file to find that out.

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
