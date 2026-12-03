package com.tobyngn.sense.network

import com.mojang.logging.LogUtils
import com.tobyngn.sense.Sense
import com.tobyngn.sense.managed.ManagedBlockEntity
import io.netty.buffer.Unpooled
import java.util.WeakHashMap
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.networking.v1.PlayerLookup
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.core.BlockPos
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.protocol.Packet
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.ChunkPos

object ManagedSync {
    val PACKET_ID = Sense.id("sync")
    private const val MAX_PAYLOAD_BYTES = 512 * 1024
    private val LOGGER = LogUtils.getLogger()
    private val pending = WeakHashMap<ServerLevel, LinkedHashSet<ManagedBlockEntity>>()

    fun enqueue(level: ServerLevel, be: ManagedBlockEntity) {
        pending.getOrPut(level, ::LinkedHashSet) += be
    }

    fun init() {
        ServerTickEvents.END_WORLD_TICK.register(::flush)
    }

    fun flush(level: ServerLevel) {
        val queue = pending.remove(level) ?: return
        val byChunk =
            queue
                .filter { !it.isRemoved && it.level === level && it.managedStorage.isSyncDirty }
                .groupBy { ChunkPos(it.blockPos) }
        for ((chunk, entities) in byChunk) {
            val players = PlayerLookup.tracking(level, chunk)
            if (players.isEmpty()) {
                entities.forEach { it.managedStorage.clearSyncDirty() }
                continue
            }
            for (packet in encodeChunk(chunk, entities)) {
                for (player in players) player.connection.send(packet)
            }
        }
    }

    fun encodeChunk(chunk: ChunkPos, entities: List<ManagedBlockEntity>): List<Packet<*>> {
        val packets = ArrayList<Packet<*>>(1)
        var start = 0
        while (start < entities.size) {
            val buf = FriendlyByteBuf(Unpooled.buffer())
            buf.writeVarInt(chunk.x)
            buf.writeVarInt(chunk.z)
            val countIndex = buf.writerIndex()
            buf.writeShort(0)
            var count = 0
            val entry = FriendlyByteBuf(Unpooled.buffer())
            while (
                start < entities.size &&
                    count < 0xFFFF &&
                    (count == 0 || buf.readableBytes() < MAX_PAYLOAD_BYTES)
            ) {
                val be = entities[start++]
                entry.clear()
                be.managedStorage.writeDelta(entry)
                buf.writeByte((be.blockPos.x and 15) shl 4 or (be.blockPos.z and 15))
                buf.writeShort(be.blockPos.y)
                buf.writeVarInt(entry.readableBytes())
                buf.writeBytes(entry)
                count++
            }
            entry.release()
            buf.setShort(countIndex, count)
            packets += ServerPlayNetworking.createS2CPacket(PACKET_ID, buf)
        }
        return packets
    }

    fun initClient() {
        ClientPlayNetworking.registerGlobalReceiver(PACKET_ID) { client, _, buf, _ ->
            val data = FriendlyByteBuf(buf.copy())
            client.execute {
                try {
                    decodeChunk(data) { client.level?.getBlockEntity(it) as? ManagedBlockEntity }
                } catch (e: Exception) {
                    LOGGER.error("Malformed managed sync packet", e)
                } finally {
                    data.release()
                }
            }
        }
    }

    fun decodeChunk(data: FriendlyByteBuf, find: (BlockPos) -> ManagedBlockEntity?) {
        val chunkX = data.readVarInt()
        val chunkZ = data.readVarInt()
        repeat(data.readUnsignedShort()) {
            val xz = data.readUnsignedByte().toInt()
            val pos =
                BlockPos(
                    (chunkX shl 4) + (xz shr 4),
                    data.readShort().toInt(),
                    (chunkZ shl 4) + (xz and 15),
                )
            val entry = FriendlyByteBuf(data.readSlice(data.readVarInt()))
            try {
                find(pos)?.managedStorage?.readDelta(entry)
            } catch (e: Exception) {
                LOGGER.error("Failed to apply managed sync at {}", pos, e)
            }
        }
    }
}
