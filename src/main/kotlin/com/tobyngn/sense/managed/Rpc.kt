package com.tobyngn.sense.managed

import com.mojang.serialization.Codec
import com.tobyngn.sense.adapter.TypeAdapter
import com.tobyngn.sense.adapter.TypeAdapters
import com.tobyngn.sense.network.ManagedRpcNetwork
import com.tobyngn.sense.network.NetCodec
import io.netty.buffer.Unpooled
import kotlin.properties.ReadOnlyProperty
import kotlin.reflect.KProperty
import net.fabricmc.fabric.api.networking.v1.PlayerLookup
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.server.level.ServerPlayer

sealed class Rpc<A>(
    protected val owner: ManagedBlockEntity,
    val index: Int,
    val name: String,
    protected val adapter: TypeAdapter<A>,
) {
    protected fun encode(arg: A): FriendlyByteBuf {
        val buf = FriendlyByteBuf(Unpooled.buffer())
        buf.writeBlockPos(owner.blockPos)
        buf.writeVarInt(index)
        adapter.netCodec.write(buf, arg)
        return buf
    }

    internal fun decode(buf: FriendlyByteBuf): A = adapter.netCodec.read(buf)
}

class ServerRpc<A>
internal constructor(
    owner: ManagedBlockEntity,
    index: Int,
    name: String,
    adapter: TypeAdapter<A>,
    private val handler: (ServerPlayer, A) -> Unit,
) : Rpc<A>(owner, index, name, adapter) {
    fun toServer(arg: A) {
        check(owner.level?.isClientSide == true) {
            "ServerRpc $name must be called from the client"
        }
        ManagedRpcNetwork.sendToServer(encode(arg))
    }

    internal fun invoke(player: ServerPlayer, arg: A) = handler(player, arg)
}

class ClientRpc<A>
internal constructor(
    owner: ManagedBlockEntity,
    index: Int,
    name: String,
    adapter: TypeAdapter<A>,
    private val handler: (A) -> Unit,
) : Rpc<A>(owner, index, name, adapter) {
    fun toPlayer(player: ServerPlayer, arg: A) {
        checkServer()
        ManagedRpcNetwork.sendToClients(listOf(player), encode(arg))
    }

    fun toTracking(arg: A) {
        checkServer()
        ManagedRpcNetwork.sendToClients(PlayerLookup.tracking(owner), encode(arg))
    }

    private fun checkServer() =
        check(owner.level?.isClientSide == false) {
            "ClientRpc $name must be called from the server"
        }

    internal fun invoke(arg: A) = handler(arg)
}

class RpcSpec<A, R : Rpc<A>>
internal constructor(
    private val create: (ManagedBlockEntity, Int, String) -> R,
) {
    operator fun provideDelegate(
        thisRef: ManagedBlockEntity,
        property: KProperty<*>,
    ): ReadOnlyProperty<Any?, R> {
        val rpc = create(thisRef, thisRef.rpcs.size, property.name)
        thisRef.rpcs += rpc
        return ReadOnlyProperty { _, _ -> rpc }
    }
}

private val UNIT = TypeAdapter(Codec.unit(Unit), NetCodec.of<Unit>({ _, _ -> }) {})

fun <A> serverRpc(adapter: TypeAdapter<A>, handler: (player: ServerPlayer, arg: A) -> Unit) =
    RpcSpec { owner, index, name ->
        ServerRpc(owner, index, name, adapter, handler)
    }

fun serverRpc(handler: (player: ServerPlayer) -> Unit) = RpcSpec { owner, index, name ->
    ServerRpc(owner, index, name, UNIT) { player, _: Unit -> handler(player) }
}

inline fun <reified A> serverRpc(noinline handler: (player: ServerPlayer, arg: A) -> Unit) =
    serverRpc(TypeAdapters.of<A>(), handler)

fun <A> clientRpc(adapter: TypeAdapter<A>, handler: (arg: A) -> Unit) =
    RpcSpec { owner, index, name ->
        ClientRpc(owner, index, name, adapter, handler)
    }

inline fun <reified A> clientRpc(noinline handler: (arg: A) -> Unit) =
    clientRpc(TypeAdapters.of<A>(), handler)
