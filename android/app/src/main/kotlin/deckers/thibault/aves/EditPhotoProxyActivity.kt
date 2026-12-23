package deckers.thibault.aves

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * The gallery's own photo editor, as one entry in the system's Edit chooser.
 *
 * The chooser offers this beside every other app that can edit an image, so the
 * owner picks where the photo goes instead of the gallery deciding for him. The
 * activity exists only to give that entry a name of its own and to hand the file
 * back to the main activity, which already knows how to open the editor for an
 * EDIT intent.
 */
class EditPhotoProxyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val source = intent
        val forward = Intent(this, MainActivity::class.java).apply {
            // Our own editor, not the plain one kept for EDIT intents from other
            // apps: this entry is the gallery's own.
            action = "$packageName.EDIT_PHOTO"
            setDataAndType(source?.data, source?.type)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(forward)
        finish()
    }
}
