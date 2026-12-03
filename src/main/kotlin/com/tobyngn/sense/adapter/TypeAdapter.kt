package com.tobyngn.sense.adapter

import com.mojang.serialization.Codec
import com.tobyngn.sense.network.NetCodec
import com.tobyngn.sense.network.list
import com.tobyngn.sense.network.mapCodec
import com.tobyngn.sense.network.nullable
import com.tobyngn.sense.network.set
import java.util.Optional

class TypeAdapter<T>(
    val codec: Codec<T>,
    val netCodec: NetCodec<T>,
    val equals: (T, T) -> Boolean = { a, b -> a == b },
    val copy: (T) -> T = { it },
    val delta: DeltaCodec<T>? = null,
) {
    fun list(): TypeAdapter<List<T>> =
        TypeAdapter(
            codec.listOf(),
            netCodec.list(),
            { a, b -> a.size == b.size && a.indices.all { equals(a[it], b[it]) } },
            { l -> l.map(copy) },
            ListDeltaCodec(this),
        )

    fun set(): TypeAdapter<Set<T>> =
        TypeAdapter(
            codec.listOf().xmap({ LinkedHashSet(it) as Set<T> }, { it.toList() }),
            netCodec.set(),
            copy = { s -> s.mapTo(LinkedHashSet(), copy) },
            delta = SetDeltaCodec(this),
        )

    companion object {
        fun <K, V> map(key: TypeAdapter<K>, value: TypeAdapter<V>): TypeAdapter<Map<K, V>> =
            TypeAdapter(
                Codec.pair(key.codec.fieldOf("k").codec(), value.codec.fieldOf("v").codec())
                    .listOf()
                    .xmap(
                        { pairs ->
                            pairs.associateTo(LinkedHashMap()) { it.first to it.second }
                                as Map<K, V>
                        },
                        { m -> m.map { com.mojang.datafixers.util.Pair(it.key, it.value) } },
                    ),
                mapCodec(key.netCodec, value.netCodec),
                { a, b ->
                    a.size == b.size &&
                        a.all { (k, v) -> b.containsKey(k) && value.equals(v, b.getValue(k)) }
                },
                { m ->
                    m.entries.associateTo(LinkedHashMap()) {
                        key.copy(it.key) to value.copy(it.value)
                    }
                },
                MapDeltaCodec(key, value),
            )
    }
}

fun <T : Any> TypeAdapter<T>.nullable(): TypeAdapter<T?> =
    TypeAdapter(
        codec.optionalFieldOf("v").codec().xmap({ it.orElse(null) }, { Optional.ofNullable(it) }),
        netCodec.nullable(),
        { a, b -> if (a == null || b == null) a === b else equals(a, b) },
        { it?.let(copy) },
    )
