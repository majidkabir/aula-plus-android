package com.majidkabir.aulaplus.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.majidkabir.aulaplus.core.AulaDate
import com.majidkabir.aulaplus.core.L
import com.majidkabir.aulaplus.data.DayMenu
import com.majidkabir.aulaplus.data.FoodPhoto
import com.majidkabir.aulaplus.data.FoodPhotos
import com.majidkabir.aulaplus.data.MenuStore
import com.majidkabir.aulaplus.data.Post
import com.majidkabir.aulaplus.data.Repo
import com.majidkabir.aulaplus.data.WeekMenu
import com.majidkabir.aulaplus.ui.LocalNav
import com.majidkabir.aulaplus.ui.components.AttachmentList
import com.majidkabir.aulaplus.ui.components.TranslateBlock
import com.majidkabir.aulaplus.ui.components.card
import kotlinx.coroutines.launch
import java.time.format.TextStyle as DayStyle

/** The dish photo from Wikimedia Commons, or a calm placeholder while it loads (or when none was found). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FoodPhotoBox(dish: String, modifier: Modifier = Modifier, showCredit: Boolean = true) {
    val ctx = LocalContext.current
    val brand = MaterialTheme.colorScheme.primary
    var hidden by remember(dish) { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val loaded by produceState<FoodPhoto?>(null, dish) { value = FoodPhotos.photo(dish) }
    val photo = loaded.takeUnless { hidden }
    Box(
        modifier.background(brand.copy(alpha = 0.12f))
            // Only on the big photo: small ones sit inside rows that open the menu.
            .then(if (showCredit) Modifier.combinedClickable(onClick = {}, onLongClick = { if (photo != null) menuOpen = true }) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        DropdownMenu(menuOpen, { menuOpen = false }) {
            DropdownMenuItem(text = { Text(L.t("Forkert billede – skjul det")) },
                onClick = { FoodPhotos.hide(dish); hidden = true; menuOpen = false })
        }
        Icon(Icons.Filled.Restaurant, null, tint = brand.copy(alpha = 0.35f))
        photo?.let { p ->
            AsyncImage(
                ImageRequest.Builder(ctx).data(p.url).addHeader("User-Agent", FoodPhotos.USER_AGENT).crossfade(true).build(),
                null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            )
            if (showCredit) Text(
                L.t("Foto: %s", p.credit), maxLines = 1, color = Color.White,
                style = TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Medium, shadow = Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 4f)),
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
            )
        }
    }
}

private fun dayName(m: WeekMenu, d: DayMenu, short: Boolean = false): String =
    m.date(d.weekday).dayOfWeek.getDisplayName(if (short) DayStyle.SHORT else DayStyle.FULL, L.locale).replaceFirstChar { it.uppercase() }

/** "Madplan": the week's lunches and afternoon snacks, read from the menu PDF. */
@Composable
fun MenuPlanScreen() {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var shownId by rememberSaveable { mutableStateOf<String?>(null) }
    val menus = MenuStore.menus
    val menu = menus.firstOrNull { it.id == shownId } ?: MenuStore.current
    val list = rememberLazyListState()
    LaunchedEffect(Unit) {
        Repo.posts.load(300)
        MenuStore.refresh(Repo.posts.value.orEmpty())
    }
    val idx = menu?.let { m -> menus.indexOfFirst { it.id == m.id } } ?: -1
    AulaScreen(
        L.t("Madplan"), onBack = { nav.back() }, listState = list,
        actions = {
            if (menus.size > 1) {
                IconButton(onClick = { if (idx > 0) shownId = menus[idx - 1].id }, enabled = idx > 0,
                    modifier = Modifier.semantics { contentDescription = L.t("Forrige uge") }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null)
                }
                IconButton(onClick = { if (idx < menus.size - 1) shownId = menus[idx + 1].id }, enabled = idx in 0 until menus.size - 1,
                    modifier = Modifier.semantics { contentDescription = L.t("Næste uge") }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                }
            }
        },
        onRefresh = { Repo.posts.refresh(); MenuStore.refresh(Repo.posts.value.orEmpty()) },
    ) {
        if (menu == null) {
            item {
                Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Restaurant, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(L.t("Ingen madplan endnu"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                    Text(L.t("Når institutionen lægger ugens menu som PDF i et opslag, vises den her."),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            return@AulaScreen
        }
        item {
            Column {
                Text(L.t("Uge %d", menu.week), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Black))
                Text(menu.postTitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                menu.days.forEachIndexed { i, d ->
                    val today = menu.date(d.weekday) == AulaDate.today()
                    Box(
                        Modifier.weight(1f).height(36.dp).clip(CircleShape)
                            .background(if (today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                            .clickable { scope.launch { list.animateScrollToItem(2 + i) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(dayName(menu, d, short = true), fontWeight = FontWeight.SemiBold,
                            color = if (today) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        menu.days.forEach { d -> item(key = "day-${menu.id}-${d.weekday}") { MenuDayCard(menu, d) } }
        item { AttachmentList(listOf(menu.attachment)) }
        item {
            Text(L.t("Menuen læses fra PDF'en i opslaget. Billederne er eksempler fra Wikimedia Commons – ikke institutionens mad."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    // Open on today.
    LaunchedEffect(menu?.id) {
        val i = menu?.days?.indexOfFirst { menu.date(it.weekday) == AulaDate.today() } ?: -1
        if (i >= 0) list.scrollToItem(2 + i)
    }
}

@Composable
fun MenuDayCard(menu: WeekMenu, day: DayMenu) {
    val brand = MaterialTheme.colorScheme.primary
    val today = menu.date(day.weekday) == AulaDate.today()
    Column(Modifier.card(0.dp).then(if (today) Modifier.border(2.dp, brand, RoundedCornerShape(com.majidkabir.aulaplus.ui.components.Dims.cardRadius)) else Modifier)) {
        Box {
            FoodPhotoBox(day.lunch, Modifier.fillMaxWidth().height(if (today) 180.dp else 130.dp))
            Text(
                buildString {
                    append(dayName(menu, day)); append(" "); append(AulaDate.dayMonthShort(menu.date(day.weekday)))
                    if (today) append(" · " + L.t("I dag"))
                },
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(10.dp).clip(RoundedCornerShape(9.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)).padding(horizontal = 9.dp, vertical = 4.dp),
            )
        }
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Filled.Restaurant, null, Modifier.size(14.dp), tint = brand)
                Text(L.t("Frokost"), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = brand)
            }
            Text(day.lunch, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            day.lunchExtra?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            day.afternoon?.let {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("🥕 " + L.t("Eftermiddag: %s", it), style = MaterialTheme.typography.bodyMedium)
            }
            TranslateBlock(listOfNotNull(day.lunch, day.lunchExtra, day.afternoon?.let { "Eftermiddag: $it" }).joinToString("<br>"))
        }
    }
}

/** Today screen: today's lunch, when a menu has it. */
@Composable
fun TodayMenuCard() {
    val nav = LocalNav.current
    val day = MenuStore.today?.second ?: return
    Row(
        Modifier.card(12.dp).clickable { nav.open("menu") },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FoodPhotoBox(day.lunch, Modifier.size(76.dp).clip(RoundedCornerShape(16.dp)), showCredit = false)
        Column(Modifier.weight(1f)) {
            Text(L.t("Frokost i dag"), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary)
            Text(day.lunch, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 2)
            day.afternoon?.let {
                Text(L.t("Eftermiddag: %s", it), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}

/** In a menu post: "Se ugens madplan". */
@Composable
fun MenuPostBanner(post: Post) {
    val nav = LocalNav.current
    val menu = MenuStore.forPost(post.id) ?: return
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))
            .clickable { nav.open("menu") }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.width((34 + 24 * (menu.days.take(4).size - 1)).dp).height(34.dp)) {
            menu.days.take(4).forEachIndexed { i, d ->
                FoodPhotoBox(d.lunch, Modifier.offset(x = (24 * i).dp).size(34.dp).clip(CircleShape)
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape), showCredit = false)
            }
        }
        Text(L.t("Se ugens madplan"), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.primary)
    }
}
