package com.example

import android.content.Context
import com.example.core.security.AndroidKeystoreCipher
import com.example.core.security.CredentialCipher
import com.example.data.local.ArminVpnDatabase
import com.example.data.preferences.SettingsDataStore
import com.example.data.remote.SubscriptionApiClient
import com.example.data.repository.ServerRepository
import com.example.vpn.engine.ProtocolEngineRegistry
import com.example.vpn.probe.RealLatencyProbe

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val credentialCipher: CredentialCipher = AndroidKeystoreCipher()
    val database: ArminVpnDatabase = ArminVpnDatabase.create(appContext)
    val settingsDataStore: SettingsDataStore = SettingsDataStore(appContext)
    val subscriptionApiClient: SubscriptionApiClient = SubscriptionApiClient()
    val latencyProbe: RealLatencyProbe = RealLatencyProbe()
    val engineRegistry: ProtocolEngineRegistry = ProtocolEngineRegistry()

    val serverRepository: ServerRepository = ServerRepository(
        dao = database.arminVpnDao(),
        cipher = credentialCipher,
        subscriptionApiClient = subscriptionApiClient,
        latencyProbe = latencyProbe
    )
}
