package com.tobyngn.sense.adapter

import net.minecraft.network.FriendlyByteBuf

interface DeltaCodec<T> {
    fun write(buf: FriendlyByteBuf, base: T?, value: T): T

    fun read(buf: FriendlyByteBuf, current: T): T
}

class ListDeltaCodec<E>(private val element: TypeAdapter<E>) : DeltaCodec<List<E>> {
    override fun write(buf: FriendlyByteBuf, base: List<E>?, value: List<E>): List<E> {
        val changed =
            if (base == null) null
            else value.indices.filter { it >= base.size || !element.equals(base[it], value[it]) }
        if (changed == null || changed.size * 2 > value.size) {
            buf.writeBoolean(false)
            buf.writeVarInt(value.size)
            for (e in value) element.netCodec.write(buf, e)
            return value.map(element.copy)
        }
        buf.writeBoolean(true)
        buf.writeVarInt(value.size)
        buf.writeVarInt(changed.size)
        for (i in changed) {
            buf.writeVarInt(i)
            element.netCodec.write(buf, value[i])
        }
        val snapshot = ArrayList<E>(value.size)
        for (i in value.indices) snapshot +=
            if (i < base!!.size && element.equals(base[i], value[i])) base[i]
            else element.copy(value[i])
        return snapshot
    }

    override fun read(buf: FriendlyByteBuf, current: List<E>): List<E> {
        val isDelta = buf.readBoolean()
        val size = buf.readVarInt()
        if (!isDelta) {
            val out = ArrayList<E>(minOf(size, buf.readableBytes()))
            repeat(size) { out += element.netCodec.read(buf) }
            return out
        }
        val out = ArrayList<Any?>(size)
        for (i in 0 until size) out += if (i < current.size) current[i] else MISSING
        repeat(buf.readVarInt()) {
            val index = buf.readVarInt()
            check(index in 0 until size) { "List delta index $index out of range for size $size" }
            out[index] = element.netCodec.read(buf)
        }
        check(MISSING !in out) { "List delta did not fill every new element" }
        @Suppress("UNCHECKED_CAST")
        return out as List<E>
    }

    private object MISSING
}

class SetDeltaCodec<E>(private val element: TypeAdapter<E>) : DeltaCodec<Set<E>> {
    override fun write(buf: FriendlyByteBuf, base: Set<E>?, value: Set<E>): Set<E> {
        val removed = base?.filter { it !in value }
        val added = base?.let { b -> value.filter { it !in b } }
        if (removed == null || added == null || (removed.size + added.size) * 2 > value.size) {
            buf.writeBoolean(false)
            writeAll(buf, value)
            return value.mapTo(LinkedHashSet(), element.copy)
        }
        buf.writeBoolean(true)
        writeAll(buf, removed)
        writeAll(buf, added)
        val snapshot = LinkedHashSet(base)
        snapshot.removeAll(removed.toSet())
        added.mapTo(snapshot, element.copy)
        return snapshot
    }

    override fun read(buf: FriendlyByteBuf, current: Set<E>): Set<E> {
        if (!buf.readBoolean())
            return LinkedHashSet<E>().also { out ->
                repeat(buf.readVarInt()) { out += element.netCodec.read(buf) }
            }
        val out = LinkedHashSet(current)
        repeat(buf.readVarInt()) { out -= element.netCodec.read(buf) }
        repeat(buf.readVarInt()) { out += element.netCodec.read(buf) }
        return out
    }

    private fun writeAll(buf: FriendlyByteBuf, elements: Collection<E>) {
        buf.writeVarInt(elements.size)
        for (e in elements) element.netCodec.write(buf, e)
    }
}

class MapDeltaCodec<K, V>(private val key: TypeAdapter<K>, private val value: TypeAdapter<V>) :
    DeltaCodec<Map<K, V>> {
    override fun write(buf: FriendlyByteBuf, base: Map<K, V>?, value: Map<K, V>): Map<K, V> {
        val removed = base?.keys?.filter { it !in value }
        val changed = base?.let { b ->
            value.entries.filter { (k, v) -> k !in b || !this.value.equals(b.getValue(k), v) }
        }
        if (removed == null || changed == null || (removed.size + changed.size) * 2 > value.size) {
            buf.writeBoolean(false)
            writeEntries(buf, value.entries)
            return value.entries.associateTo(LinkedHashMap()) {
                key.copy(it.key) to this.value.copy(it.value)
            }
        }
        buf.writeBoolean(true)
        buf.writeVarInt(removed.size)
        for (k in removed) key.netCodec.write(buf, k)
        writeEntries(buf, changed)
        val snapshot = LinkedHashMap(base)
        for (k in removed) snapshot.remove(k)
        for ((k, v) in changed) snapshot[key.copy(k)] = this.value.copy(v)
        return snapshot
    }

    override fun read(buf: FriendlyByteBuf, current: Map<K, V>): Map<K, V> {
        val isDelta = buf.readBoolean()
        val out = if (isDelta) LinkedHashMap(current) else LinkedHashMap()
        if (isDelta) repeat(buf.readVarInt()) { out.remove(key.netCodec.read(buf)) }
        repeat(buf.readVarInt()) { out[key.netCodec.read(buf)] = value.netCodec.read(buf) }
        return out
    }

    private fun writeEntries(buf: FriendlyByteBuf, entries: Collection<Map.Entry<K, V>>) {
        buf.writeVarInt(entries.size)
        for ((k, v) in entries) {
            key.netCodec.write(buf, k)
            value.netCodec.write(buf, v)
        }
    }
}
