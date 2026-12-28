package fr.nekotv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged

/** Section heading shared by the themed rows and the mixer: a title and a one-line promise. */
@Composable
internal fun RowHeading(title: String, tagline: String, modifier: Modifier = Modifier, large: Boolean = false, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // Accent bar, as on the detail page title.
        Box(Modifier.width(4.dp).height(if (large) 44.dp else 36.dp).background(Accent, RoundedCornerShape(2.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = if (large) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (tagline.isNotBlank()) Text(tagline, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        trailing()
    }
}

/** Pill-shaped choice: filled with the accent colour when chosen, white when focused by the remote. */
@Composable
internal fun Pill(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    // Same box as Action (8 dp corners, 48 dp): « Voir tout » lines up with « Actualiser » above it.
    val shape = RoundedCornerShape(8.dp)
    val background = when { focused -> Color.White; selected -> Accent; else -> Color(0xFF181818) }
    val foreground = if (focused || selected) Color.Black else Color(0xFFE6E6E6)
    Box(modifier
        .defaultMinSize(minHeight = 48.dp)
        .onFocusChanged { focused = it.isFocused }
        .clip(shape)
        .background(background)
        .border(if (focused) 2.dp else 1.dp, if (focused) Accent else if (selected) Accent else Line, shape)
        .semantics { contentDescription = if (selected) "$label, sélectionné" else label }
        .clickable(onClick = onClick)
        .padding(horizontal = 18.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(label, color = foreground, fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)
    }
}

/** Netflix-like sliding row: a few preloaded titles and a final "Voir plus" card. */
@Composable
internal fun ThemeCarousel(row: ThemedCatalog.Row, onOpen: (Anime) -> Unit, onMore: () -> Unit, cardModifier: @Composable (Anime) -> Modifier = { Modifier },
    showMore: Boolean = true) {
    if (row.items.isEmpty()) return
    // Kept outside the screen: back from a title, the row is where it was.
    val listState = remember(row.title, row.items.firstOrNull()?.id) { ScrollMemory.row("${row.title}|${row.items.firstOrNull()?.id}") }
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "Rangée ${row.title}, ${row.items.size} titres" },
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        RowHeading(row.title, row.tagline) { if (showMore) Pill("Voir plus ›", selected = false, onClick = onMore) }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val count = posterCount(maxWidth, CompactPosters.current)
            val gap = 12.dp
            val cardWidth = posterCardWidth(maxWidth, count, gap)
            WheelLazyRow(Modifier.bleed(), state = listState, horizontalArrangement = Arrangement.spacedBy(gap), contentPadding = PosterRowPadding) {
                items(row.items, key = { "${row.title}:${it.id}" }) { item ->
                    PosterCard(item, cardModifier(item).width(cardWidth)) { onOpen(item) }
                }
                if (showMore) item(key = "${row.title}:more") { MoreCard(Modifier.width(cardWidth), row.title, onMore) }
            }
        }
    }
}

@Composable
private fun MoreCard(modifier: Modifier, title: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier.padding(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Accent, Color(0xFF9CC94A)))
                else androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF1E1E1E), Color(0xFF101010))))
            .border(if (focused) 3.dp else 1.dp, if (focused) Color.White else Line, RoundedCornerShape(8.dp))
            .semantics { contentDescription = "Voir plus : $title" }
            .clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(56.dp).background(if (focused) Color.Black else Accent, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
                    Text("›", color = if (focused) Accent else Color.Black, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                }
                Text("Voir plus", color = if (focused) Color.Black else Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(title, color = if (focused) Color.Black.copy(alpha = .7f) else Muted, fontSize = 12.sp, maxLines = 2,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(horizontal = 10.dp))
            }
        }
    }
}


/** Every title of one theme, loaded page after page as the viewer scrolls. */
@Composable
internal fun ThemeGridPage(row: ThemedCatalog.Row, catalog: ThemedCatalog, taste: Taste, wide: Boolean, onBack: () -> Unit, onOpen: (Anime) -> Unit,
    onNearEnd: (() -> Unit)? = null, cardModifier: @Composable (Anime) -> Modifier = { Modifier }) {
    val theme = row.theme
    // Titles, pages and scroll survive opening a title: back, the grid is exactly as it was.
    val memory = remember(row.title) { ScrollMemory.grid(row.title) {
        // Local rows (no TMDb key) already hold every match: nothing more to fetch.
        GridMemory(if (catalog.available || row.more != null) row.items else row.all, exhausted = (theme == null && row.more == null) || (theme != null && !catalog.available))
    } }
    var fetched by memory::fetched
    // Rows without a theme ("Ce soir…", "À découvrir") show their live list as it grows.
    val more = row.more
    val items = if (theme == null && more == null) row.all else fetched
    var page by memory::page
    var loading by remember(row.title) { mutableStateOf(false) }
    var exhausted by memory::exhausted
    var stage by memory::stage
    val gridState = memory.gridState
    val scope = rememberCoroutineScope()
    suspend fun loadNext() {
        if (loading || exhausted || (theme == null && more == null)) return
        loading = true
        try {
            // Pages of new titles until one is found: the best ones first, then the same theme less strictly.
            var added = 0
            var tries = 0
            while (added == 0 && !exhausted && tries++ < 4) {
                val next = page + 1
                // A theme: TMDb pages by stage. Other rows ("Réalisé par…"): their own endless pages, in order.
                val found = if (theme != null) catalog.themePage(theme, next, stage) else more!!(next)
                val known = fetched.map { CatalogIdentity.title(it.title) }.toSet()
                val fresh = found.filter { CatalogIdentity.title(it.title) !in known }.distinctBy { CatalogIdentity.title(it.title) }
                fetched = fetched + if (theme != null) ThemeRanker.diversify(fresh, { ThemeRanker.score(it, taste, ThemedCatalog.launchSeed) }) else fresh
                added = fresh.size; page = next
                if (theme == null) { if (found.isEmpty()) exhausted = true }
                else if (found.isEmpty() || next >= ENDLESS_PAGES) { if (stage + 1 < THEME_STAGES) { stage++; page = 0 } else exhausted = true }
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {} finally { loading = false }
    }
    LaunchedEffect(row.title) { if (page == 0) loadNext() }
    LaunchedEffect(gridState, row.title) {
        snapshotFlow { (gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= gridState.layoutInfo.totalItemsCount - 8 }
            .distinctUntilChanged().collect { if (it) { loadNext(); onNearEnd?.invoke() } }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Action("‹ Accueil", onClick = onBack)
            RowHeading(row.title, row.tagline, Modifier.weight(1f), large = true) {
                Text("${items.size} titres", color = Muted, fontSize = 13.sp)
            }
        }
        LazyVerticalGrid(GridCells.Adaptive(posterCell(wide, CompactPosters.current)), state = gridState, modifier = Modifier.weight(1f).bleed(),
            horizontalArrangement = Arrangement.spacedBy(12.dp + PosterInset * 2), verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = PosterBleed, end = PosterBleed, bottom = 32.dp)) {
            gridItems(items, key = { it.id }) { item -> PosterCard(item, Modifier.bleed(PosterInset).then(cardModifier(item)).fillMaxWidth()) { onOpen(item) } }
            item(key = "grid:more", span = { GridItemSpan(maxLineSpan) }) {
                MoreFooter(loading, exhausted && onNearEnd == null) { scope.launch { loadNext() }; onNearEnd?.invoke() }
            }
        }
    }
}

/** Groups of exclusive or multiple choices, shown as rows of buttons that work with a remote. */
@Composable
private fun <T> ChoiceRow(label: String, options: List<T>, selected: (T) -> Boolean, text: (T) -> String, onToggle: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label.uppercase(), color = Accent.copy(alpha = .85f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
        WheelLazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp, horizontal = 2.dp)) {
            items(options, key = { text(it) }) { option -> Pill(text(option), selected(option)) { onToggle(option) } }
        }
    }
}

/**
 * "Mixer": combine ambiences with a format, an era, a rating and a length. Several ambiences are
 * combined (all of their genres); when that is too narrow the selection is widened and said so.
 */
@Composable
internal fun MixPage(catalog: ThemedCatalog, taste: Taste, wide: Boolean, local: List<Anime>, cardModifier: @Composable (Anime) -> Modifier = { Modifier },
    onOpen: (Anime) -> Unit) {
    // Everything lives in MixMemory: back from a title, the same titles at the same place.
    val memory = MixMemory.state
    var selection by memory::selection
    var items by memory::items
    var page by memory::page
    var loading by remember { mutableStateOf(false) }
    var widened by memory::widened
    var exhausted by memory::exhausted
    var stage by memory::stage
    // Index of the first title that no longer matches the mix exactly, to show where "close matches" start.
    var looseFrom by memory::looseFrom
    var error by memory::error
    val scope = rememberCoroutineScope()
    val gridState = memory.gridState
    val month = remember { java.time.LocalDate.now().monthValue }
    val themes = remember(month) { Themes.all.filter { it.inSeason(month) } }

    fun rank(list: List<Anime>) = ThemeRanker.diversify(list, { ThemeRanker.score(it, taste, ThemedCatalog.launchSeed) })
    suspend fun load(reset: Boolean) {
        if (!catalog.available) {
            // No TMDb key: the mix runs on the catalogue the sites listed, all at once.
            if (!reset) return
            val (found, wider) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { catalog.localMix(local, selection, taste) }
            items = found; widened = wider; exhausted = true; page = 1
            error = when { local.isEmpty() -> "Le catalogue se charge, revenez dans un instant."
                found.isEmpty() -> "Aucun titre ne correspond à ce mélange. Retirez une envie ou changez d'époque."
                else -> "" }
            return
        }
        // A new selection always wins over a page still loading for the previous one.
        if (!reset && (loading || exhausted)) return
        val wanted = selection
        loading = true; error = ""
        try {
            if (reset) {
                val (found, wider) = catalog.mix(wanted, 1)
                if (selection != wanted) return
                items = rank(found.distinctBy { CatalogIdentity.title(it.title) })
                widened = wider; page = 1; stage = 0; looseFrom = null; exhausted = false
                if (items.isEmpty()) error = "Aucun titre ne correspond à ce mélange. Retirez une envie ou changez d'époque."
                return
            }
            // Endless: exact pages, then the same mix less strictly, then any of the ambiences.
            var added = 0
            var tries = 0
            while (added == 0 && !exhausted && tries++ < 4) {
                val next = page + 1
                val found = catalog.mixPage(wanted, next, stage)
                if (selection != wanted) return
                val known = items.map { CatalogIdentity.title(it.title) }.toSet()
                val fresh = rank(found.filter { CatalogIdentity.title(it.title) !in known }.distinctBy { CatalogIdentity.title(it.title) })
                if (fresh.isNotEmpty() && stage > 0 && looseFrom == null) looseFrom = items.size
                items = items + fresh; added = fresh.size; page = next
                if (found.isEmpty() || next >= ENDLESS_PAGES) {
                    if (stage + 1 < endlessStages(selection)) { stage++; page = 0 } else exhausted = true
                }
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { if (selection == wanted) error = "Catalogue indisponible pour le moment." }
        finally { if (selection == wanted) loading = false }
    }
    // With TMDb the mix does not depend on the sites' catalogue: it is not reloaded while that one grows.
    val localKey = if (catalog.available) -1 else local.size / 50
    LaunchedEffect(selection, localKey) {
        // Back from a title: same titles, same place. A failed load is retried instead.
        if (memory.loadedFor == selection to localKey && items.isNotEmpty()) return@LaunchedEffect
        delay(350) // several quick choices make a single request
        exhausted = false; loading = false; load(reset = true)
        memory.loadedFor = selection to localKey
        gridState.scrollToItem(0)
    }
    LaunchedEffect(gridState) {
        snapshotFlow { (gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= gridState.layoutInfo.totalItemsCount - 8 }
            .distinctUntilChanged().collect { if (it && items.isNotEmpty()) load(reset = false) }
    }

    LazyVerticalGrid(GridCells.Adaptive(posterCell(wide, CompactPosters.current)), state = gridState, modifier = Modifier.fillMaxSize().bleed(),
        horizontalArrangement = Arrangement.spacedBy(12.dp + PosterInset * 2), verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(start = PosterBleed, end = PosterBleed, bottom = 32.dp)) {
        item(key = "mix:header", span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                RowHeading("Mixer", "Combinez vos envies pour trouver le film de la soirée", large = true) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Action("Surprenez-moi") {
                            val seed = System.nanoTime()
                            val picks = themes.sortedBy { ThemeRanker.jitter(seed, Anime(it.id, "", emptyList(), it.id)) - .6 * taste.affinity(it.mood) }
                                .filter { it.movie != null }.take(2)
                            selection = MixSelection(picks, MixFormat.FILMS)
                        }
                        if (!selection.isEmpty) Action("Réinitialiser") { selection = MixSelection() }
                    }
                }
                ChoiceRow("Ambiance · jusqu'à 3", themes, { it in selection.themes }, { it.title }) { theme ->
                    selection = selection.copy(themes = if (theme in selection.themes) selection.themes - theme
                        else (selection.themes + theme).takeLast(3))
                }
                ChoiceRow("Format", MixFormat.entries, { it == selection.format }, { it.label }) { selection = selection.copy(format = it) }
                ChoiceRow("Époque · plusieurs possibles", listOf<MixEra?>(null) + MixEra.entries,
                    { if (it == null) selection.eras.isEmpty() else it in selection.eras }, { it?.label ?: "Toutes les époques" }) { era ->
                    selection = selection.copy(eras = if (era == null) emptySet() else if (era in selection.eras) selection.eras - era else selection.eras + era)
                }
                ChoiceRow("Note moyenne des spectateurs", MixQuality.entries.map { it.label } + listOfNotNull("Moins de 1 h 40".takeIf { catalog.available }),
                    { label -> if (label == "Moins de 1 h 40") selection.short else selection.quality.label == label }, { it }) { label ->
                    selection = if (label == "Moins de 1 h 40") selection.copy(short = !selection.short)
                        else selection.copy(quality = MixQuality.entries.first { it.label == label })
                }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Accent.copy(alpha = .16f), Color(0xFF111111))))
                    .border(1.dp, Accent.copy(alpha = .35f), RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("VOTRE SOIRÉE", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                        Text(selection.summary(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2)
                        Text(when {
                            loading && items.isEmpty() -> "Recherche…"
                            error.isNotBlank() -> error
                            widened -> "Peu de titres réunissent tout : la sélection a été élargie."
                            else -> "${items.size}${if (!exhausted) "+" else ""} titres, les plus adaptés à vos goûts en premier"
                        }, color = if (error.isNotBlank()) Coral else Muted, fontSize = 12.sp)
                    }
                }
            }
        }
        val split = looseFrom?.coerceAtMost(items.size) ?: items.size
        gridItems(items.take(split), key = { "mix:${it.id}" }) { item -> PosterCard(item, Modifier.bleed(PosterInset).then(cardModifier(item)).fillMaxWidth()) { onOpen(item) } }
        if (split < items.size) {
            item(key = "mix:close", span = { GridItemSpan(maxLineSpan) }) {
                RowHeading("Dans le même esprit", "Titres proches de votre mélange", Modifier.padding(top = 10.dp))
            }
            gridItems(items.drop(split), key = { "mix:${it.id}" }) { item -> PosterCard(item, Modifier.bleed(PosterInset).then(cardModifier(item)).fillMaxWidth()) { onOpen(item) } }
        }
        if (items.isNotEmpty() && catalog.available) item(key = "mix:more", span = { GridItemSpan(maxLineSpan) }) {
            MoreFooter(loading, exhausted) { scope.launch { load(reset = false) } }
        }
    }
}

/** The end of an endless grid: "Voir plus" (also loaded on its own while scrolling), or the end. */
@Composable
private fun MoreFooter(loading: Boolean, exhausted: Boolean, onMore: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
        when {
            loading -> Text("Chargement…", color = Muted, fontSize = 13.sp)
            exhausted -> {}
            else -> Pill("Voir plus", selected = false, onClick = onMore)
        }
    }
}

/** The mixer's state, kept while the app runs: leaving for a title and coming back changes nothing. */
internal class MixState {
    var selection by mutableStateOf(MixSelection())
    var items by mutableStateOf<List<Anime>>(emptyList())
    var page by mutableIntStateOf(0)
    var widened by mutableStateOf(false)
    var exhausted by mutableStateOf(false)
    var stage by mutableIntStateOf(0)
    var looseFrom by mutableStateOf<Int?>(null)
    var error by mutableStateOf("")
    /** The selection (and local catalogue size) the items were loaded for. */
    var loadedFor: Pair<MixSelection, Int>? = null
    val gridState = androidx.compose.foundation.lazy.grid.LazyGridState()
}

internal object MixMemory {
    val state = MixState()
}

/** An opened "Voir plus" grid: its titles, pages and scroll. */
internal class GridMemory(fetched: List<Anime>, exhausted: Boolean) {
    var fetched by mutableStateOf(fetched)
    var page by mutableIntStateOf(0)
    var exhausted by mutableStateOf(exhausted)
    var stage by mutableIntStateOf(0)
    val gridState = androidx.compose.foundation.lazy.grid.LazyGridState()
}

/** Scroll positions kept while the app runs, so going back from a title returns to the same place. */
/** The similar rows and scroll of the last title pages: back to a title, both are as they were. */
internal object DetailMemory {
    val similar = BoundedCache<String, List<ThemedCatalog.Row>>(8)
    private val lists = BoundedCache<String, androidx.compose.foundation.lazy.LazyListState>(8)
    fun list(id: String) = lists.getOrPut(id) { androidx.compose.foundation.lazy.LazyListState() }
}

/** « Voir des titres similaires »: a card-like button, accent bar, what it shows, a chevron. */
@Composable
internal fun SimilarTitlesButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(modifier.fillMaxWidth().heightIn(min = 66.dp).onFocusChanged { focused = it.isFocused }.clip(shape)
        .background(if (focused) Color.White else Color(0xFF151515))
        .border(1.dp, if (focused) Color.White else Color(0xFF2A2A2A), shape)
        .semantics { contentDescription = "Voir des titres similaires" }
        .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.width(4.dp).height(36.dp).clip(RoundedCornerShape(2.dp)).background(Accent))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Voir des titres similaires", color = if (focused) Color.Black else Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text("La saga, le réalisateur, les acteurs et ceux du même esprit", color = if (focused) Color(0xFF3A3A3A) else Muted, fontSize = 12.sp, maxLines = 1)
        }
        Text("›", color = if (focused) Color.Black else Accent, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    }
}

internal object ScrollMemory {
    // The rows met lately (the home shows a handful, similar titles a few per page): bounded.
    private val rows = BoundedCache<String, androidx.compose.foundation.lazy.LazyListState>(60)
    private var grid: Pair<String, GridMemory>? = null

    fun row(key: String) = rows.getOrPut(key) { androidx.compose.foundation.lazy.LazyListState() }

    /** The last opened grid is kept; opening another theme starts that one from the top. */
    fun grid(title: String, create: () -> GridMemory): GridMemory = synchronized(this) {
        grid?.takeIf { it.first == title }?.second ?: create().also { grid = title to it }
    }

    fun peekGrid(title: String): GridMemory? = synchronized(this) { grid?.takeIf { it.first == title }?.second }

    /** "Voir plus" closed: the next opening of a theme starts from the top. */
    fun closeGrid() = synchronized(this) { grid = null }
}

// ---- Skeletons ---------------------------------------------------------------------------
// Static grey blocks the size of what will come: no shimmer or animation (nearly free on a
// weak projector), and nothing jumps under the viewer's finger or remote when content arrives.

private val SkeletonColor = Color(0xFF1C1C1C)

@Composable
internal fun SkeletonBar(modifier: Modifier) {
    Box(modifier.background(SkeletonColor, RoundedCornerShape(4.dp)))
}

/** The exact footprint of a PosterCard: 2:3 artwork, a two-line title, the year. */
@Composable
internal fun PosterSkeleton(modifier: Modifier = Modifier) {
    Column(modifier.padding(PosterInset)) {
        SkeletonBar(Modifier.fillMaxWidth().aspectRatio(2f / 3f))
        Column(Modifier.padding(top = 12.dp).height(40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SkeletonBar(Modifier.fillMaxWidth(.85f).height(12.dp))
            SkeletonBar(Modifier.fillMaxWidth(.5f).height(12.dp))
        }
        SkeletonBar(Modifier.width(32.dp).height(11.dp))
    }
}

/** A themed row still loading, with the same height as [ThemeCarousel]. */
@Composable
internal fun ThemeRowSkeleton(title: String? = null) {
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "Chargement ${title.orEmpty()}" }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(4.dp).height(36.dp).background(Accent.copy(alpha = .35f), RoundedCornerShape(2.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (title != null) Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                else SkeletonBar(Modifier.width(220.dp).height(26.dp))
                SkeletonBar(Modifier.width(260.dp).height(16.dp))
            }
            SkeletonBar(Modifier.width(96.dp).height(36.dp))
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val count = posterCount(maxWidth, CompactPosters.current)
            val gap = 12.dp
            val cardWidth = posterCardWidth(maxWidth, count, gap)
            // Placed like the row it stands for (pictures on the page's edges).
            Row(horizontalArrangement = Arrangement.spacedBy(gap), modifier = Modifier.bleed().padding(PosterRowPadding)) {
                repeat(kotlin.math.ceil(count).toInt()) { PosterSkeleton(Modifier.width(cardWidth)) }
            }
        }
    }
}

/** Lines of text still loading (synopsis). */
@Composable
internal fun TextSkeleton(lines: Int = 3) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(lines) { index -> SkeletonBar(Modifier.fillMaxWidth(if (index == lines - 1) .6f else 1f).height(14.dp)) }
    }
}

/** Buttons still loading (servers, episodes): same height as an Action. */
@Composable
internal fun ButtonsSkeleton(count: Int = 3) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(count) { SkeletonBar(Modifier.fillMaxWidth().height(46.dp)) }
    }
}

/**
 * Affiches visibles par rangée, avec un début de la suivante pour montrer que la rangée continue.
 * Le bureau (60 % : environ 1550 dp de large) en montre 8 ; la TV (960 dp) 4. « Taille des affiches :
 * Compact » (réglages) en ajoute environ deux.
 */
internal fun posterCount(width: androidx.compose.ui.unit.Dp, compact: Boolean = false): Float = when {
    width >= 1450.dp -> if (compact) 10.4f else 8.4f
    width >= 1200.dp -> if (compact) 8.4f else 6.4f
    width >= 700.dp -> if (compact) 5.4f else 4.4f
    else -> if (compact) 3.4f else 2.6f
}

/** Smallest poster width of a full page of posters (« Voir plus », Mixer, Au cinéma). Compact: about two more per line. */
internal fun posterCell(wide: Boolean, compact: Boolean): androidx.compose.ui.unit.Dp =
    if (compact) { if (wide) 125.dp else 95.dp } else { if (wide) 165.dp else 120.dp }
