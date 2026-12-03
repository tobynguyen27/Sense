package com.tobyngn.sense.managed

import com.mojang.logging.LogUtils
import java.util.BitSet
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtOps
import net.minecraft.network.FriendlyByteBuf

private val LOGGER = LogUtils.getLogger()
private const val FIELD_COUNT_KEY = "sense:field_count"

interface ManagedHolder {
    val managedStorage: ManagedStorage
}

class ManagedStorage(
    private val onPersistedChange: () -> Unit = {},
    private val onSyncDirty: () -> Unit = {},
    private val onRerender: () -> Unit = {},
) {
    private val fields = ArrayList<ManagedField<*>>()
    private val byName = HashMap<String, ManagedField<*>>()
    private val dirty = BitSet()

    val all: List<ManagedField<*>>
        get() = fields

    val isSyncDirty: Boolean
        get() = !dirty.isEmpty

    internal fun <T> register(field: ManagedField<T>): ManagedField<T> {
        require(byName.put(field.name, field) == null) {
            "Duplicate managed property ${field.name}"
        }
        fields += field
        return field
    }

    internal fun nextIndex() = fields.size

    fun markDirty(property: KProperty<*>) {
        mark(
            byName[property.name]
                ?: throw IllegalArgumentException("${property.name} is not managed"),
        )
    }

    internal fun mark(field: ManagedField<*>) {
        if (field.persistKey != null) onPersistedChange()
        if (field.synced) {
            val wasClean = dirty.isEmpty
            dirty.set(field.index)
            if (wasClean) onSyncDirty()
        }
    }

    fun markAllSyncDirty() {
        for (f in fields) if (f.synced) {
            f.resetDeltaBase()
            dirty.set(f.index)
        }
        if (!dirty.isEmpty) onSyncDirty()
    }

    fun save(tag: CompoundTag, forDrop: Boolean = false) {
        for (f in fields) {
            val key = f.persistKey ?: continue
            if (forDrop && !f.dropSaved) continue
            f.saveTo(tag, key)
        }
    }

    fun load(tag: CompoundTag) {
        for (f in fields) {
            val key = f.persistKey ?: continue
            if (tag.contains(key)) f.loadFrom(tag, key, notify = false)
        }
    }

    fun saveSync(tag: CompoundTag) {
        tag.putInt(FIELD_COUNT_KEY, fields.size)
        for (f in fields) if (f.synced) {
            f.saveTo(tag, f.name)
            f.resetDeltaBase()
        }
    }

    fun loadSync(tag: CompoundTag) {
        val count = tag.getInt(FIELD_COUNT_KEY)
        check(count == fields.size) {
            "Managed field count mismatch: received $count, expected ${fields.size}"
        }
        var rerender = false
        for (f in fields) {
            if (!f.synced || !tag.contains(f.name)) continue
            f.loadFrom(tag, f.name, notify = true)
            rerender = rerender || f.rerender
        }
        if (rerender) onRerender()
    }

    fun clearSyncDirty() = dirty.clear()

    fun writeDelta(buf: FriendlyByteBuf) {
        buf.writeVarInt(fields.size)
        buf.writeByteArray(dirty.toByteArray())
        var i = dirty.nextSetBit(0)
        while (i >= 0) {
            fields[i].writeValue(buf)
            i = dirty.nextSetBit(i + 1)
        }
        dirty.clear()
    }

    fun readDelta(buf: FriendlyByteBuf) {
        val count = buf.readVarInt()
        check(count == fields.size) {
            "Managed field count mismatch: received $count, expected ${fields.size}"
        }
        val changed = BitSet.valueOf(buf.readByteArray((fields.size + 7) / 8))
        var rerender = false
        var i = changed.nextSetBit(0)
        while (i >= 0) {
            val field = fields[i]
            check(field.synced) { "Received update for non-synced field ${field.name}" }
            field.readValue(buf)
            rerender = rerender || field.rerender
            i = changed.nextSetBit(i + 1)
        }
        if (rerender) onRerender()
    }
}

class ManagedField<T>
internal constructor(
    private val storage: ManagedStorage,
    val index: Int,
    val name: String,
    private var value: T,
    private val spec: ManagedSpec<T>,
) : ReadWriteProperty<Any?, T> {
    val adapter
        get() = spec.adapter

    val synced
        get() = spec.synced

    val persistKey
        get() = spec.persistKey

    val rerender
        get() = spec.rerender

    val dropSaved
        get() = spec.dropSaved

    override fun getValue(thisRef: Any?, property: KProperty<*>): T = value

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        if (spec.adapter.equals(this.value, value)) return
        this.value = value
        storage.mark(this)
    }

    private var deltaBase: T? = null

    internal fun writeValue(buf: FriendlyByteBuf) {
        val delta = spec.adapter.delta
        if (delta == null) spec.adapter.netCodec.write(buf, value)
        else deltaBase = delta.write(buf, deltaBase, value)
    }

    internal fun resetDeltaBase() {
        deltaBase = null
    }

    internal fun saveTo(tag: CompoundTag, key: String) {
        spec.adapter.codec
            .encodeStart(NbtOps.INSTANCE, value)
            .resultOrPartial {
                LOGGER.error("Failed to save managed property {} as {}: {}", name, key, it)
            }
            .ifPresent { tag.put(key, it) }
    }

    internal fun loadFrom(tag: CompoundTag, key: String, notify: Boolean) {
        spec.adapter.codec
            .parse(NbtOps.INSTANCE, tag.get(key))
            .get()
            .ifLeft { if (notify) update(it) else value = it }
            .ifRight {
                LOGGER.error(
                    "Failed to load managed property {} from {}: {}",
                    name,
                    key,
                    it.message(),
                )
            }
    }

    internal fun readValue(buf: FriendlyByteBuf) {
        val delta = spec.adapter.delta
        update(if (delta == null) spec.adapter.netCodec.read(buf) else delta.read(buf, value))
    }

    private fun update(new: T) {
        val old = value
        value = new
        spec.clientListeners.forEach { it(old, new) }
    }
}
