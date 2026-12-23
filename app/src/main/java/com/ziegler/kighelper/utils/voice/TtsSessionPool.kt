package com.ziegler.kighelper.utils.voice

/**
 * 端侧 TTS 模型会话 LRU 池。
 *
 * 默认最多常驻 2 个已加载模型（例如中文主模型 + 日语/英语模型），
 * 在多语言短语间切换时无需反复冷加载 ONNX 权重；在系统内存紧张时可按 LRU 顺序收缩释放。
 */
class TtsSessionPool<V : Any>(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES, private val onEvict: (V) -> Unit
) {
    init {
        require(maxEntries >= 1) { "maxEntries must be >= 1" }
    }

    private val entries = LinkedHashMap<String, V>(maxEntries + 1, 0.75f, true)

    @Synchronized
    fun get(key: String): V? = entries[key]

    @Synchronized
    fun contains(key: String): Boolean = entries.containsKey(key)

    @Synchronized
    fun put(key: String, value: V) {
        val evicted = mutableListOf<V>()
        val previous = entries.put(key, value)
        if (previous != null && previous !== value) {
            evicted.add(previous)
        }
        while (entries.size > maxEntries) {
            val eldestKey = entries.entries.first().key
            entries.remove(eldestKey)?.let { evicted.add(it) }
        }
        evicted.forEach(onEvict)
    }

    @Synchronized
    fun remove(key: String): Boolean {
        val removed = entries.remove(key) ?: return false
        onEvict(removed)
        return true
    }

    @Synchronized
    fun removeWhere(predicate: (String) -> Boolean) {
        val toRemove = entries.keys.filter(predicate)
        val evicted = toRemove.mapNotNull { entries.remove(it) }
        evicted.forEach(onEvict)
    }

    @Synchronized
    fun trimToSize(targetSize: Int) {
        val safeTarget = targetSize.coerceAtLeast(0)
        val evicted = mutableListOf<V>()
        while (entries.size > safeTarget) {
            val eldestKey = entries.entries.first().key
            entries.remove(eldestKey)?.let { evicted.add(it) }
        }
        evicted.forEach(onEvict)
    }

    @Synchronized
    fun clear() {
        val evicted = entries.values.toList()
        entries.clear()
        evicted.forEach(onEvict)
    }

    @Synchronized
    fun size(): Int = entries.size

    @Synchronized
    fun keysSnapshot(): List<String> = entries.keys.toList()

    companion object {
        const val DEFAULT_MAX_ENTRIES = 2
    }
}
