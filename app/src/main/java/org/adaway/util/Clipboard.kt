package org.adaway.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import org.adaway.R

object Clipboard {
    @JvmStatic
    fun copyHostToClipboard(context: Context, host: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Host", host))
        Toast.makeText(
            context,
            context.getString(R.string.clipboard_host_copied),
            Toast.LENGTH_SHORT
        ).show()
    }
}
