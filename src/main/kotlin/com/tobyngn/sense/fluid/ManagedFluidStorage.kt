package com.tobyngn.sense.fluid

import com.tobyngn.sense.adapter.TypeAdapters
import com.tobyngn.sense.managed.ManagedField
import com.tobyngn.sense.managed.ManagedHolder
import com.tobyngn.sense.managed.ManagedSpec
import com.tobyngn.sense.managed.managed
import kotlin.properties.ReadOnlyProperty
import kotlin.reflect.KProperty
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant
import net.fabricmc.fabric.api.transfer.v1.storage.StoragePreconditions
import net.fabricmc.fabric.api.transfer.v1.storage.base.ResourceAmount
import net.fabricmc.fabric.api.transfer.v1.storage.base.SingleSlotStorage
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext
import net.fabricmc.fabric.api.transfer.v1.transaction.base.SnapshotParticipant

class ManagedFluidStorage
internal constructor(
    private val managedField: ManagedField<ResourceAmount<FluidVariant>>,
    private val property: KProperty<*>,
    private val capacity: Long,
    private val filter: (FluidVariant) -> Boolean,
) : SnapshotParticipant<ResourceAmount<FluidVariant>>(), SingleSlotStorage<FluidVariant> {

    private var contents: ResourceAmount<FluidVariant>
        get() = managedField.getValue(null, property)
        set(value) = managedField.setValue(null, property, value)

    val variant: FluidVariant
        get() = contents.resource()

    override fun getResource(): FluidVariant = contents.resource()

    override fun getAmount(): Long = contents.amount()

    override fun getCapacity(): Long = capacity

    override fun isResourceBlank() = contents.resource().isBlank

    fun set(variant: FluidVariant, amount: Long) {
        val clamped = if (variant.isBlank) 0 else amount.coerceIn(0, capacity)
        contents = ResourceAmount(if (clamped == 0L) FluidVariant.blank() else variant, clamped)
    }

    override fun insert(
        resource: FluidVariant,
        maxAmount: Long,
        transaction: TransactionContext,
    ): Long {
        StoragePreconditions.notBlankNotNegative(resource, maxAmount)
        if (!(isResourceBlank || resource == variant) || !filter(resource)) return 0
        val inserted = minOf(maxAmount, capacity - amount)
        if (inserted > 0) {
            updateSnapshots(transaction)
            set(resource, amount + inserted)
        }
        return inserted
    }

    override fun extract(
        resource: FluidVariant,
        maxAmount: Long,
        transaction: TransactionContext,
    ): Long {
        StoragePreconditions.notBlankNotNegative(resource, maxAmount)
        if (resource != variant) return 0
        val extracted = minOf(maxAmount, amount)
        if (extracted > 0) {
            updateSnapshots(transaction)
            set(resource, amount - extracted)
        }
        return extracted
    }

    override fun createSnapshot(): ResourceAmount<FluidVariant> = contents

    override fun readSnapshot(snapshot: ResourceAmount<FluidVariant>) {
        contents = snapshot
    }
}

class ManagedFluidSpec
internal constructor(
    private val spec: ManagedSpec<ResourceAmount<FluidVariant>>,
    private val capacity: Long,
    private val filter: (FluidVariant) -> Boolean,
) {
    operator fun provideDelegate(
        thisRef: ManagedHolder,
        property: KProperty<*>,
    ): ReadOnlyProperty<Any?, ManagedFluidStorage> {
        val storage =
            ManagedFluidStorage(spec.provideDelegate(thisRef, property), property, capacity, filter)
        return ReadOnlyProperty { _, _ -> storage }
    }
}

fun managedFluid() = managed(ResourceAmount(FluidVariant.blank(), 0L), TypeAdapters.FLUID)

fun ManagedSpec<ResourceAmount<FluidVariant>>.fluidStorage(
    capacity: Long,
    filter: (FluidVariant) -> Boolean = { true },
) = ManagedFluidSpec(this, capacity, filter)
