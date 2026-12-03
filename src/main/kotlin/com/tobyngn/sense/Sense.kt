package com.tobyngn.sense

import com.tobyngn.sense.network.ManagedRpcNetwork
import com.tobyngn.sense.network.ManagedSync
import net.fabricmc.api.ModInitializer
import net.minecraft.resources.ResourceLocation
import org.slf4j.LoggerFactory

object Sense : ModInitializer {
    const val MOD_ID: String = "sense"

    private val LOGGER = LoggerFactory.getLogger(MOD_ID)

    override fun onInitialize() {
        ManagedSync.init()
        ManagedRpcNetwork.init()
    }

    fun id(path: String): ResourceLocation = ResourceLocation(MOD_ID, path)
}
