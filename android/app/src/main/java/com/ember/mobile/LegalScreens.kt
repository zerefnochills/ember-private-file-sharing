package com.ember.mobile

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TermsAcceptanceScreen(
    onAccept: () -> Unit,
    onContact: () -> Unit,
    onPrivacy: () -> Unit,
) {
    var checked by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val terms = remember(context) { loadBundledDocument(context, "terms-of-use.md") }

    ScreenFrame(
        stringResource(R.string.terms_title),
        bottom = {
            Row(
                Modifier.fillMaxWidth()
                    .toggleable(checked, role = Role.Checkbox, onValueChange = { checked = it })
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Checkbox(checked = checked, onCheckedChange = null)
                Text(stringResource(R.string.terms_accept_checkbox))
            }
            PrimaryButton(stringResource(R.string.terms_accept_button), onAccept, enabled = checked)
        },
    ) {
        Text(terms, style = MaterialTheme.typography.bodyMedium)
        TextButton(modifier = Modifier.heightIn(min = 48.dp), onClick = onPrivacy) {
            Text(stringResource(R.string.privacy_policy))
        }
        TextButton(modifier = Modifier.heightIn(min = 48.dp), onClick = onContact) {
            Text(stringResource(R.string.contact_grievance))
        }
    }
}

@Composable
fun PrivacyPolicyDialog(onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val policy = remember(context) {
        loadBundledDocument(context, "privacy-policy.md")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.privacy_policy_title)) },
        text = {
            Column(modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text(policy, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(modifier = Modifier.heightIn(min = 48.dp), onClick = onDismiss) {
                Text(stringResource(R.string.legal_close))
            }
        },
    )
}

fun loadBundledDocument(context: Context, name: String): AnnotatedString =
    context.assets.open(name).bufferedReader(Charsets.UTF_8).use { markdownToReadableText(it.readText()) }

/** Shows the bundled legal documents: headings, bullets and paragraphs, no other Markdown. */
internal fun markdownToReadableText(markdown: String): AnnotatedString = buildAnnotatedString {
    val heading = SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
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
            plain.startsWith("- ") || plain.startsWith("* ") -> append("• ${plain.drop(2)}")
            else -> append(plain)
        }
    }
}
