package fr.nekotv

/**
 * A small in-memory cache that forgets the least recently used entries past [max]: the endless
 * home and searches meet thousands of titles, and a weak projector has little RAM to spare.
 */
internal class BoundedCache<K, V>(private val max: Int) {
    private val map = object : LinkedHashMap<K, V>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > max
    }
    @Synchronized operator fun get(key: K): V? = map[key]
    @Synchronized operator fun set(key: K, value: V) { map[key] = value }
    @Synchronized fun getOrPut(key: K, create: () -> V): V = map[key] ?: create().also { map[key] = it }
    @Synchronized fun clear() = map.clear()
    @Synchronized fun size() = map.size
}
