package com.tobyngn.sense.network

import com.mojang.logging.LogUtils
import com.tobyngn.sense.Sense
import com.tobyngn.sense.managed.ClientRpc
import com.tobyngn.sense.managed.ManagedBlockEntity
import com.tobyngn.sense.managed.ServerRpc
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.Vec3

object ManagedRpcNetwork {
    val TO_SERVER = Sense.id("rpc_server")
    val TO_CLIENT = Sense.id("rpc_client")
    const val MAX_DISTANCE_SQR = 64.0
    private val LOGGER = LogUtils.getLogger()

    fun init() {
        ServerPlayNetworking.registerGlobalReceiver(TO_SERVER) { server, player, _, buf, _ ->
            val data = FriendlyByteBuf(buf.copy())
            server.execute {
                try {
                    receive(player, data)
                } finally {
                    data.release()
                }
            }
        }
    }

    fun initClient() {
        ClientPlayNetworking.registerGlobalReceiver(TO_CLIENT) { client, _, buf, _ ->
            val data = FriendlyByteBuf(buf.copy())
            client.execute {
                try {
                    val pos = data.readBlockPos()
                    val be =
                        client.level?.getBlockEntity(pos) as? ManagedBlockEntity ?: return@execute
                    val rpc =
                        be.rpcs.getOrNull(data.readVarInt()) as? ClientRpc<*>
                            ?: error("No client RPC with that index on ${be.type}")
                    rpc.call(data)
                } catch (e: Exception) {
                    LOGGER.error("Failed to handle client RPC", e)
                } finally {
                    data.release()
                }
            }
        }
    }

    fun receive(player: ServerPlayer, data: FriendlyByteBuf): Boolean {
        val pos = data.readBlockPos()
        val level = player.getLevel()
        if (!level.isLoaded(pos) || player.distanceToSqr(Vec3.atCenterOf(pos)) > MAX_DISTANCE_SQR)
            return false
        val be = level.getBlockEntity(pos) as? ManagedBlockEntity ?: return false
        val index = data.readVarInt()
        val rpc = be.rpcs.getOrNull(index) as? ServerRpc<*>
        if (rpc == null) {
            LOGGER.warn(
                "{} called missing server RPC {} on {}",
                player.gameProfile.name,
                index,
                be.type,
            )
            return false
        }
        try {
            rpc.call(player, data)
        } catch (e: Exception) {
            LOGGER.warn(
                "{} sent an invalid call to RPC {}: {}",
                player.gameProfile.name,
                rpc.name,
                e.toString(),
            )
            return false
        }
        return true
    }

    private fun <A> ServerRpc<A>.call(player: ServerPlayer, data: FriendlyByteBuf) {
        val arg = decode(data)
        check(data.readableBytes() == 0) { "trailing bytes" }
        invoke(player, arg)
    }

    private fun <A> ClientRpc<A>.call(data: FriendlyByteBuf) = invoke(decode(data))

    internal fun sendToServer(buf: FriendlyByteBuf) = ClientPlayNetworking.send(TO_SERVER, buf)

    internal fun sendToClients(players: Collection<ServerPlayer>, buf: FriendlyByteBuf) {
        val packet = ServerPlayNetworking.createS2CPacket(TO_CLIENT, buf)
        for (player in players) player.connection.send(packet)
    }
}
