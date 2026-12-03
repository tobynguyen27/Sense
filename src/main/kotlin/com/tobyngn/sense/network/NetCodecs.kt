package com.tobyngn.sense.network

import net.minecraft.core.Registry
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.world.item.ItemStack

object NetCodecs {
    val BOOL = NetCodec.of(FriendlyByteBuf::writeBoolean) { it.readBoolean() }
    val INT =
        NetCodec.of(FriendlyByteBuf::writeVarInt) {
            it.readVarInt()
        } // small numbers take fewer bytes
    val LONG = NetCodec.of(FriendlyByteBuf::writeVarLong) { it.readVarLong() }
    val FLOAT = NetCodec.of(FriendlyByteBuf::writeFloat) { it.readFloat() }
    val DOUBLE = NetCodec.of(FriendlyByteBuf::writeDouble) { it.readDouble() }
    val STRING = NetCodec.of<String>({ b, v -> b.writeUtf(v) }) { it.readUtf() }
    val UUID = NetCodec.of(FriendlyByteBuf::writeUUID) { it.readUUID() }
    val BLOCK_POS = NetCodec.of(FriendlyByteBuf::writeBlockPos) { it.readBlockPos() }
    val RESOURCE_LOCATION =
        NetCodec.of(FriendlyByteBuf::writeResourceLocation) { it.readResourceLocation() }
    val ITEM_STACK = NetCodec.of<ItemStack>({ b, v -> b.writeItem(v) }) { it.readItem() }
    val NBT = NetCodec.of<CompoundTag>({ b, v -> b.writeNbt(v) }) { it.readNbt() ?: CompoundTag() }

    inline fun <reified E : Enum<E>> enum(): NetCodec<E> =
        NetCodec.of({ b, v -> b.writeEnum(v) }) { it.readEnum(E::class.java) }

    // Registry entries go over the network as numeric IDs (e.g. Registry.ITEM, Registry.BLOCK)
    fun <T> registry(reg: Registry<T>): NetCodec<T> =
        NetCodec.of({ b, v -> b.writeVarInt(reg.getId(v)) }) { buf ->
            val id = buf.readVarInt()
            reg.byId(id)
                ?: throw IllegalStateException("Unknown id $id in registry ${reg.key().location()}")
        }
}
