package com.ember.mobile

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/** The line above the main button: progress, a result, or what went wrong. */
data class Notice(val text: String, val isError: Boolean = false, val busy: Boolean = false)

/** One screen: a top bar, scrolling content, and actions that stay in reach at the bottom. */
@Composable
fun ScreenFrame(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    notice: Notice? = null,
    bottom: (@Composable ColumnScope.() -> Unit)? = null,
    scrolls: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(start = if (onBack == null) 20.dp else 14.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    FilledIconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.action_back))
                    }
                    Spacer(Modifier.width(12.dp))
                }
                Text(
                    title,
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                actions()
            }
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
                content = content,
            )
            if (bottom != null || notice != null) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    notice?.let { NoticeLine(it) }
                    bottom?.invoke(this)
                }
            }
        }
    }
}

@Composable
fun NoticeLine(notice: Notice, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (notice.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceContainer)
        }
        Text(
            notice.text,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = if (notice.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            style = if (notice.isError) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The card at the top of a screen: what is going on, told by Ember. */
@Composable
fun BuddyCard(
    title: String,
    hours: Int,
    modifier: Modifier = Modifier,
    timeLeft: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), MaterialTheme.shapes.large, colors.tertiaryContainer, colors.onTertiaryContainer) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    Modifier.weight(1f).padding(end = 12.dp).semantics { heading() },
                    style = MaterialTheme.typography.headlineLarge,
                )
                EmberBuddy(hours, Modifier.width(98.dp))
            }
            if (hours > 0) HourStrip(hours, Modifier.padding(top = 14.dp))
            timeLeft?.let { Text(it, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall) }
        }
    }
}

/** A small rounded status, such as the time a drop has left. */
@Composable
fun Chip(text: String, lit: Boolean, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier
            .background(if (lit) Flame else Coal.copy(alpha = 0.3f), CircleShape)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        color = if (lit) Cocoa else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
    )
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true, @DrawableRes icon: Int? = null) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) { ButtonLabel(text, icon) }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true, @DrawableRes icon: Int? = null) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        enabled = enabled,
        shape = CircleShape,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outlineVariant),
    ) { ButtonLabel(text, icon, MaterialTheme.colorScheme.onSurface) }
}

@Composable
private fun ButtonLabel(text: String, @DrawableRes icon: Int?, color: Color = Color.Unspecified) {
    if (icon != null) {
        Icon(
            painterResource(icon), null, Modifier.size(22.dp),
            tint = if (color == Color.Unspecified) androidx.compose.material3.LocalContentColor.current else color,
        )
        Spacer(Modifier.width(10.dp))
    }
    Text(text, color = color, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
}

/** A big home-screen button with its icon in a circle. */
@Composable
fun ActionTile(
    text: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    note: String? = null,
    enabled: Boolean = true,
) {
    val badge = @Composable {
        Box(Modifier.size(50.dp).background(Cream.copy(alpha = 0.8f), CircleShape), Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(26.dp), tint = Cocoa)
        }
    }
    val label = @Composable {
        Column {
            Text(text, style = MaterialTheme.typography.titleMedium)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
    Surface(onClick, modifier, enabled, MaterialTheme.shapes.large, container, content) {
        // Large system text does not fit beside the icon in a half-width tile.
        if (note == null && LocalDensity.current.fontScale > 1.3f) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                badge()
                label()
            }
        } else {
            Row(
                Modifier.heightIn(min = 84.dp).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                badge()
                label()
            }
        }
    }
}

/** A setting with a plain explanation; the whole row is the switch. */
@Composable
fun SwitchRow(title: String, note: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 64.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun EmberTextField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    password: Boolean = false,
    isError: Boolean = false,
    supporting: String? = null,
    minLines: Int = 1,
    maxLines: Int = if (minLines == 1) 1 else Int.MAX_VALUE,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(label) },
        isError = isError,
        supportingText = supporting?.let { { Text(it, style = MaterialTheme.typography.bodySmall) } },
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        singleLine = maxLines == 1,
        minLines = minLines,
        maxLines = maxLines,
        shape = MaterialTheme.shapes.medium,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            errorContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    )
}
