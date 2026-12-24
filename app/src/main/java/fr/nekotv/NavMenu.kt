package fr.nekotv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One menu destination; [also] are the pages reached from it (it stays highlighted there). */
internal data class NavEntry(val label: String, val page: Page, val also: Set<Page> = emptySet()) {
    fun isCurrent(current: Page) = current == page || current in also
}

internal data class NavGroup(val title: String, val entries: List<NavEntry>)

/**
 * The menu, short and grouped: what to watch, what is kept, then the app. Sources live in
 * Réglages, Reprendre in Ma liste, TV and Direct share one page with two clear tabs.
 */
internal object NavMenu {
    fun groups(paired: Boolean): List<NavGroup> = listOf(
        NavGroup("Regarder", listOf(NavEntry("Accueil", Page.HOME), NavEntry("Mixer", Page.MIX), NavEntry("TV & Direct", Page.TV, setOf(Page.LIVE)))),
        NavGroup("Bibliothèque", listOf(NavEntry("Ma liste", Page.FAVORITES, setOf(Page.HISTORY)), NavEntry("Téléchargements", Page.DOWNLOADS))),
        NavGroup("", listOfNotNull(NavEntry("Télécommande", Page.REMOTE).takeIf { paired }, NavEntry("Réglages", Page.SETTINGS, setOf(Page.SOURCES)))),
    )
}

private val NavText = Color(0xFFB8B8B8)
private val NavLine = Color(0xFF262626)

/** Side panel (TV, tablet): text only, a thin accent bar on the current page, a white focus. */
@Composable
internal fun NavSidePanel(current: Page, paired: Boolean, firstFocus: FocusRequester, modifier: Modifier = Modifier,
    header: @Composable () -> Unit, onSelect: (Page) -> Unit) {
    Column(modifier.padding(horizontal = 14.dp, vertical = 26.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.padding(start = 8.dp, bottom = 22.dp)) { header() }
        var first = true
        NavMenu.groups(paired).forEach { group ->
            if (group.title.isNotBlank()) Text(group.title.uppercase(), color = Muted.copy(alpha = .7f), fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp, modifier = Modifier.padding(start = 18.dp, top = 14.dp, bottom = 6.dp))
            else Box(Modifier.padding(horizontal = 10.dp, vertical = 14.dp).fillMaxWidth().height(1.dp).background(NavLine))
            group.entries.forEach { entry ->
                NavItem(entry.label, entry.isCurrent(current), if (first) Modifier.focusRequester(firstFocus) else Modifier) { onSelect(entry.page) }
                first = false
            }
        }
    }
}

@Composable
private fun NavItem(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(modifier.fillMaxWidth().height(46.dp).onFocusChanged { focused = it.isFocused }.clip(shape)
        .background(when { focused -> Color.White; selected -> Color(0x14FFFFFF); else -> Color.Transparent })
        .semantics { contentDescription = if (selected) "$label, page actuelle" else label }
        .clickable(role = Role.Button, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(start = 6.dp).width(3.dp).height(20.dp).clip(RoundedCornerShape(2.dp))
            .background(if (selected && !focused) Accent else Color.Transparent))
        Spacer(Modifier.width(13.dp))
        Text(label, color = when { focused -> Color.Black; selected -> Color.White; else -> NavText }, fontSize = 16.sp,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
    }
}

/** Phone: the same groups as a sliding row of pills, a hairline between groups. */
@Composable
internal fun NavPillRow(current: Page, paired: Boolean, firstFocus: FocusRequester, onSelect: (Page) -> Unit) {
    val groups = NavMenu.groups(paired)
    WheelLazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(bottom = 14.dp)) {
        groups.forEachIndexed { index, group ->
            if (index > 0) item(key = "sep$index") { Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(22.dp).background(NavLine)) }
            items(group.entries, key = { it.page.name }) { entry ->
                NavPill(entry.label, entry.isCurrent(current), if (index == 0 && entry == group.entries.first()) Modifier.focusRequester(firstFocus) else Modifier) { onSelect(entry.page) }
            }
        }
    }
}

@Composable
private fun NavPill(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Box(modifier.height(40.dp).onFocusChanged { focused = it.isFocused }.clip(shape)
        .background(when { focused -> Color.White; selected -> Accent; else -> Color(0xFF181818) })
        .border(1.dp, if (focused || selected) Color.Transparent else NavLine, shape)
        .semantics { contentDescription = if (selected) "$label, page actuelle" else label }
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (focused || selected) Color.Black else Color(0xFFE6E6E6), fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

/** Two clearly separated tabs (TV & Direct): one track, the current tab filled. */
@Composable
internal fun SegmentedTabs(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(modifier.clip(shape).background(Color(0xFF141414)).border(1.dp, NavLine, shape).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { index, label ->
            var focused by remember { mutableStateOf(false) }
            val on = index == selected
            Box(Modifier.height(42.dp).onFocusChanged { focused = it.isFocused }.clip(shape)
                .background(when { focused -> Color.White; on -> Accent; else -> Color.Transparent })
                .semantics { contentDescription = if (on) "$label, onglet actuel" else label }
                .clickable(role = Role.Tab) { if (!on) onSelect(index) }.padding(horizontal = 22.dp), contentAlignment = Alignment.Center) {
                Text(label, color = if (focused || on) Color.Black else NavText, fontSize = 15.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}
