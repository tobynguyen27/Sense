package com.tobyngn.sense.network

import com.mojang.serialization.Codec
import net.minecraft.network.FriendlyByteBuf

interface NetCodec<T> {
    fun write(buf: FriendlyByteBuf, value: T)

    fun read(buf: FriendlyByteBuf): T

    companion object {
        inline fun <T> of(
            crossinline write: (FriendlyByteBuf, T) -> Unit,
            crossinline read: (FriendlyByteBuf) -> T,
        ): NetCodec<T> =
            object : NetCodec<T> {
                override fun write(buf: FriendlyByteBuf, value: T) = write(buf, value)

                override fun read(buf: FriendlyByteBuf): T = read(buf)
            }
    }
}

inline fun <A, B> NetCodec<A>.xmap(
    crossinline to: (A) -> B,
    crossinline from: (B) -> A,
): NetCodec<B> = NetCodec.of({ buf, v -> write(buf, from(v)) }) { to(read(it)) }

fun <T : Any> NetCodec<T>.nullable(): NetCodec<T?> =
    NetCodec.of(
        { buf, v ->
            buf.writeBoolean(v != null)
            if (v != null) write(buf, v)
        },
    ) {
        if (it.readBoolean()) read(it) else null
    }

fun <T> NetCodec<T>.list(): NetCodec<List<T>> =
    NetCodec.of({ buf, v -> buf.writeCollection(v) { b, e -> write(b, e) } }) { buf ->
        buf.readCollection({ ArrayList<T>(minOf(it, buf.readableBytes())) }) { read(it) }
    }

fun <T> NetCodec<T>.set(): NetCodec<Set<T>> =
    NetCodec.of({ buf, v -> buf.writeCollection(v) { b, e -> write(b, e) } }) { buf ->
        buf.readCollection({ LinkedHashSet<T>(minOf(it, buf.readableBytes())) }) { read(it) }
    }

fun <K, V> mapCodec(key: NetCodec<K>, value: NetCodec<V>): NetCodec<Map<K, V>> =
    NetCodec.of(
        { buf, v ->
            buf.writeMap(v, { b, k -> key.write(b, k) }, { b, e -> value.write(b, e) })
        },
    ) { buf ->
        buf.readMap(
            { LinkedHashMap<K, V>(minOf(it, buf.readableBytes())) },
            { key.read(it) },
            { value.read(it) },
        )
    }

fun <T> Codec<T>.toNetCodec(): NetCodec<T> =
    NetCodec.of({ buf, v -> buf.writeWithCodec(this, v) }) { it.readWithCodec(this) }
