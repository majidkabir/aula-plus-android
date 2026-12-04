package com.majidkabir.aulaplus.ui.screens

import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import com.majidkabir.aulaplus.ui.components.MediaThumb
import com.majidkabir.aulaplus.core.AulaDate
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.PersonAddAlt1
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.majidkabir.aulaplus.data.Repo
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import com.majidkabir.aulaplus.data.Child
import com.majidkabir.aulaplus.ui.components.childColor
import com.majidkabir.aulaplus.ui.components.aulaImage
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Face
import com.majidkabir.aulaplus.data.FaceIndex
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil.compose.SubcomposeAsyncImage
import com.majidkabir.aulaplus.core.L
import com.majidkabir.aulaplus.data.AulaApi
import com.majidkabir.aulaplus.data.Media
import com.majidkabir.aulaplus.ui.components.openSafely
import kotlinx.coroutines.launch

/** Full-screen photo viewer: swipe between photos, play videos, save or share the current one. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaViewer(initialItems: List<Media>, start: Int, children: List<Child> = emptyList(), newIds: Set<Int> = emptySet(), onClose: () -> Unit) {
    val ctx = LocalContext.current
    // Local copy so a new tag shows at once.
    var items by remember { mutableStateOf(initialItems) }
    var tagMenu by remember { mutableStateOf(false) }
    var faceMenu by remember { mutableStateOf(false) }
    var tagging by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // "Ja, det er Emma": tags the photo in Aula when allowed, and always remembers it on the phone.
    val learnFace: (Media, Child) -> Unit = { m, c ->
        scope.launch {
            FaceIndex.confirm(m, c.id)
            if (m.canEditTags) {
                tagging = true
                runCatching { Repo.setTagged(c, true, m) }
                    .onSuccess { u -> items = items.map { if (it.id == u.id) u else it }
                        Toast.makeText(ctx, L.t("%s er tagget i Aula", c.firstName), Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(ctx, L.t("Gemt på telefonen, men Aula afviste tagget: %s", it.message ?: ""), Toast.LENGTH_LONG).show() }
                tagging = false
            } else Toast.makeText(ctx, L.t("Gemt: %s er på billedet", c.firstName), Toast.LENGTH_SHORT).show()
        }
    }
    val pager = rememberPagerState(initialPage = start.coerceIn(0, (items.size - 1).coerceAtLeast(0))) { items.size }
    var sharing by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(true) }
    // Zoom of the photo on screen; reset when another photo is shown.
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var dragDown by remember { mutableFloatStateOf(0f) }
    var slideshow by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    LaunchedEffect(pager.currentPage) { zoom = 1f; pan = androidx.compose.ui.geometry.Offset.Zero }
    LaunchedEffect(slideshow) {
        // Slideshow: next photo every 3 seconds, stops at the end or when the screen is tapped.
        if (!slideshow) return@LaunchedEffect
        showInfo = false
        while (slideshow) {
            kotlinx.coroutines.delay(3000)
            if (!slideshow) break
            if (pager.currentPage + 1 < items.size) pager.animateScrollToPage(pager.currentPage + 1) else slideshow = false
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (1f - dragDown / 900f).coerceIn(0.3f, 1f)))) {
            HorizontalPager(pager, Modifier.fillMaxSize()
                .graphicsLayer { translationY = dragDown; val s = 1f - (dragDown / 3000f).coerceAtMost(0.15f); scaleX = s; scaleY = s }
                // Swipe down to close (when not zoomed), like Photos.
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { if (dragDown > 300f) onClose() else dragDown = 0f },
                        onDragCancel = { dragDown = 0f },
                    ) { change, dy -> if (zoom <= 1f) { dragDown = (dragDown + dy).coerceAtLeast(0f); change.consume() } }
                },
                userScrollEnabled = zoom <= 1f) { i ->
                val m = items[i]
                val pageZoom = if (i == pager.currentPage) zoom else 1f
                val pagePan = if (i == pager.currentPage) pan else androidx.compose.ui.geometry.Offset.Zero
                Box(Modifier.fillMaxSize()
                    .pointerInput(m.id) {
                        detectTapGestures(
                            onTap = { if (slideshow) slideshow = false else showInfo = !showInfo },
                            onDoubleTap = { p ->
                                // Double-tap: zoom in on that spot, or back out.
                                if (zoom > 1f) { zoom = 1f; pan = androidx.compose.ui.geometry.Offset.Zero }
                                else {
                                    zoom = 2.5f
                                    val c = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
                                    pan = clampPan((c - p) * 1.5f, size.width.toFloat(), size.height.toFloat(), 2.5f)
                                }
                            },
                        )
                    }
                    .pointerInput(m.id) {
                        // Pinch to zoom; drag to move when zoomed. One finger at 1× is left to the pager.
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val pinching = event.changes.count { it.pressed } > 1
                                if (pinching || zoom > 1f) {
                                    zoom = (zoom * event.calculateZoom()).coerceIn(1f, 5f)
                                    pan = clampPan(pan + event.calculatePan(), size.width.toFloat(), size.height.toFloat(), zoom)
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                            if (zoom < 1.02f) { zoom = 1f; pan = androidx.compose.ui.geometry.Offset.Zero }
                        }
                    }
                    .graphicsLayer { scaleX = pageZoom; scaleY = pageZoom; translationX = pagePan.x; translationY = pagePan.y }
                    .semantics { onClick(L.t("Vis eller skjul tags")) { showInfo = !showInfo; true } },
                    contentAlignment = Alignment.Center) {
                    var imageSize by remember(m.id) { mutableStateOf<androidx.compose.ui.geometry.Size?>(null) }
                    SubcomposeAsyncImage(
                        model = if (m.isVideo) aulaImage(ctx, "t${m.id}", m.thumbUrl) else aulaImage(ctx, "f${m.id}", m.fullUrl ?: m.thumbUrl),
                        contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(),
                        onSuccess = { imageSize = it.painter.intrinsicSize },
                        // The cached thumbnail shows at once while the full photo loads.
                        loading = {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                MediaThumb(m, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                CircularProgressIndicator(color = Color.White)
                            }
                        },
                    )
                    // A face found by face recognition is outlined while the info is shown.
                    val box = if (showInfo) children.firstNotNullOfOrNull { FaceIndex.faceBox(m, it.id) } else null
                    val size = imageSize
                    if (box != null && size != null && size.width > 0 && size.height > 0) {
                        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                            val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
                            val scale = minOf(w / size.width, h / size.height)
                            val dw = size.width * scale; val dh = size.height * scale
                            val ox = (w - dw) / 2; val oy = (h - dh) / 2
                            val padX = box[2] * dw * 0.15f; val padY = box[3] * dh * 0.15f
                            val density = androidx.compose.ui.platform.LocalDensity.current
                            with(density) {
                                Box(Modifier
                                    .offset { androidx.compose.ui.unit.IntOffset((ox + box[0] * dw - padX).toInt(), (oy + box[1] * dh - padY).toInt()) }
                                    .size((box[2] * dw + 2 * padX).toDp(), (box[3] * dh + 2 * padY).toDp())
                                    .border(5.dp, Color.White, RoundedCornerShape(14.dp))
                                    .padding(2.dp)
                                    .border(3.dp, Color(0xFFAF52DE), RoundedCornerShape(12.dp)))
                            }
                        }
                    }
                    if (m.isVideo && m.fullUrl != null) IconButton(onClick = { ctx.openSafely(Intent(Intent.ACTION_VIEW, Uri.parse(m.fullUrl))) },
                        modifier = Modifier.size(88.dp)) {
                        Icon(Icons.Filled.PlayCircle, L.t("Afspil video"), tint = Color.White, modifier = Modifier.size(72.dp))
                    }
                }
            }
            val current = items.getOrNull(pager.currentPage)
            AnimatedVisibility(showInfo && current != null && zoom <= 1f && dragDown == 0f, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
                Column {
                    current?.let { MediaInfo(it, children, it.id in newIds, onLearn = { c -> learnFace(it, c) }) }
                    if (items.size > 1) Filmstrip(items, pager.currentPage) { i -> scope.launch { pager.animateScrollToPage(i) } }
                }
            }
            AnimatedVisibility(showInfo && dragDown == 0f, enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).systemBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, L.t("Luk"), tint = Color.White) }
                val at = items.getOrNull(pager.currentPage)?.dateMs?.let { java.time.Instant.ofEpochMilli(it).atZone(AulaDate.copenhagen) }
                Column(Modifier.weight(1f)) {
                    // Like the Photos app: the day on top, time and position below.
                    if (at != null) {
                        Text(PhotoDay.title(at.toLocalDate()), color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text("${at.toLocalTime().toString().take(5)} · ${pager.currentPage + 1} / ${items.size}", color = Color.White.copy(alpha = 0.75f),
                            style = MaterialTheme.typography.bodySmall)
                    } else Text(if (items.isEmpty()) "" else "${pager.currentPage + 1} / ${items.size}", color = Color.White,
                        style = MaterialTheme.typography.titleMedium)
                }
                val shown = items.getOrNull(pager.currentPage)
                // "Det er Emma" / "Ikke Emma": teaches face finding (only on this phone, nothing goes to Aula).
                if (shown != null && !shown.isVideo && FaceIndex.isEnabled && children.isNotEmpty()) Box {
                    IconButton(onClick = { faceMenu = true }) { Icon(Icons.Filled.Face, L.t("Ansigtsgenkendelse"), tint = Color.White) }
                    DropdownMenu(faceMenu, onDismissRequest = { faceMenu = false }) {
                        children.forEach { c ->
                            if (FaceIndex.isFaceMatch(shown, c.id) || FaceIndex.isConfirmed(shown, c.id)) DropdownMenuItem(text = { Text(L.t("Det er ikke %s", c.firstName)) },
                                onClick = { faceMenu = false; FaceIndex.reject(shown, c.id) })
                            else if (!shown.isTagged(c.id)) DropdownMenuItem(text = { Text(L.t("Det er %s", c.firstName)) },
                                onClick = { faceMenu = false; learnFace(shown, c) })
                        }
                    }
                }
                if (shown != null && shown.canEditTags && children.isNotEmpty()) Box {
                    IconButton(enabled = !tagging, onClick = { tagMenu = true }) {
                        if (tagging) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                        else Icon(Icons.Filled.PersonAddAlt1, L.t("Tag barn"), tint = Color.White)
                    }
                    DropdownMenu(tagMenu, onDismissRequest = { tagMenu = false }) {
                        children.forEach { c ->
                            val on = shown.isTagged(c.id)
                            DropdownMenuItem(
                                text = { Text(if (on) L.t("Fjern tag af %s", c.firstName) else L.t("Tag %s", c.firstName)) },
                                leadingIcon = { Icon(if (on) Icons.Filled.PersonRemove else Icons.Filled.PersonAddAlt1, null) },
                                onClick = {
                                    tagMenu = false
                                    tagging = true
                                    scope.launch {
                                        runCatching { Repo.setTagged(c, !on, shown) }
                                            .onSuccess { u -> items = items.map { if (it.id == u.id) u else it }; showInfo = true }
                                            .onFailure { Toast.makeText(ctx, L.t("Kunne ikke ændre tag") + ": " + (it.message ?: ""), Toast.LENGTH_LONG).show() }
                                        tagging = false
                                    }
                                },
                            )
                        }
                    }
                }
                IconButton(enabled = !sharing && items.isNotEmpty(), onClick = {
                    val m = items[pager.currentPage]
                    val url = m.fullUrl ?: m.thumbUrl ?: return@IconButton
                    sharing = true
                    scope.launch {
                        runCatching {
                            val ext = if (m.isVideo) "mp4" else "jpg"
                            val file = AulaApi.download(url, "aula-${m.id}.$ext")
                            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(if (m.isVideo) "video/*" else "image/*")
                                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), L.t("Gem eller del")))
                        }.onFailure { Toast.makeText(ctx, L.t("Kunne ikke åbne filen"), Toast.LENGTH_SHORT).show() }
                        sharing = false
                    }
                }) {
                    if (sharing) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    else Icon(Icons.Filled.Share, L.t("Gem eller del"), tint = Color.White)
                }
                if (items.size > 1) Box {
                    IconButton(onClick = { more = true }) { Icon(Icons.Filled.MoreVert, L.t("Mere"), tint = Color.White) }
                    DropdownMenu(more, onDismissRequest = { more = false }) {
                        DropdownMenuItem(text = { Text(L.t("Diasshow")) }, leadingIcon = { Icon(Icons.Filled.Slideshow, null) },
                            onClick = { more = false; slideshow = true })
                    }
                }
            }
            }
        }
    }
}

/** Keeps a zoomed photo from being dragged off screen. */
private fun clampPan(p: androidx.compose.ui.geometry.Offset, w: Float, h: Float, zoom: Float): androidx.compose.ui.geometry.Offset {
    val maxX = (w * (zoom - 1f)) / 2f
    val maxY = (h * (zoom - 1f)) / 2f
    return androidx.compose.ui.geometry.Offset(p.x.coerceIn(-maxX, maxX), p.y.coerceIn(-maxY, maxY))
}

/** Small thumbnails of all photos: tap one to jump there, like the strip in Photos. */
@Composable
private fun Filmstrip(items: List<Media>, current: Int, onPick: (Int) -> Unit) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState(current)
    LaunchedEffect(current) { state.animateScrollToItem((current - 3).coerceAtLeast(0)) }
    androidx.compose.foundation.lazy.LazyRow(state = state, modifier = Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.75f))
        .navigationBarsPadding().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
        items(items.size) { i ->
            val on = i == current
            Box(Modifier.size(if (on) 44.dp else 32.dp, 44.dp)
                .then(if (on) Modifier.border(2.dp, Color.White) else Modifier)
                .clickable(onClickLabel = L.t("Billede %d af %d", i + 1, items.size)) { onPick(i) }) {
                MediaThumb(items[i], Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}

/** Title, "new" marker and the people tagged in the photo; own children first and in their colour. */
@Composable
private fun MediaInfo(m: Media, children: List<Child>, isNew: Boolean, onLearn: (Child) -> Unit) {
    val mine = children.map { it.id }.toSet()
    val tags = m.tags.sortedBy { if (it.id in mine) 0 else 1 }
    val maybe = children.filter { FaceIndex.isFaceMatch(m, it.id) }
    val confirmed = children.filter { FaceIndex.isConfirmed(m, it.id) }
    if (m.title == null && tags.isEmpty() && !isNew && maybe.isEmpty() && confirmed.isEmpty()) return
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
        .navigationBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        maybe.forEach { c ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FaceBadge(size = 18.dp)
                    Text(L.t("Er det %s i rammen?", c.firstName), color = Color.White, style = MaterialTheme.typography.titleSmall)
                }
                // Far apart on purpose, so "no" isn't tapped by mistake.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.OutlinedButton(onClick = { FaceIndex.reject(m, c.id) }, modifier = Modifier.widthIn(min = 110.dp)) {
                        Text(L.t("Nej"), color = Color.White)
                    }
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f).widthIn(min = 40.dp))
                    androidx.compose.material3.Button(onClick = { onLearn(c) }, modifier = Modifier.widthIn(min = 110.dp),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFF34C759))) {
                        Text(L.t("Ja, det er %s", c.firstName))
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (isNew) Text(L.t("NY"), color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Black),
                modifier = Modifier.clip(CircleShape).background(Color(0xFFFF3B30)).padding(horizontal = 6.dp, vertical = 2.dp))
            m.title?.let { Text(it, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 2) }
        }
        // Said "yes" on the phone (Aula doesn't let parents tag here).
        if (confirmed.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FaceBadge(size = 16.dp)
            confirmed.forEach { c ->
                Text(c.firstName, color = Color.White, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.clip(CircleShape).background(Color(0xFFAF52DE)).padding(horizontal = 8.dp, vertical = 4.dp)
                        .semantics { contentDescription = L.t("%s, genkendt på telefonen", c.firstName) })
            }
        }
        if (tags.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState())
            .clearAndSetSemantics { contentDescription = L.t("Tagget: %s", tags.joinToString(", ") { it.name }) },
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.LocalOffer, null, tint = Color.White, modifier = Modifier.size(16.dp))
            tags.forEach { t ->
                val own = t.id in mine
                Text(t.name, color = Color.White, style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (own) FontWeight.Bold else FontWeight.Normal),
                    modifier = Modifier.clip(CircleShape).background(if (own) childColor(t.id) else Color.White.copy(alpha = 0.18f))
                        .padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
    }
}
