package io.github.girafic.viewerforpenpot

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.girafic.viewerforpenpot.model.PenpotLink

/**
 * The files opened last as launcher shortcuts (touch and hold the app's icon), the Android
 * side of the iOS app's files in Spotlight and Shortcuts (`FileDirectory`).
 *
 * Each file is a dynamic shortcut `<account id>/<file id>` that opens its Penpot link
 * (`viewerforpenpot://open?url=`) with the account it was opened with
 * ([EXTRA_ACCOUNT_ID]), so two accounts on one server keep their own files. The launcher
 * keeps the newest few ([ShortcutManagerCompat.pushDynamicShortcut] drops the oldest).
 * Forgetting an account (the user's own Log Out, removing it) removes its files; a file the
 * server says is gone leaves.
 */
object RecentFileShortcuts {
    /** The account a shortcut opens its file with. */
    const val EXTRA_ACCOUNT_ID = "io.github.girafic.viewerforpenpot.extra.ACCOUNT_ID"

    private fun id(accountID: String, fileID: String) = "$accountID/$fileID"

    /** The file [name] was opened with [accountID]: it becomes the newest shortcut. */
    fun noteOpened(context: Context, accountID: String, server: String, fileID: String, teamID: String?, name: String) {
        if (name.isBlank()) return
        val link = PenpotLink.file(server, fileID, teamID) ?: return
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link.appURL), context, MainActivity::class.java)
            .putExtra(EXTRA_ACCOUNT_ID, accountID)
        val shortcut = ShortcutInfoCompat.Builder(context, id(accountID, fileID))
            .setShortLabel(name)
            .setLongLabel(name)
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_file))
            .setIntent(intent)
            .build()
        runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, shortcut) }
    }

    /** A file the server says is gone (or one may no longer read). */
    fun remove(context: Context, accountID: String, fileID: String) {
        runCatching { ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(id(accountID, fileID))) }
    }

    /** Every file of an account the user forgets. */
    fun forget(context: Context, accountID: String) {
        val ids = runCatching { ShortcutManagerCompat.getDynamicShortcuts(context) }.getOrDefault(emptyList())
            .map { it.id }.filter { it.startsWith("$accountID/") }
        if (ids.isNotEmpty()) runCatching { ShortcutManagerCompat.removeDynamicShortcuts(context, ids) }
    }
}
