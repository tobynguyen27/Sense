package com.tobyngn.sense.energy

import com.tobyngn.sense.managed.ManagedField
import com.tobyngn.sense.managed.ManagedHolder
import com.tobyngn.sense.managed.ManagedSpec
import kotlin.properties.ReadOnlyProperty
import kotlin.reflect.KProperty
import net.fabricmc.fabric.api.transfer.v1.storage.StoragePreconditions
import net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext
import net.fabricmc.fabric.api.transfer.v1.transaction.base.SnapshotParticipant
import team.reborn.energy.api.EnergyStorage

class ManagedEnergyStorage
internal constructor(
    private val field: ManagedField<Long>,
    private val property: KProperty<*>,
    private val capacity: Long,
    val maxInsert: Long,
    val maxExtract: Long,
) : SnapshotParticipant<Long>(), EnergyStorage {

    override fun getAmount(): Long = field.getValue(null, property)

    fun setAmount(value: Long) {
        field.setValue(null, property, value.coerceIn(0, capacity))
    }

    override fun getCapacity(): Long = capacity

    override fun supportsInsertion() = maxInsert > 0

    override fun supportsExtraction() = maxExtract > 0

    override fun insert(maxAmount: Long, transaction: TransactionContext): Long {
        StoragePreconditions.notNegative(maxAmount)
        val inserted = minOf(maxInsert, maxAmount, capacity - amount)
        if (inserted > 0) {
            updateSnapshots(transaction)
            setAmount(amount + inserted)
        }
        return inserted
    }

    override fun extract(maxAmount: Long, transaction: TransactionContext): Long {
        StoragePreconditions.notNegative(maxAmount)
        val extracted = minOf(maxExtract, maxAmount, amount)
        if (extracted > 0) {
            updateSnapshots(transaction)
            setAmount(amount - extracted)
        }
        return extracted
    }

    override fun createSnapshot(): Long = amount

    override fun readSnapshot(snapshot: Long) = setAmount(snapshot)
}

class ManagedEnergySpec
internal constructor(
    private val spec: ManagedSpec<Long>,
    private val capacity: Long,
    private val maxInsert: Long,
    private val maxExtract: Long,
) {
    operator fun provideDelegate(
        thisRef: ManagedHolder,
        property: KProperty<*>,
    ): ReadOnlyProperty<Any?, ManagedEnergyStorage> {
        val storage =
            ManagedEnergyStorage(
                spec.provideDelegate(thisRef, property),
                property,
                capacity,
                maxInsert,
                maxExtract,
            )
        return ReadOnlyProperty { _, _ -> storage }
    }
}

fun ManagedSpec<Long>.energyStorage(capacity: Long, maxInsert: Long, maxExtract: Long = maxInsert) =
    ManagedEnergySpec(this, capacity, maxInsert, maxExtract)
