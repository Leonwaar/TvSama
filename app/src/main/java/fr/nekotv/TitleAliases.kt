package fr.nekotv

/** Common translated titles supplement the alternate titles supplied by catalogues. */
object TitleAliases {
    private val groups = listOf(
        listOf("Back to the Future", "Retour vers le futur"),
        listOf("The Super Mario Galaxy Movie", "Super Mario Galaxy, le film", "Super Mario Galaxy - Il film"),
        listOf("The Hunchback, Soul of Paris", "Quasimodo, l’âme de Paris", "Quasimodo, el alma de París"),
        listOf("Mushoku Tensei", "Moshoku Tensei", "Mushoku Tensei: Jobless Reincarnation", "Mushoku Tensei: Isekai Ittara Honki Dasu"),
        listOf("The Simpsons", "Les Simpson", "Les Simpsons", "Simpson"),
        listOf("Hunter x Hunter", "Hunter X Hunter", "Hunter × Hunter", "HxH", "Hunter x Hunter Kai", "ハンター×ハンター"),
        listOf("The Disastrous Life of Saiki K.", "Saiki Kusuo no Psi-nan", "Saiki Kusuo", "Saiki K", "Saiki", "Saiku", "Saiki Kusuo no Sainan", "Saiki Kusuo no Ψ Nan (TV)", "Saiki Kusuo no Ψ Nan", "斉木楠雄のΨ難", "Saiki Kusuo no Ψ-nan: Kanketsu-hen", "Saiki Kusuo no Ψ-nan: Ψ-shidou-hen", "The Disastrous Life of Saiki K.: Reawakened", "Le Désastreux Pouvoir de Saiki K."),
        listOf("Classroom of the Elite", "Classroom of Elite", "Youkoso Jitsuryoku Shijou Shugi no Kyoushitsu e", "ようこそ実力至上主義の教室へ"),
        listOf("Attack on Titan", "L’Attaque des Titans", "Shingeki no Kyojin", "進撃の巨人"),
        listOf("Demon Slayer", "Kimetsu no Yaiba", "鬼滅の刃"),
        listOf("Assassination Classroom", "Ansatsu Kyoushitsu", "暗殺教室"),
        listOf("My Hero Academia", "Boku no Hero Academia", "僕のヒーローアカデミア"),
        listOf("Spirited Away", "Le Voyage de Chihiro", "Sen to Chihiro no Kamikakushi", "千と千尋の神隠し"),
        listOf("Howl’s Moving Castle", "Le Château ambulant", "Howl no Ugoku Shiro", "ハウルの動く城"),
        listOf("Your Name", "Kimi no Na wa", "君の名は"),
        listOf("Weathering with You", "Les Enfants du temps", "Tenki no Ko", "天気の子"),
        listOf("Princess Mononoke", "Princesse Mononoké", "Mononoke Hime", "もののけ姫"),
        listOf("The Lord of the Rings: The Fellowship of the Ring", "Le Seigneur des anneaux : La Communauté de l’anneau"),
        listOf("The Lord of the Rings: The Two Towers", "Le Seigneur des anneaux : Les Deux Tours"),
        listOf("The Lord of the Rings: The Return of the King", "Le Seigneur des anneaux : Le Retour du roi")
    )
    private val combiningMarks = Regex("\\p{M}")
    private fun key(value: String) = java.text.Normalizer.normalize(value.lowercase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
        .replace(combiningMarks, "").filter { it.isLetterOrDigit() }
    private fun tokens(value: String) = java.text.Normalizer.normalize(value.lowercase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
        .replace(combiningMarks, "")
        .split(Regex("[^a-z0-9]+"))
        .filter { it.length >= 4 }

    /**
     * Damerau–Levenshtein similarity in [0, 1]. Below [atLeast] the exact value is not needed: a
     * length gap that already rules it out returns 0 without the quadratic pass (the distance is at
     * least the length difference). Three rolling rows replace the full matrix.
     */
    internal fun similarity(a: String, b: String, atLeast: Double = 0.0): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val longest = maxOf(a.length, b.length)
        if (1.0 - kotlin.math.abs(a.length - b.length).toDouble() / longest < atLeast) return 0.0
        var before = IntArray(b.length + 1)
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var value = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) value = minOf(value, before[j - 2] + cost)
                current[j] = value
            }
            val spare = before; before = previous; previous = current; current = spare
        }
        return 1.0 - previous[b.length].toDouble() / longest
    }

    // Pure lookups over a fixed table, asked for the same titles by every comparison of a search
    // merge: each title is worked out once (bounded, cleared when full).
    private val variantCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val exactCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val canonicalCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun <T : Any> java.util.concurrent.ConcurrentHashMap<String, T>.memo(value: String, compute: () -> T): T =
        this[value] ?: compute().also { if (size >= 2048) clear(); this[value] = it }

    private val index = groups.flatMap { group -> group.map { key(it) to group } }.toMap()
    private val tokenIndex: List<Pair<String, List<String>>> = groups.flatMap { group ->
        group.flatMap { alias -> tokens(alias).map { token -> token to group } }
    }.distinctBy { it.first to it.second.first() }

    /** Curated aliases for an exact (normalised) title only, never a fuzzy neighbour. */
    fun exactVariants(value: String): List<String> = exactCache.memo(value) { index[key(CatalogIdentity.numberedBase(value))].orEmpty() }

    fun variants(value: String): List<String> = variantCache.memo(value) { computeVariants(value) }

    private fun computeVariants(value: String): List<String> {
        val k = key(CatalogIdentity.numberedBase(value))
        index[k]?.let { return it }
        if (k.length < 4) return emptyList()
        val queryTokens = tokens(value).ifEmpty { listOf(k) }
        val matched = tokenIndex
            .mapNotNull { (token, group) ->
                val best = queryTokens.maxOf { q -> similarity(q, token, atLeast = 0.78) }
                if (best >= 0.78) best to group else null
            }
            .maxByOrNull { it.first }
            ?.second
        return matched.orEmpty()
    }

    fun canonical(value: String): String = canonicalCache.memo(value) { index[key(CatalogIdentity.seriesTitle(value))]?.first() ?: value }
    fun seasonNumber(value: String): Int? = if (!value.contains("Saiki", true)) null else when {
        value.contains("Kanketsu-hen", true) -> 3
        value.contains("shidou-hen", true) || value.contains("Saiki K.: Reawakened", true) || value.contains("Reawakened", true) -> 4
        Regex("(?i)\\b(saison\\s*2|season\\s*2|s0?2)\\b").containsMatchIn(value) || value.trimEnd().endsWith("2") -> 2
        else -> null
    }
}
