package com.tobyngn.sense.managed

import com.tobyngn.sense.adapter.TypeAdapter
import com.tobyngn.sense.adapter.TypeAdapters
import kotlin.reflect.KProperty

class ManagedSpec<T>(private val initial: T, val adapter: TypeAdapter<T>) {
    var synced = false
        private set

    var persistKey: String? = null
        private set

    var rerender = false
        private set

    var dropSaved = false
        private set

    internal val clientListeners = ArrayList<(T, T) -> Unit>()

    fun synced() = apply { synced = true }

    fun persisted(key: String = "") = apply { persistKey = key }

    fun onClientUpdate(listener: (old: T, new: T) -> Unit) = apply { clientListeners += listener }

    fun rerender() = apply { rerender = true }

    fun dropSaved() = apply { dropSaved = true }

    operator fun provideDelegate(thisRef: ManagedHolder, property: KProperty<*>): ManagedField<T> {
        require(synced || persistKey != null) {
            "${property.name} must be synced(), persisted(), or both"
        }
        if (persistKey == "") persistKey = property.name
        val storage = thisRef.managedStorage
        return storage.register(
            ManagedField(storage, storage.nextIndex(), property.name, initial, this),
        )
    }
}

fun <T> managed(initial: T, adapter: TypeAdapter<T>) = ManagedSpec(initial, adapter)

inline fun <reified T> managed(initial: T) = ManagedSpec(initial, TypeAdapters.of<T>())
