package com.tobyngn.sense.managed

import com.tobyngn.sense.network.ManagedSync
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState

abstract class ManagedBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) :
    BlockEntity(type, pos, state), ManagedHolder {

    internal val rpcs = ArrayList<Rpc<*>>()

    override val managedStorage =
        ManagedStorage(
            onPersistedChange = ::setChanged,
            onSyncDirty = ::enqueueSync,
            onRerender = ::rerender,
        )

    override fun saveAdditional(tag: CompoundTag) {
        super.saveAdditional(tag)
        managedStorage.save(tag)
    }

    override fun load(tag: CompoundTag) {
        super.load(tag)
        if (tag.contains(SYNC_KEY)) managedStorage.loadSync(tag.getCompound(SYNC_KEY))
        else managedStorage.load(tag)
    }

    override fun getUpdateTag(): CompoundTag =
        CompoundTag().apply {
            put(SYNC_KEY, CompoundTag().also(managedStorage::saveSync))
        }

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> =
        ClientboundBlockEntityDataPacket.create(this)

    override fun setLevel(level: Level) {
        super.setLevel(level)
        if (managedStorage.isSyncDirty) enqueueSync()
    }

    fun forceSync() = managedStorage.markAllSyncDirty()

    fun saveDropData(stack: ItemStack): ItemStack {
        val tag = CompoundTag()
        managedStorage.save(tag, forDrop = true)
        if (!tag.isEmpty) BlockItem.setBlockEntityData(stack, type, tag)
        return stack
    }

    fun createDropStack(): ItemStack = saveDropData(ItemStack(blockState.block))

    private fun enqueueSync() {
        (level as? ServerLevel)?.let { ManagedSync.enqueue(it, this) }
    }

    private fun rerender() {
        level
            ?.takeIf { it.isClientSide }
            ?.sendBlockUpdated(blockPos, blockState, blockState, Block.UPDATE_IMMEDIATE)
    }

    companion object {
        const val SYNC_KEY = "sense:sync"
    }
}
