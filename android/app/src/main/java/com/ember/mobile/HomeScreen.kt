package com.ember.mobile

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** A block with a wavy lower edge. */
private object WaveShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val wave = with(density) { 22.dp.toPx() }
        val base = size.height - wave / 2
        val step = size.width / 4
        return Outline.Generic(
            Path().apply {
                lineTo(size.width, 0f)
                lineTo(size.width, base)
                for (i in 3 downTo 0) {
                    val swing = if (i % 2 == 0) wave else -wave
                    quadraticTo(step * (i + 0.5f), base + swing, step * i, base)
                }
                close()
            },
        )
    }
}

@Composable
fun HomeScreen(
    notice: Notice?,
    drops: List<SentDrop>,
    states: Map<String, SentDropState>,
    nowSeconds: Long,
    enabled: Boolean,
    menu: @Composable () -> Unit,
    onMessage: () -> Unit,
    onPhoto: () -> Unit,
    onFile: () -> Unit,
    onScan: () -> Unit,
    onPaste: () -> Unit,
    onSentList: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var choosing by remember { mutableStateOf(false) }

    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Box(Modifier.navigationBarsPadding()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
                HomeHeader(menu)
                notice?.let { NoticeLine(it, Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp)) }
                Column(Modifier.padding(horizontal = 20.dp)) {
                    SectionTitle(stringResource(R.string.home_send))
                    SendTiles(enabled, onMessage, onPhoto, onFile)
                    SectionTitle(stringResource(R.string.home_drops))
                }
                DropShelf(drops, states, nowSeconds, enabled, onSentList)
            }
            BottomBar(
                enabled, onScan, onPaste, onSentList,
                onNew = { choosing = true },
                Modifier.align(Alignment.BottomCenter),
            )
        }
    }
    if (choosing) {
        NewDropSheet(onDismiss = { choosing = false }) {
            fun then(action: () -> Unit): () -> Unit = {
                choosing = false
                action()
            }
            SendTiles(enabled, then(onMessage), then(onPhoto), then(onFile))
        }
    }
}

@Composable
private fun HomeHeader(menu: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = WaveShape, color = colors.tertiaryContainer, contentColor = colors.onTertiaryContainer) {
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 10.dp, bottom = 30.dp)) {
            Row(Modifier.heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.app_name), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                menu()
            }
            Row(Modifier.padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.home_title),
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineLarge,
                    )
                    Text(stringResource(R.string.home_limit), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
                }
                EmberBuddy(MAX_DROP_HOURS, Modifier.width(128.dp))
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        Modifier.padding(top = 18.dp, bottom = 10.dp).semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
    )
}

@Composable
private fun SendTiles(enabled: Boolean, onMessage: () -> Unit, onPhoto: () -> Unit, onFile: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ActionTile(
            stringResource(R.string.home_message), R.drawable.ic_message, onMessage,
            colors.primaryContainer, colors.onPrimaryContainer, Modifier.fillMaxWidth(),
            note = stringResource(R.string.home_message_note), enabled = enabled,
        )
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionTile(
                stringResource(R.string.home_photo), R.drawable.ic_photo, onPhoto,
                colors.tertiaryContainer, colors.onTertiaryContainer, Modifier.weight(1f).fillMaxHeight(), enabled = enabled,
            )
            ActionTile(
                stringResource(R.string.home_file), R.drawable.ic_file, onFile,
                colors.secondaryContainer, colors.onSecondaryContainer, Modifier.weight(1f).fillMaxHeight(), enabled = enabled,
            )
        }
    }
}

@Composable
private fun DropShelf(
    drops: List<SentDrop>,
    states: Map<String, SentDropState>,
    nowSeconds: Long,
    enabled: Boolean,
    onOpen: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (drops.isEmpty()) {
        Row(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth()
                .background(colors.surfaceContainer, MaterialTheme.shapes.large).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            EmberBuddy(0, Modifier.width(56.dp))
            Text(stringResource(R.string.home_drops_empty), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        drops.forEach { drop ->
            val gone = states[drop.blobId] == SentDropState.Gone
            Surface(onOpen, Modifier.width(148.dp), enabled, MaterialTheme.shapes.large, colors.surfaceContainer) {
                Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmberBuddy(if (gone) 0 else hoursLeft(drop.expiresAt, nowSeconds), Modifier.width(70.dp))
                    Text(
                        stringResource(if (drop.isFile) R.string.home_file else R.string.home_message),
                        Modifier.padding(top = 6.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Chip(
                        when {
                            gone && drop.opensOnce -> stringResource(R.string.chip_opened)
                            gone -> stringResource(R.string.chip_gone)
                            else -> timeLeft(drop.expiresAt, nowSeconds)
                        },
                        lit = !gone,
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomBar(
    enabled: Boolean,
    onScan: () -> Unit,
    onPaste: () -> Unit,
    onSent: () -> Unit,
    onNew: () -> Unit,
    modifier: Modifier,
) {
    Box(modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).fillMaxWidth()) {
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(if (isDark()) MaterialTheme.colorScheme.surfaceVariant else NavBar, MaterialTheme.shapes.large).padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavItem(R.string.nav_home, R.drawable.ic_home, true, {}, Modifier.weight(1f), selected = true)
            NavItem(R.string.nav_scan, R.drawable.ic_scan, enabled, onScan, Modifier.weight(1f))
            Box(Modifier.width(76.dp))
            NavItem(R.string.home_paste, R.drawable.ic_paste, enabled, onPaste, Modifier.weight(1f))
            NavItem(R.string.nav_sent, R.drawable.ic_clock, enabled, onSent, Modifier.weight(1f))
        }
        Surface(
            onNew,
            Modifier.align(Alignment.TopCenter).offset(y = (-22).dp).size(68.dp),
            enabled,
            CircleShape,
            Flame,
            Cocoa,
            border = androidx.compose.foundation.BorderStroke(5.dp, MaterialTheme.colorScheme.background),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.nav_new), Modifier.size(32.dp))
            }
        }
    }
}

@Composable
private fun NavItem(
    label: Int,
    @DrawableRes icon: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    selected: Boolean = false,
) {
    val color = if (selected) Glow else Color(0xFFF6E9DA)
    Column(
        modifier.clip(MaterialTheme.shapes.medium).clickable(enabled, role = Role.Tab, onClick = onClick)
            .heightIn(min = 54.dp).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = color)
        // The bar has a fixed width, so its labels stop growing where they would be cut off.
        val density = LocalDensity.current
        val size = with(density) { (13 * fontScale.coerceAtMost(1.15f)).dp.toSp() }
        Text(
            stringResource(label),
            color = color,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = size),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewDropSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text(
                stringResource(R.string.home_send),
                Modifier.padding(bottom = 14.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
            content()
        }
    }
}
