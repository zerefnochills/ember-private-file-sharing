package com.ember.mobile.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Ember's own icons: a 24 unit grid, one stroke width, square cuts. The same path data is in
 * web-receiver/ui.js.
 */
object EmberIcons {
    private fun icon(name: String, stroke: String, fill: String? = null): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                addPathNodes(stroke), stroke = SolidColor(Color.Black), strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter, strokeLineMiter = 8f,
            )
            fill?.let { addPath(addPathNodes(it), fill = SolidColor(Color.Black)) }
        }.build()

    val Send = icon("Send", "M21.5 2.5 L2.8 9.2 L10 14 L14.8 21.2 Z M10 14 L21.5 2.5")
    val Receive = icon("Receive", "M12 2.5 V14.5 M7.3 9.8 L12 14.5 L16.7 9.8 M3 14.5 V20.5 H21 V14.5")
    val Activity = icon("Activity", "M8.5 5 H21.5 M8.5 12 H21.5 M8.5 19 H21.5", "M2.5 3.9 h2.2 v2.2 h-2.2 z M2.5 10.9 h2.2 v2.2 h-2.2 z M2.5 17.9 h2.2 v2.2 h-2.2 z")
    val Settings = icon(
        "Settings",
        "M10.31 5.10 L10.38 2.54 L13.62 2.54 L13.69 5.10 L15.68 5.92 L17.54 4.17 L19.83 6.46 L18.08 8.32 L18.90 10.31 L21.46 10.38 L21.46 13.62 " +
            "L18.90 13.69 L18.08 15.68 L19.83 17.54 L17.54 19.83 L15.68 18.08 L13.69 18.90 L13.62 21.46 L10.38 21.46 L10.31 18.90 L8.32 18.08 " +
            "L6.46 19.83 L4.17 17.54 L5.92 15.68 L5.10 13.69 L2.54 13.62 L2.54 10.38 L5.10 10.31 L5.92 8.32 L4.17 6.46 L6.46 4.17 L8.32 5.92 Z " +
            "M12 8.8 A3.2 3.2 0 1 1 11.99 8.8 Z",
    )
    val Message = icon("Message", "M3.5 4.5 H20.5 V16.5 H10.5 L6 20.5 V16.5 H3.5 Z")
    val Photo = icon("Photo", "M2.8 4.8 H21.2 V19.2 H2.8 Z M2.8 16.6 L8.6 10.4 L15.8 18.4 M12.6 14.6 L15.8 11.4 L21.2 16.6")
    val Plus = icon("Plus", "M12 3.5 V20.5 M3.5 12 H20.5")
    val Close = icon("Close", "M4.5 4.5 L19.5 19.5 M19.5 4.5 L4.5 19.5")
    val Back = icon("Back", "M21.5 12 H3.2 M10.2 4.8 L3 12 L10.2 19.2")
    val Pencil = icon("Pencil", "M3.5 20.5 L4.8 15.4 L16.4 3.8 L20.2 7.6 L8.6 19.2 Z M13.7 6.5 L17.5 10.3")
    val Clock = icon("Clock", "M12 2.8 A9.2 9.2 0 1 1 11.99 2.8 Z M12 6.8 V12.4 L15.8 14.8")
    val Eye = icon("Eye", "M1.8 12 C4.8 7.2 8 5.2 12 5.2 S19.2 7.2 22.2 12 C19.2 16.8 16 18.8 12 18.8 S4.8 16.8 1.8 12 Z M12 9 A3 3 0 1 1 11.99 9 Z")
    val Folder = icon("Folder", "M2.8 4.8 H9.4 L11.6 7.6 H21.2 V19.2 H2.8 Z")
    val Share = icon("Share", "M12 15 V2.8 M7.4 7.4 L12 2.8 L16.6 7.4 M7.6 10.6 H3.8 V21.2 H20.2 V10.6 H16.4")
    val Copy = icon("Copy", "M2.8 2.8 H15.4 V15.4 H2.8 Z M8.6 15.4 V21.2 H21.2 V8.6 H15.4")
    val ArrowOut = icon("ArrowOut", "M5 19 L18.8 5.2 M8.4 5 H19 V15.6")
    val Scan = icon("Scan", "M2.8 8.4 V2.8 H8.4 M15.6 2.8 H21.2 V8.4 M21.2 15.6 V21.2 H15.6 M8.4 21.2 H2.8 V15.6 M6.4 12 H17.6")
    val Link = icon("Link", "M9.4 14.6 L14.6 9.4 M11 6.6 L13.6 4 A4.5 4.5 0 0 1 20 10.4 L17.4 13 M13 17.4 L10.4 20 A4.5 4.5 0 0 1 4 13.6 L6.6 11")
    val Check = icon("Check", "M3.5 12.6 L9.4 18.5 L20.5 6")
    val Lock = icon("Lock", "M4.8 10.4 H19.2 V21.2 H4.8 Z M8 10.4 V7 A4 4 0 0 1 16 7 V10.4 M12 14 V17.6")
    val Cover = icon("Cover", "M3 5 H21 M3 19 H14", "M3 9 H21 V15 H3 Z")
    val Stamp = icon("Stamp", "M4 21 H20 M4.8 17.6 V13.6 H10 V11 L8.6 6.4 A3.5 3.5 0 0 1 15.4 6.4 L14 11 V13.6 H19.2 V17.6 Z")
    val TakeBack = icon("TakeBack", "M8.6 4.4 L3.4 9.6 L8.6 14.8 M3.4 9.6 H15 A5.2 5.2 0 0 1 15 20 H8.4")
    val Redo = icon("Redo", "M15.4 4.4 L20.6 9.6 L15.4 14.8 M20.6 9.6 H9 A5.2 5.2 0 0 0 9 20 H15.6")
    val Alert = icon("Alert", "M12 3 L22 20.6 H2 Z M12 9.6 V15", "M11.2 16.6 h1.6 v1.6 h-1.6 z")
    val Document = icon("Document", "M5 2.8 H14.2 L19 7.6 V21.2 H5 Z M14 2.8 V7.8 H19")
    val Flag = icon("Flag", "M5 22 V3.2 H19.2 L16 8 L19.2 12.8 H5")
    val Block = icon("Block", "M12 2.8 A9.2 9.2 0 1 1 11.99 2.8 Z M5.5 5.5 L18.5 18.5")

    val MARK_BARS = listOf("M2 65 L165 2 V55 L50 104 V146 L2 165 Z", "M2 174 L165 112 V164 L18 222 L2 213 Z")

    /** The mark: two folded bars. */
    val Mark: ImageVector = ImageVector.Builder("Mark", 24.dp, 32.dp, 168f, 224f).apply {
        for (d in MARK_BARS) {
            addPath(addPathNodes(d), fill = SolidColor(Color.Black))
        }
    }.build()
}

@Composable
fun EmberIcon(
    icon: ImageVector,
    label: String?,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    tint: Color = LocalContentColor.current,
) {
    Image(icon, label, modifier.size(size), colorFilter = ColorFilter.tint(tint))
}
