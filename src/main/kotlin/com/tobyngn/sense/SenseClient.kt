package com.tobyngn.sense

import com.tobyngn.sense.network.ManagedRpcNetwork
import com.tobyngn.sense.network.ManagedSync
import net.fabricmc.api.ClientModInitializer

object SenseClient : ClientModInitializer {
    override fun onInitializeClient() {
        ManagedSync.initClient()
        ManagedRpcNetwork.initClient()
    }
}
