package fr.nekotv.desktop

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Outil de paquet : remplace l'icône et les informations de version du lanceur Windows (PE32+)
 * sans Windows. Les ressources d'origine sont relues, l'icône et la version remplacées, et le
 * tout est écrit dans une nouvelle section ; l'ancienne reste en place, inutilisée.
 *
 * Usage : ExePatcher <TvSama.exe> <icône.ico> <version> <description>
 */
object ExePatcher {
    private const val RT_ICON = 3
    private const val RT_GROUP_ICON = 14
    private const val RT_VERSION = 16

    /** Clé d'un niveau de l'arbre : un numéro ou un nom. */
    private data class Key(val id: Int?, val name: String?) : Comparable<Key> {
        override fun compareTo(other: Key): Int = when {
            name != null && other.name != null -> name.compareTo(other.name)
            name != null -> -1
            other.name != null -> 1
            else -> id!!.compareTo(other.id!!)
        }
    }

    private class Leaf(val type: Key, val name: Key, val lang: Int, val data: ByteArray, val codePage: Int)

    private fun align(value: Int, to: Int) = (value + to - 1) / to * to

    @JvmStatic fun main(args: Array<String>) {
        patch(File(args[0]), File(args[1]), args.getOrElse(2) { "1.0.0" }, args.getOrElse(3) { "TvSama" })
        println("Lanceur mis à jour : ${args[0]}")
    }

    fun patch(exe: File, ico: File, version: String, description: String) {
        var bytes = exe.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val pe = buf.getInt(0x3C)
        check(buf.getInt(pe) == 0x00004550) { "Pas un exécutable PE" }
        val coff = pe + 4
        val sectionCount = buf.getShort(coff + 2).toInt() and 0xFFFF
        val optionalSize = buf.getShort(coff + 16).toInt() and 0xFFFF
        val opt = coff + 20
        check(buf.getShort(opt).toInt() and 0xFFFF == 0x20B) { "Seuls les exécutables 64 bits sont pris en charge" }
        val sectionAlignment = buf.getInt(opt + 32)
        val fileAlignment = buf.getInt(opt + 36)
        val sizeOfHeaders = buf.getInt(opt + 60)
        val dirs = opt + 112
        val resourceRva = buf.getInt(dirs + 2 * 8)
        val sections = opt + optionalSize

        data class Section(val va: Int, val vsize: Int, val raw: Int, val rawSize: Int)
        val table = (0 until sectionCount).map { i ->
            val s = sections + i * 40
            Section(buf.getInt(s + 12), buf.getInt(s + 8), buf.getInt(s + 20), buf.getInt(s + 16))
        }
        fun offset(rva: Int): Int {
            val s = table.first { rva >= it.va && rva < it.va + maxOf(it.vsize, it.rawSize) }
            return rva - s.va + s.raw
        }

        // ---- Lecture de l'arbre de ressources ----
        val leaves = mutableListOf<Leaf>()
        if (resourceRva != 0) {
            val base = offset(resourceRva)
            fun key(raw: Int): Key = if (raw < 0) {
                val at = base + (raw and 0x7FFFFFFF)
                val length = buf.getShort(at).toInt() and 0xFFFF
                Key(null, String(bytes, at + 2, length * 2, Charsets.UTF_16LE))
            } else Key(raw and 0xFFFF, null)
            fun entries(dir: Int): List<Pair<Int, Int>> {
                val count = (buf.getShort(dir + 12).toInt() and 0xFFFF) + (buf.getShort(dir + 14).toInt() and 0xFFFF)
                return (0 until count).map { buf.getInt(dir + 16 + it * 8) to buf.getInt(dir + 20 + it * 8) }
            }
            for ((typeRaw, typeOff) in entries(base)) {
                val typeDir = base + (typeOff and 0x7FFFFFFF)
                for ((nameRaw, nameOff) in entries(typeDir)) {
                    val nameDir = base + (nameOff and 0x7FFFFFFF)
                    for ((lang, dataOff) in entries(nameDir)) {
                        val entry = base + dataOff
                        val rva = buf.getInt(entry); val size = buf.getInt(entry + 4); val cp = buf.getInt(entry + 8)
                        val at = offset(rva)
                        leaves += Leaf(key(typeRaw), key(nameRaw), lang and 0xFFFF, bytes.copyOfRange(at, at + size), cp)
                    }
                }
            }
        }

        // ---- Nouvelle icône et nouvelle version ----
        val groupName = leaves.firstOrNull { it.type.id == RT_GROUP_ICON }?.name ?: Key(1, null)
        val lang = leaves.firstOrNull { it.type.id == RT_GROUP_ICON }?.lang ?: 0x0409
        leaves.removeAll { it.type.id == RT_ICON || it.type.id == RT_GROUP_ICON || it.type.id == RT_VERSION }
        val icoBuf = ByteBuffer.wrap(ico.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val count = icoBuf.getShort(4).toInt() and 0xFFFF
        val group = ByteBuffer.allocate(6 + 14 * count).order(ByteOrder.LITTLE_ENDIAN)
        group.putShort(0).putShort(1).putShort(count.toShort())
        for (i in 0 until count) {
            val e = 6 + i * 16
            val size = icoBuf.getInt(e + 8); val at = icoBuf.getInt(e + 12)
            leaves += Leaf(Key(RT_ICON, null), Key(i + 1, null), lang, ico.readBytes().copyOfRange(at, at + size), 0)
            group.put(icoBuf.get(e)).put(icoBuf.get(e + 1)).put(icoBuf.get(e + 2)).put(0)
                .putShort(icoBuf.getShort(e + 4)).putShort(icoBuf.getShort(e + 6)).putInt(size).putShort((i + 1).toShort())
        }
        leaves += Leaf(Key(RT_GROUP_ICON, null), groupName, lang, group.array(), 0)
        leaves += Leaf(Key(RT_VERSION, null), Key(1, null), 0x040C, versionInfo(version, description), 0)

        // ---- Écriture de la nouvelle section ----
        val last = table.maxBy { it.va }
        val newVa = align(last.va + maxOf(last.vsize, last.rawSize), sectionAlignment)
        val section = buildSection(leaves, newVa)
        val endOfSections = table.maxOf { it.raw + it.rawSize }
        val newRaw = align(endOfSections, fileAlignment)
        val rawSize = align(section.size, fileAlignment)
        val header = sections + sectionCount * 40
        check(header + 40 <= sizeOfHeaders && header + 40 <= table.minOf { it.raw }) { "Pas de place pour une section supplémentaire" }
        // Une signature éventuelle (fin de fichier) n'est plus valable : elle est retirée.
        bytes = bytes.copyOf(newRaw + rawSize)
        val out = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        System.arraycopy(section, 0, bytes, newRaw, section.size)
        val name = ".tvsrc".toByteArray(Charsets.US_ASCII).copyOf(8)
        System.arraycopy(name, 0, bytes, header, 8)
        out.putInt(header + 8, section.size).putInt(header + 12, newVa).putInt(header + 16, rawSize).putInt(header + 20, newRaw)
            .putInt(header + 24, 0).putInt(header + 28, 0).putInt(header + 32, 0).putInt(header + 36, 0x40000040)
        out.putShort(coff + 2, (sectionCount + 1).toShort())
        out.putInt(opt + 56, align(newVa + section.size, sectionAlignment)) // SizeOfImage
        out.putInt(opt + 64, 0) // CheckSum
        out.putInt(dirs + 2 * 8, newVa).putInt(dirs + 2 * 8 + 4, section.size)
        out.putInt(dirs + 4 * 8, 0).putInt(dirs + 4 * 8 + 4, 0)
        exe.writeBytes(bytes)
    }

    /** Arbre de ressources (types, noms, langues), entrées de données, chaînes puis données. */
    private fun buildSection(leaves: List<Leaf>, sectionVa: Int): ByteArray {
        val tree = leaves.groupBy { it.type }.toSortedMap().mapValues { (_, l) -> l.groupBy { it.name }.toSortedMap().mapValues { (_, x) -> x.sortedBy { it.lang } } }
        fun dirSize(n: Int) = 16 + n * 8
        var size = dirSize(tree.size)
        tree.values.forEach { names -> size += dirSize(names.size); names.values.forEach { size += dirSize(it.size) } }
        val dataEntries = size
        size += leaves.size * 16
        val strings = linkedMapOf<String, Int>()
        val allKeys = tree.keys + tree.values.flatMap { it.keys }
        allKeys.mapNotNull { it.name }.distinct().forEach { s -> strings[s] = size; size += 2 + s.length * 2 }
        size = align(size, 8)
        val dataOffsets = HashMap<Leaf, Int>()
        val ordered = tree.values.flatMap { names -> names.values.flatten() }
        ordered.forEach { leaf -> dataOffsets[leaf] = size; size = align(size + leaf.data.size, 8) }

        val out = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        var nextDir = 0
        var nextData = dataEntries
        fun keyField(k: Key) = if (k.name != null) (strings[k.name]!! or Int.MIN_VALUE) else k.id!!
        fun writeDir(at: Int, keys: List<Key>) {
            out.putInt(at, 0).putInt(at + 4, 0).putShort(at + 8, 4).putShort(at + 10, 0)
            out.putShort(at + 12, keys.count { it.name != null }.toShort()).putShort(at + 14, keys.count { it.name == null }.toShort())
        }
        // Niveau 1 : types.
        val root = nextDir; nextDir += dirSize(tree.size)
        writeDir(root, tree.keys.toList())
        tree.entries.forEachIndexed { ti, (type, names) ->
            val typeDir = nextDir; nextDir += dirSize(names.size)
            out.putInt(root + 16 + ti * 8, keyField(type)).putInt(root + 20 + ti * 8, typeDir or Int.MIN_VALUE)
            writeDir(typeDir, names.keys.toList())
            names.entries.forEachIndexed { ni, (name, langs) ->
                val nameDir = nextDir; nextDir += dirSize(langs.size)
                out.putInt(typeDir + 16 + ni * 8, keyField(name)).putInt(typeDir + 20 + ni * 8, nameDir or Int.MIN_VALUE)
                writeDir(nameDir, langs.map { Key(it.lang, null) })
                langs.forEachIndexed { li, leaf ->
                    val entry = nextData; nextData += 16
                    out.putInt(nameDir + 16 + li * 8, leaf.lang).putInt(nameDir + 20 + li * 8, entry)
                    out.putInt(entry, sectionVa + dataOffsets[leaf]!!).putInt(entry + 4, leaf.data.size).putInt(entry + 8, leaf.codePage).putInt(entry + 12, 0)
                }
            }
        }
        strings.forEach { (s, at) -> out.putShort(at, s.length.toShort()); s.forEachIndexed { i, c -> out.putChar(at + 2 + i * 2, c) } }
        dataOffsets.forEach { (leaf, at) -> System.arraycopy(leaf.data, 0, out.array(), at, leaf.data.size) }
        return out.array()
    }

    /** VS_VERSIONINFO : version de fichier et textes affichés par Windows (propriétés, gestionnaire des tâches). */
    private fun versionInfo(version: String, description: String): ByteArray {
        val parts = Regex("\\d+").findAll(version).map { it.value.toInt() }.toList().let { (it + listOf(0, 0, 0, 0)).take(4) }
        val dotted = parts.joinToString(".")
        class Block(val key: String, val value: ByteArray?, val text: Boolean, val children: List<Block>)
        fun encode(b: Block): ByteArray {
            val head = java.io.ByteArrayOutputStream()
            val key = (b.key + "\u0000").toByteArray(Charsets.UTF_16LE)
            val headerSize = 6 + key.size
            val valueOffset = align(headerSize, 4)
            val body = java.io.ByteArrayOutputStream()
            b.value?.let { body.write(it); while (body.size() % 4 != 0) body.write(0) }
            b.children.forEach { child -> val c = encode(child); body.write(c); while (body.size() % 4 != 0) body.write(0) }
            val total = valueOffset + body.size()
            val valueLength = when { b.value == null -> 0; b.text -> b.value.size / 2; else -> b.value.size }
            val bb = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
            bb.putShort(total.toShort()).putShort(valueLength.toShort()).putShort(if (b.text) 1 else 0)
            bb.put(key)
            bb.position(valueOffset); bb.put(body.toByteArray())
            head.write(bb.array())
            return head.toByteArray()
        }
        fun text(key: String, value: String) = Block(key, (value + "\u0000").toByteArray(Charsets.UTF_16LE), true, emptyList())
        val fixed = ByteBuffer.allocate(52).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0xFEEF04BD.toInt()).putInt(0x00010000)
            putInt((parts[0] shl 16) or parts[1]).putInt((parts[2] shl 16) or parts[3])
            putInt((parts[0] shl 16) or parts[1]).putInt((parts[2] shl 16) or parts[3])
            putInt(0x3F).putInt(0).putInt(0x40004).putInt(1).putInt(0).putInt(0).putInt(0)
        }.array()
        val strings = Block("StringFileInfo", null, true, listOf(Block("040C04B0", null, true, listOf(
            text("CompanyName", "TvSama"), text("FileDescription", description), text("FileVersion", dotted),
            text("InternalName", "TvSama"), text("OriginalFilename", "TvSama.exe"), text("ProductName", "TvSama"),
            text("ProductVersion", version)))))
        val translation = Block("VarFileInfo", null, true, listOf(Block("Translation",
            ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putShort(0x040C).putShort(0x04B0).array(), false, emptyList())))
        return encode(Block("VS_VERSION_INFO", fixed, false, listOf(strings, translation)))
    }
}
