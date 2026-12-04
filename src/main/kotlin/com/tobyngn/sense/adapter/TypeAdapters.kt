package com.tobyngn.sense.adapter

import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.codecs.RecordCodecBuilder
import com.tobyngn.sense.network.NetCodec
import com.tobyngn.sense.network.NetCodecs
import java.util.UUID
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant
import net.fabricmc.fabric.api.transfer.v1.storage.base.ResourceAmount
import net.minecraft.core.BlockPos
import net.minecraft.core.Registry
import net.minecraft.core.SerializableUUID
import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack

object TypeAdapters {
    val BOOL = TypeAdapter(Codec.BOOL, NetCodecs.BOOL)
    val INT = TypeAdapter(Codec.INT, NetCodecs.INT)
    val LONG = TypeAdapter(Codec.LONG, NetCodecs.LONG)
    val FLOAT = TypeAdapter(Codec.FLOAT, NetCodecs.FLOAT)
    val DOUBLE = TypeAdapter(Codec.DOUBLE, NetCodecs.DOUBLE)
    val STRING = TypeAdapter(Codec.STRING, NetCodecs.STRING)
    val UUID = TypeAdapter(SerializableUUID.CODEC, NetCodecs.UUID)
    val BLOCK_POS = TypeAdapter(BlockPos.CODEC, NetCodecs.BLOCK_POS)
    val RESOURCE_LOCATION = TypeAdapter(ResourceLocation.CODEC, NetCodecs.RESOURCE_LOCATION)
    val ITEM_STACK =
        TypeAdapter(
            CompoundTag.CODEC.xmap(ItemStack::of) { it.save(CompoundTag()) },
            NetCodecs.ITEM_STACK,
            ItemStack::matches,
            ItemStack::copy,
        )
    val NBT = TypeAdapter(CompoundTag.CODEC, NetCodecs.NBT, copy = CompoundTag::copy)
    val FLUID_VARIANT =
        TypeAdapter(
            CompoundTag.CODEC.xmap(FluidVariant::fromNbt) { it.toNbt() },
            NetCodec.of<FluidVariant>({ b, v -> v.toPacket(b) }) { FluidVariant.fromPacket(it) },
        )
    val FLUID =
        TypeAdapter<ResourceAmount<FluidVariant>>(
            RecordCodecBuilder.create { i ->
                i.group(
                        FLUID_VARIANT.codec.fieldOf("variant").forGetter { it.resource() },
                        Codec.LONG.fieldOf("amount").forGetter { it.amount() },
                    )
                    .apply(i, ::ResourceAmount)
            },
            NetCodec.of(
                { b, v ->
                    v.resource().toPacket(b)
                    b.writeVarLong(v.amount())
                },
            ) {
                ResourceAmount(FluidVariant.fromPacket(it), it.readVarLong())
            },
        )

    inline fun <reified E : Enum<E>> enum(): TypeAdapter<E> =
        TypeAdapter(
            Codec.STRING.comapFlatMap(
                { name ->
                    enumValues<E>().firstOrNull { it.name == name }?.let { DataResult.success(it) }
                        ?: DataResult.error("Unknown ${E::class.simpleName} constant $name")
                },
                { it.name },
            ),
            NetCodecs.enum(),
        )

    fun <T> registry(reg: Registry<T>): TypeAdapter<T> =
        TypeAdapter(reg.byNameCodec(), NetCodecs.registry(reg))

    @Suppress("UNCHECKED_CAST")
    inline fun <reified T> of(): TypeAdapter<T> =
        when (T::class) {
            Boolean::class -> BOOL
            Int::class -> INT
            Long::class -> LONG
            Float::class -> FLOAT
            Double::class -> DOUBLE
            String::class -> STRING
            UUID::class -> UUID
            BlockPos::class -> BLOCK_POS
            ResourceLocation::class -> RESOURCE_LOCATION
            ItemStack::class -> ITEM_STACK
            CompoundTag::class -> NBT
            else ->
                throw IllegalArgumentException(
                    "No built-in adapter for ${T::class}; pass one explicitly",
                )
        }
            as TypeAdapter<T>
}
