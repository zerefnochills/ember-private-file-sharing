package com.ember.mobile

import android.content.Context
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.ember.mobile.ui.BackBar
import com.ember.mobile.ui.BlockButton
import com.ember.mobile.ui.Display
import com.ember.mobile.ui.EmberIcon
import com.ember.mobile.ui.EmberIcons
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.EmberType
import com.ember.mobile.ui.Page
import com.ember.mobile.ui.QuietAction
import com.ember.mobile.ui.Rule

/** First run: what Ember is in one sentence, then the terms. */
@Composable
fun TermsAcceptanceScreen(onAccept: () -> Unit, onContact: () -> Unit, onPrivacy: () -> Unit) {
    var checked by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val colors = EmberTheme.colors
    val terms = remember(context) { loadBundledDocument(context, "terms-of-use.md") }

    Page(
        actions = {
            Row(
                Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = { checked = it }).heightIn(min = 48.dp),
                Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
            ) {
                Box(Modifier.size(24.dp).border(1.6.dp, colors.ink), Alignment.Center) {
                    if (checked) EmberIcon(EmberIcons.Check, null, size = 18.dp)
                }
                Text(stringResource(R.string.terms_accept_checkbox))
            }
            BlockButton(stringResource(R.string.terms_accept_button), onAccept, enabled = checked)
        },
    ) {
        EmberIcon(EmberIcons.Mark, null, Modifier.padding(top = 26.dp, bottom = 18.dp), 44.dp)
        Display(stringResource(R.string.campaign))
        Text(stringResource(R.string.first_run_note), Modifier.padding(top = 14.dp, bottom = 26.dp), color = colors.inkSoft)
        Rule(colors.rule)
        Text(stringResource(R.string.terms_title), Modifier.padding(top = 16.dp, bottom = 10.dp), style = EmberType.title)
        Text(terms)
        QuietAction(stringResource(R.string.settings_privacy), EmberIcons.Document, onPrivacy, Modifier.padding(top = 12.dp))
        QuietAction(stringResource(R.string.settings_contact), EmberIcons.Message, onContact)
    }
}

@Composable
fun DocumentScreen(title: String, asset: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val text = remember(context, asset) { loadBundledDocument(context, asset) }
    Page(bar = { BackBar(title, onBack) }) { Text(text, Modifier.padding(top = 8.dp)) }
}

fun loadBundledDocument(context: Context, name: String): AnnotatedString =
    context.assets.open(name).bufferedReader(Charsets.UTF_8).use { markdownToReadableText(it.readText()) }

/** Shows the bundled legal documents: headings, bullets and paragraphs, no other Markdown. */
internal fun markdownToReadableText(markdown: String): AnnotatedString = buildAnnotatedString {
    val heading = SpanStyle(fontWeight = FontWeight.Bold)
    var blankBefore = true
    for (line in markdown.lineSequence().map { it.trim().removePrefix(">").trim() }) {
        // The document title is already the title of the screen.
        if (line.isEmpty() || line == "---" || line.startsWith("# ")) {
            if (!blankBefore) append("\n\n")
            blankBefore = true
            continue
        }
        if (!blankBefore) append("\n")
        blankBefore = false
        val plain = line
            .replace(Regex("\\*\\*(.*?)\\*\\*"), "$1")
            .replace(Regex("(?<!^)\\*(.*?)\\*|^\\*(?! )(.*?)\\*"), "$1$2")
            .replace(Regex("`([^`]+)`"), "$1")
        when {
            plain.startsWith("#") -> withStyle(heading) { append(plain.trimStart('#').trim()) }
            plain.startsWith("- ") || plain.startsWith("* ") -> append("\u2022 ${plain.drop(2)}")
            else -> append(plain)
        }
    }
}
