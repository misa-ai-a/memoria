# Known defects

Things that are wrong in the code and not fixed yet, written down so they are not lost.
Each entry says what happens, where, and what the fix is.

## 1. Deleting a photo on Android 10 or later needs the system's consent, and the app does not ask for it

**What happens.** `TrashStore.canDelete()` returns `true` unconditionally on API 29 and above
(`TrashStore.java`), on the assumption that "MediaStore handles its own consent". It does not
handle it for us: removing a photo the app did not create needs
`MediaStore.createDeleteRequest()` and the user's tap on the system dialog (Android 11+), or a
`RecoverableSecurityException` flow (Android 10).

So on a 10+ phone every delete of someone else's photo fails the way it did on the test phone:
the resolver throws, the exception is caught, `rows` stays 0, the file is still there, the Trash
copy is thrown away, and the run ends with "Nothing could be moved to Trash".

**Why it is not fixed yet.** The test phone is Android 9, where the path cannot be exercised.
Shipping an untested consent flow would replace a known failure with an unknown one.

**What the fix looks like.** In `TrashStore.deleteFile()`, catch `RecoverableSecurityException`
and the `createDeleteRequest` refusal, collect the URIs, ask the activity to launch the system
request, and retry the deletes when the answer comes back. `canDelete()` stops lying: it returns
"yes", "no", or "needs the user's consent".

## 2. Under investigation: a granted WRITE permission that does not delete other apps' files

On the Android 9 test phone the permission is granted, the app can delete files it created, and
every file created by another app is refused with `rows=0` and the file still on disk. Two
explanations fit that: the permission is not effective at the OS level (the phone maker's own
storage switch), or the delete path itself is wrong.

The delete log now carries a probe line (can the app create and remove its own file in Pictures
and in DCIM/Camera) plus the path, the plain `File.delete()` result and the swallowed exception
per item. Those lines decide it. Until they do, do not "fix" this by changing the manifest.
