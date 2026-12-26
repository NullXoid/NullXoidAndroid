package com.nullxoid.android.edge.vault

import android.content.Context
import android.content.res.ColorStateList
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView

/** Retains normal accessible editing while excluding text from Android saved state and autofill. */
private class PrivateEdit(context: Context, secret: Boolean, maxUtf8Bytes: Int?) : EditText(context) {
    var rejected: () -> Unit = {}
    var edited: (String) -> Unit = {}
    private var replacing = false

    init {
        isSaveEnabled = false
        isSaveFromParentEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        freezesText = false
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_FLAG_MULTI_LINE
        imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            if (secret) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NONE
        if (secret) setSingleLine(true) else {
            minLines = 3
            maxLines = 8
            gravity = Gravity.START or Gravity.TOP
        }
        val maxBytes = maxUtf8Bytes ?: if(secret) 128 else VaultController.MAX_NOTE_CHARS
        filters = arrayOf(InputFilter { source,start,end,old,from,to ->
            val candidate=buildString { append(old,0,from);append(source,start,end);append(old,to,old.length) }
            val bytes=candidate.toByteArray(Charsets.UTF_8)
            try { if(bytes.size<=maxBytes) null else { post { rejected() }; old.subSequence(from,to) } }
            finally { bytes.fill(0) }
        })
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (!replacing) edited(s?.toString().orEmpty())
            }
        })
    }

    fun show(value: String) {
        if (text.contentEquals(value)) return
        replacing = true
        try {
            setText(value)
            setSelection(length())
        } finally { replacing = false }
    }
}

@Composable
internal fun PrivateField(label: String, value: String, secret: Boolean, enabled: Boolean, maxUtf8Bytes: Int? = null, minLines: Int = 3, limitHit: ()->Unit = {}, singleLineSearch: Boolean = false, showLabel: Boolean = true, changed: (String) -> Unit) {
    val foreground = MaterialTheme.colorScheme.onSurface.toArgb()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val accent = MaterialTheme.colorScheme.primary
    val line = remember(muted, accent) {
        ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(accent.toArgb(), muted))
    }
    Column {
        if (showLabel && value.isNotEmpty() && label != "Message") Text(label, style = MaterialTheme.typography.labelLarge)
        AndroidView(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            factory = { context -> PrivateEdit(context, secret, maxUtf8Bytes).apply {
                if (!showLabel) background=null
                if (singleLineSearch) {
                    setSingleLine(true)
                    imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_SEARCH
                    setOnEditorActionListener { _, action, _ ->
                        if (action != EditorInfo.IME_ACTION_SEARCH) false else {
                            context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
                            clearFocus()
                            true
                        }
                    }
                }
            } },
            onReset = null,
            onRelease = { input -> input.edited = {}; input.show("") },
            update = { input ->
                if (!secret && !singleLineSearch) {
                    input.minLines=minLines
                    input.maxLines=maxOf(minLines, if (minLines==1) 3 else 12)
                }
                input.setTextColor(foreground)
                input.setHintTextColor(muted)
                // The native widget otherwise keeps its dark Android theme in a light journal.
                if (input.backgroundTintList !== line) {
                    input.backgroundTintList = line
                    input.textCursorDrawable?.mutate()?.setTint(accent.toArgb())
                    input.highlightColor = accent.copy(alpha = .27f).toArgb()
                }
                input.hint = label
                input.isEnabled = enabled
                input.rejected=limitHit
                input.edited = changed
                input.show(value)
            }
        )
    }
}
