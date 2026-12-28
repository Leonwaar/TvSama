package fr.nekotv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.grid.GridItemSpan
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** A countdown on every cinema poster: before and after the release day. */
internal fun releaseDateBadge(date: String?, today: LocalDate = LocalDate.now()): String? {
    val release = isoDay(date) ?: return null
    val days = ChronoUnit.DAYS.between(today, release).toInt()
    // Showing now: a plain "Actuellement", never "since N days". Coming: the countdown.
    return when {
        days <= 0 -> "Actuellement"
        days == 1 -> "Demain"
        days in 2..13 -> "Dans $days jours"
        days in 14..62 -> "Dans ${days / 7} sem."
        else -> "Le ${release.dayOfMonth} ${FRENCH_MONTHS[release.monthValue - 1]}"
    }
}

private val FRENCH_MONTHS = listOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.")

/**
 * "Cette semaine", "À l'affiche" and "Prochainement" in one row: first what is showing now (the
 * latest release first), then what is coming (the soonest first).
 */
internal fun cinemaTimeline(rows: List<CinemaRow>, today: LocalDate = LocalDate.now()): List<Anime> {
    val films = rows.flatMap { row -> row.films.map { it to (row.title == "Prochainement") } }.distinctBy { CatalogIdentity.title(it.first.title) }
    fun date(film: Anime) = isoDay(film.firstAired)
    val (coming, showing) = films.partition { (film, fromUpcoming) -> date(film)?.isAfter(today) ?: fromUpcoming }
    return showing.map { it.first }.sortedByDescending { date(it) ?: LocalDate.MIN } +
        coming.map { it.first }.sortedBy { date(it) ?: LocalDate.MAX }
}

@Composable internal fun ReleaseRowSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.width(180.dp).height(28.dp).background(Color.DarkGray))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(6) { Box(Modifier.width(150.dp).height(225.dp).background(Color.DarkGray)) }
        }
    }
}

/**
 * Expanded card overlay showing backdrop, synopsis, and action to open the film details.
 */
@Composable
internal fun ExpandedReleaseCard(
    film: Anime,
    onOpen: (Anime) -> Unit,
    onClose: () -> Unit
) {
    val overview = remember(film) { SynopsisResolver.resolveOverview(film) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.9f))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .padding(24.dp)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.large)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Artwork(
                    url = film.banner.ifBlank { film.poster },
                    title = "Backdrop ${film.title}",
                    modifier = Modifier.size(120.dp, 180.dp).clip(MaterialTheme.shapes.medium),
                    crop = true,
                    isBanner = true
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text = film.displayTitle("fr"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    ReleaseInfo(film)
                    if (film.rating > 0) {
                        Text(text = "Note : ${String.format(java.util.Locale.FRANCE, "%.1f", film.rating)} / 10", style = MaterialTheme.typography.labelMedium, color = Color.LightGray)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Action("Voir la fiche", primary = true) { onOpen(film) }
                    Action("Fermer") { onClose() }
                }
            }

            if (overview.source == "native" && overview.text.isNotBlank())
                Text(text = overview.text, style = MaterialTheme.typography.bodyMedium, color = Color.LightGray)

            if (film.genres.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    film.genres.take(5).forEach { genre ->
                        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
                            Text(text = genre, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReleaseCarousel(title: String, films: List<Anime>, wide: Boolean, onOpen: (Anime) -> Unit, onSeeAll: () -> Unit = {}) {
    if (films.isEmpty()) return
    val listState = rememberSaveable(title, saver = androidx.compose.foundation.lazy.LazyListState.Saver) { androidx.compose.foundation.lazy.LazyListState() }
    val scope = rememberCoroutineScope()
    var expandedFilm by remember { mutableStateOf<Anime?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Rangée $title, ${films.size} films" }) {
        // The same heading as the themed rows: green bar, title, line below, "Voir tout ›" on the right.
        RowHeading(title, "À l'affiche et bientôt en salle") {
            Pill("Voir tout ›", selected = false, modifier = Modifier.semantics { contentDescription = "Voir tout $title" }, onClick = onSeeAll)
            if (listState.canScrollBackward) IconButton(onClick = { scope.launch { listState.animateScrollToItem((listState.firstVisibleItemIndex - pageSize(wide)).coerceAtLeast(0)) } }, modifier = Modifier.semantics { contentDescription = "Défiler $title vers la gauche" }) { Text("‹") }
            if (listState.canScrollForward) IconButton(onClick = { scope.launch { listState.animateScrollToItem(listState.firstVisibleItemIndex + pageSize(wide)) } }, modifier = Modifier.semantics { contentDescription = "Défiler $title vers la droite" }) { Text("›") }
        }

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = CompactPosters.current
            val count = when { maxWidth >= 1450.dp -> if (compact) 10f else 8f; maxWidth >= 1200.dp -> if (compact) 8f else 6f
                maxWidth >= 700.dp -> if (compact) 5f else 4f; else -> if (compact) 3.2f else 2.5f }
            val gap = 12.dp; val cardWidth = (maxWidth - gap * (count - 1)) / count
            Box {
                WheelLazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(gap), contentPadding = PaddingValues(horizontal = 2.dp)) {
                    items(films, key = { "${it.tmdbId ?: it.id}:$title:${it.year}" }) { film ->
                        CinemaPoster(film, Modifier.width(cardWidth)) { onOpen(film) }
                    }
                }
                if (expandedFilm != null) {
                    ExpandedReleaseCard(
                        film = expandedFilm!!,
                        onOpen = { expandedFilm = null; onOpen(it) },
                        onClose = { expandedFilm = null }
                    )
                }
            }
        }
    }
}

private fun pageSize(wide: Boolean) = if (wide) 6 else 4

/** A cinema poster with its release badge: "Actuellement" in green, or the countdown. */
@Composable
internal fun CinemaPoster(film: Anime, modifier: Modifier = Modifier, cardModifier: Modifier = Modifier, onOpen: () -> Unit) {
    Box(modifier) {
        PosterCard(film, cardModifier.fillMaxWidth()) { onOpen() }
        releaseDateBadge(film.firstAired)?.let { badge ->
            Surface(color = Accent, shape = MaterialTheme.shapes.small, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                Text(text = badge, color = Ink, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
            }
        }
    }
}

/**
 * "Au cinéma", opened: the same page as the other categories (title bar, poster grid), in two
 * parts, what is showing now (latest release first) then what is coming (soonest first).
 */
@Composable
internal fun ReleaseGridPage(rows: List<CinemaRow>, wide: Boolean, onBack: () -> Unit = {}, onOpen: (Anime) -> Unit,
    cardModifier: @Composable (Anime) -> Modifier = { Modifier }) {
    val today = remember { LocalDate.now() }
    val films = remember(rows) { cinemaTimeline(rows, today) }
    val (coming, showing) = remember(films) {
        films.partition { isoDay(it.firstAired)?.isAfter(today) == true }
    }
    val memory = remember { ScrollMemory.grid(CINEMA_GRID) { GridMemory(emptyList(), exhausted = true) } }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Action("‹ Accueil", onClick = onBack)
            RowHeading("Au cinéma", "À l'affiche et bientôt en salle", Modifier.weight(1f), large = true) {
                Text("${films.size} films", color = Muted, fontSize = 13.sp)
            }
        }
        LazyVerticalGrid(GridCells.Adaptive(posterCell(wide, CompactPosters.current)), state = memory.gridState, modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 32.dp)) {
            fun section(title: String, list: List<Anime>) {
                if (list.isEmpty()) return
                item(key = "cinema:$title", span = { GridItemSpan(maxLineSpan) }) {
                    Text(title.uppercase(), color = Accent.copy(alpha = .85f), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp, modifier = Modifier.padding(top = 6.dp))
                }
                gridItems(list, key = { "cinema:${it.tmdbId ?: it.id}" }) { film -> CinemaPoster(film, cardModifier = cardModifier(film)) { onOpen(film) } }
            }
            section("À l'affiche", showing)
            section("Prochainement", coming)
        }
    }
}

internal const val CINEMA_GRID = "Au cinéma · tout"
