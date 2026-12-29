package app.goke.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

sealed interface ClipboardReadResult {
    data class Text(
        val value: String,
    ) : ClipboardReadResult

    data object Empty : ClipboardReadResult

    data object Unavailable : ClipboardReadResult
}

internal fun readClipboardTextSafely(
    ctx: Context,
    trim: Boolean = false,
): ClipboardReadResult {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return ClipboardReadResult.Unavailable
    return readClipboardTextSafely(
        readPrimaryClip = { cm.primaryClip },
        coerceItemText = { item -> item.coerceToText(ctx) },
        trim = trim,
    )
}

internal fun readClipboardTextSafely(
    readPrimaryClip: () -> ClipData?,
    coerceItemText: (ClipData.Item) -> CharSequence?,
    trim: Boolean = false,
): ClipboardReadResult =
    try {
        val clip = readPrimaryClip()
        if (clip == null || clip.itemCount <= 0) {
            ClipboardReadResult.Empty
        } else {
            val raw = coerceItemText(clip.getItemAt(0))?.toString().orEmpty()
            val text = if (trim) raw.trim() else raw
            if (text.isBlank()) ClipboardReadResult.Empty else ClipboardReadResult.Text(text)
        }
    } catch (_: SecurityException) {
        ClipboardReadResult.Unavailable
    }
