package com.divya.memoria;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.File;
import java.util.List;

/**
 * The memory card, reached the only way Android allows: the user picks the folder once, the grant is
 * kept across restarts, and deletes go through the documents provider instead of a plain File.
 *
 * Nothing here runs for a photo on the phone's own storage. This is only for the card, and only
 * after he has allowed it.
 */
public final class CardStore {

    /** What the last card delete saw, for the log. */
    public static volatile String lastError = "";

    private CardStore() { }

    public static Uri tree(Context c) {
        String s = Prefs.cardTree(c);
        return s == null || s.length() == 0 ? null : Uri.parse(s);
    }

    /** True when a grant is held right now - a card pulled out and put back keeps it, cleared data does not. */
    public static boolean has(Context c) {
        Uri t = tree(c);
        if (t == null) return false;
        try {
            ContentResolver cr = c.getContentResolver();
            List<UriPermission> held = cr.getPersistedUriPermissions();
            if (held == null) return false;
            for (UriPermission p : held) {
                if (t.equals(p.getUri()) && p.isWritePermission()) return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    public static Intent picker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        return i;
    }

    /** Keeps the grant for good. False when the picker came back without write access. */
    public static boolean take(Context c, Uri uri) {
        if (uri == null) return false;
        try {
            c.getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Throwable t) {
            lastError = "grant:" + t.getClass().getSimpleName();
            return false;
        }
        Prefs.setCardTree(c, uri.toString());
        Prefs.setCardDeclined(c, false);
        return true;
    }

    /**
     * The documents id of a file path, or null when the granted folder does not contain it.
     *
     * The tree's document id carries the volume's own id - a card's serial like 1A2B-3C4D - while the
     * file path carries the mount name, which on some phones is a different string for the same card
     * (/storage/sdcard1). Comparing the two was why a granted card still came back as "no access":
     * they are never equal. The volume id from the tree is used to build the document id, and the
     * mount name only to work out the path inside the volume.
     */
    private static String docIdFor(Context c, Uri tree, String path) {
        if (tree == null || path == null) return null;
        String treeId;
        try { treeId = DocumentsContract.getTreeDocumentId(tree); } catch (Throwable t) {
            lastError = "the allowed folder has no id";
            return null;
        }
        int colon = treeId.indexOf(':');
        if (colon < 0) {
            lastError = "the allowed folder does not name a volume";
            return null;
        }
        String vol = treeId.substring(0, colon);
        String base = treeId.substring(colon + 1);

        // which volume root is this file on, and is it the one that was granted
        String root;
        if ("primary".equals(vol)) {
            root = Volumes.primaryRoot();
        } else {
            java.util.List<String> cards = Volumes.removableRoots(c);
            String named = null;
            for (String r : cards) if (r.endsWith("/" + vol)) named = r;
            if (named != null) {
                root = named;
            } else if (cards.size() == 1) {
                // one card in the phone and the phone calls it something else: same volume, other name
                root = cards.get(0);
            } else if (cards.isEmpty()) {
                lastError = "the memory card the folder was on is not in the phone";
                return null;
            } else {
                lastError = "more than one card is in the phone and the allowed folder names none of them";
                return null;
            }
        }
        if (root == null || !(path.equals(root) || path.startsWith(root + "/"))) {
            lastError = "the allowed folder is on a different volume";
            return null;
        }
        String rel = path.substring(root.length());
        while (rel.startsWith("/")) rel = rel.substring(1);
        // a path can never leave the folder it was granted, however it is written
        if (rel.length() == 0 || rel.startsWith("/") || rel.contains("..") || rel.contains("\\")) return null;
        if (base.length() > 0 && !rel.startsWith(base + "/")) {
            lastError = "the allowed folder does not contain it";
            return null;
        }
        return vol + ":" + rel;
    }

    public static boolean covers(Context c, String path) {
        return has(c) && docIdFor(c, tree(c), path) != null;
    }

    /** Removes one file from the card. True only when it is really gone. */
    public static boolean delete(Context c, String path) {
        lastError = "";
        Uri t = tree(c);
        if (t == null) { lastError = "no folder allowed"; return false; }
        String docId = docIdFor(c, t, path);
        if (docId == null) {
            if (lastError.length() == 0) lastError = "the allowed folder does not contain it";
            return false;
        }
        try {
            Uri doc = DocumentsContract.buildDocumentUriUsingTree(t, docId);
            DocumentsContract.deleteDocument(c.getContentResolver(), doc);
        } catch (Throwable e) {
            lastError = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : "(" + e.getMessage() + ")");
            return false;
        }
        // the gallery's index still holds the row; the file is gone, so a scan drops it
        try { MediaScannerConnection.scanFile(c, new String[]{path}, null, null); } catch (Throwable ignored) { }
        return !new File(path).exists();
    }
}
