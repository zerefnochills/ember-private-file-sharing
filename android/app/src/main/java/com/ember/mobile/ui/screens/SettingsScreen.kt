package com.ember.mobile.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ember.mobile.R
import com.ember.mobile.ui.BackBar
import com.ember.mobile.ui.BlockButton
import com.ember.mobile.ui.ButtonStyle
import com.ember.mobile.ui.Display
import com.ember.mobile.ui.EmberIcon
import com.ember.mobile.ui.EmberIcons
import com.ember.mobile.ui.EmberTheme
import com.ember.mobile.ui.EmberType
import com.ember.mobile.ui.Fact
import com.ember.mobile.ui.ItemRow
import com.ember.mobile.ui.LineField
import com.ember.mobile.ui.Note
import com.ember.mobile.ui.Notice
import com.ember.mobile.ui.Page
import com.ember.mobile.ui.Rule

enum class SettingsItem(val title: Int) {
    Relay(R.string.settings_relay),
    Privacy(R.string.settings_privacy),
    Terms(R.string.settings_terms),
    Contact(R.string.settings_contact),
    Licences(R.string.settings_licences),
    Demo(R.string.settings_demo),
    Vectors(R.string.settings_vectors),
}

@Composable
fun SettingsScreen(relay: String, items: List<SettingsItem>, version: String, notice: Notice?, onBack: () -> Unit, onItem: (SettingsItem) -> Unit) {
    val colors = EmberTheme.colors
    Page(bar = { BackBar(stringResource(R.string.settings), onBack) }, notice = notice) {
        Display(stringResource(R.string.wordmark))
        Text(stringResource(R.string.brand_line), Modifier.padding(top = 2.dp, bottom = 28.dp), color = colors.inkSoft, style = EmberType.title)
        Rule(colors.rule)
        items.forEach { item ->
            val facts = when (item) {
                SettingsItem.Relay -> relay
                SettingsItem.Demo -> stringResource(R.string.settings_demo_note)
                SettingsItem.Vectors -> stringResource(R.string.settings_vectors_note)
                else -> null
            }
            ItemRow(stringResource(item.title), facts.takeIf { item == SettingsItem.Relay }, note = facts.takeIf { item != SettingsItem.Relay }, onClick = { onItem(item) }) { EmberIcon(EmberIcons.ArrowOut, null, size = 15.dp) }
            Rule()
        }
        Fact(version, Modifier.padding(top = 16.dp))
    }
}

@Composable
fun RelayScreen(current: String, onBack: () -> Unit, onSave: (String) -> Unit) {
    var host by remember { mutableStateOf(current) }
    Page(
        bar = { BackBar(stringResource(R.string.settings_relay), onBack) },
        actions = { BlockButton(stringResource(R.string.action_save), { onSave(host.trim()) }, enabled = host.isNotBlank()) },
    ) {
        Display(stringResource(R.string.relay_title), Modifier.padding(bottom = 22.dp))
        LineField(host, { host = it }, stringResource(R.string.field_relay), mono = true)
        Note(stringResource(R.string.relay_note), Modifier.padding(top = 10.dp))
    }
}

/** One message that fills the screen: a dead end with a way out. */
@Composable
fun DeadEndScreen(title: String, note: String, action: String, onAction: () -> Unit, onBack: () -> Unit) {
    Page(
        bar = { BackBar("", onBack) },
        actions = { BlockButton(action, onAction, style = ButtonStyle.Outline) },
    ) {
        Display(title, Modifier.padding(top = 40.dp))
        Text(note, Modifier.padding(top = 16.dp), color = EmberTheme.colors.inkSoft)
    }
}
