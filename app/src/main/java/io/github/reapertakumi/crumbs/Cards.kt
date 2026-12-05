package io.github.reapertakumi.crumbs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** What a card shows, decided once per list instead of once per card. */
@Immutable
data class CardStyle(
    val showTags: Boolean,
    val showDesc: Boolean,
    val showSite: Boolean,
    val showFavicon: Boolean,
    /** Thumbnail width in pixels, so pictures are decoded at the size they're shown. */
    val thumbPx: Int,
    val tagColors: Map<String, String>,
)

@Composable
private fun Thumb(b: Bookmark, px: Int, modifier: Modifier, iconSize: Int = 28) {
    val img = rememberPic(b, Pic.THUMB, px)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if (img != null) {
            Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Low)
        } else {
            // no thumbnail: the favicon, or the first letter of the site
            val icon = rememberPic(b, Pic.ICON, 96)
            if (icon != null) Image(icon, null, Modifier.size(iconSize.dp).clip(RoundedCornerShape(6.dp)))
            else Text(
                b.host.take(1).uppercase(), fontSize = (iconSize * 0.8f).sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Favicon(b: Bookmark, size: Int = 16) {
    val icon: ImageBitmap? = rememberPic(b, Pic.ICON, 64)
    if (icon != null) Image(icon, null, Modifier.size(size.dp).clip(RoundedCornerShape(3.dp)))
    else Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(b.host.take(1).uppercase(), fontSize = (size * 0.6f).sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A small mark on bookmarks that are still waiting to be synced. */
@Composable
private fun PendingMark(b: Bookmark, modifier: Modifier = Modifier) {
    if (!b.pending) return
    val err = b.error.isNotEmpty()
    Surface(modifier, shape = CircleShape, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)) {
        Icon(
            if (err) Icons.Filled.Warning else Ic.Sync, if (err) "Not synced: ${b.error}" else "Waiting to sync",
            Modifier.padding(3.dp).size(13.dp),
            tint = if (err) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SelectMark(selected: Boolean, modifier: Modifier) {
    if (!selected) return
    Icon(
        Icons.Filled.CheckCircle, "Selected",
        modifier.size(26.dp).background(MaterialTheme.colorScheme.surface, CircleShape),
        tint = MaterialTheme.colorScheme.primary,
    )
}

@Composable
fun TagChips(tags: List<String>, colors: Map<String, String>, max: Int = 3, onTag: ((String) -> Unit)? = null) {
    if (tags.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (t in tags.take(max)) {
            val col = hexColor(colors[t])
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = col?.copy(alpha = 0.18f) ?: MaterialTheme.colorScheme.surfaceVariant,
                onClick = { onTag?.invoke(t) }, enabled = onTag != null,
            ) {
                Text(
                    "#$t", Modifier.padding(horizontal = 6.dp, vertical = 2.dp), fontSize = 11.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, color = col ?: MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (tags.size > max) Text("+${tags.size - max}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp))
    }
}

private fun Modifier.selectable(selected: Boolean, shape: RoundedCornerShape, color: Color) =
    if (selected) border(BorderStroke(2.dp, color), shape) else this

/** Two per row on a phone: a big 16:9 thumbnail with the title under it. */
@Composable
fun GridCard(
    b: Bookmark, style: CardStyle, selected: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, onMenu: () -> Unit, onTag: (String) -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().selectable(selected, shape, MaterialTheme.colorScheme.primary)
            .clip(shape).combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Column {
            Box {
                Thumb(b, style.thumbPx, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                SelectMark(selected, Modifier.align(Alignment.TopStart).padding(6.dp))
                PendingMark(b, Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
            Row(Modifier.padding(start = 10.dp, top = 8.dp, end = 0.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(b.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                        minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
                    if (style.showSite || style.showFavicon) {
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (style.showFavicon) { Favicon(b, 14); Spacer(Modifier.width(5.dp)) }
                            if (style.showSite) Text(b.host, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                IconButton(onClick = onMenu, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.MoreVert, "More", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // every card keeps room for the title's two lines and a row of tags, so cards side by side are the same height
            if (style.showTags) {
                Box(Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp).fillMaxWidth().height(26.dp).clipToBounds()) {
                    TagChips(b.tags, style.tagColors, 2, onTag)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

/** One row per bookmark: small thumbnail on the left, the most per screen with text. */
@Composable
fun ListRow(
    b: Bookmark, style: CardStyle, folder: String, selected: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, onMenu: () -> Unit, onTag: (String) -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Thumb(b, style.thumbPx, Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)), 22)
            SelectMark(selected, Modifier.align(Alignment.Center))
            PendingMark(b, Modifier.align(Alignment.TopEnd).padding(3.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(b.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
            if (style.showDesc && b.description.isNotBlank()) {
                Text(b.description, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                if (style.showFavicon) { Favicon(b, 14); Spacer(Modifier.width(5.dp)) }
                val meta = listOfNotNull(b.host.takeIf { style.showSite }, folder.takeIf { it.isNotEmpty() }).joinToString(" · ")
                Text(meta, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            if (style.showTags && b.tags.isNotEmpty()) {
                Box(Modifier.padding(top = 4.dp)) { TagChips(b.tags, style.tagColors, 3, onTag) }
            }
        }
        IconButton(onClick = onMenu, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Filled.MoreVert, "More", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Three per row: mostly picture, one line of title. */
@Composable
fun DenseCard(b: Bookmark, style: CardStyle, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier.fillMaxWidth().selectable(selected, shape, MaterialTheme.colorScheme.primary).clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box {
            Thumb(b, style.thumbPx, Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(shape), 22)
            SelectMark(selected, Modifier.align(Alignment.TopStart).padding(4.dp))
            PendingMark(b, Modifier.align(Alignment.TopEnd).padding(4.dp))
        }
        Row(Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (style.showFavicon) { Favicon(b, 12); Spacer(Modifier.width(4.dp)) }
            Text(b.title, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 14.sp)
        }
    }
}
