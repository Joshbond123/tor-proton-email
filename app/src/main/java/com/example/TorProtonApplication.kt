package com.example

import android.app.Application
import com.example.network.TorFailClosedDnsResolver
import com.example.network.TorHttpClient
import com.example.proton.EncryptedProtonKeyChain
import com.example.proton.ProtonCoreEngine
import com.example.proton.ProtonMailRepository
import com.example.proton.TorChallengeNotifier
import com.example.proton.TorProtonDeviceInfoProvider
import com.example.proton.TorProtonIssueReporter
import com.example.tor.TorManager
import com.example.tor.TorSettingsStore

class TorProtonApplication : Application() {

    lateinit var settingsStore: TorSettingsStore
        private set

    lateinit var torManager: TorManager
        private set

    lateinit var torHttpClient: TorHttpClient
        private set

    lateinit var torDnsResolver: TorFailClosedDnsResolver
        private set

    lateinit var protonCoreEngine: ProtonCoreEngine
        private set

    lateinit var protonMailRepository: ProtonMailRepository
        private set

    override fun onCreate() {
        super.onCreate()
        settingsStore = TorSettingsStore(this)
        torManager = TorManager(this, settingsStore)
        torHttpClient = TorHttpClient(torManager)
        torDnsResolver = TorFailClosedDnsResolver(torManager)

        val keyChain = EncryptedProtonKeyChain(this)
        val deviceInfo = TorProtonDeviceInfoProvider(this)
        val issueReporter = TorProtonIssueReporter()
        val challengeNotifier = TorChallengeNotifier()

        protonCoreEngine = ProtonCoreEngine(
            context = this,
            torManager = torManager,
            dnsResolver = torDnsResolver,
            keyChain = keyChain,
            deviceInfoProvider = deviceInfo,
            issueReporter = issueReporter,
            challengeNotifier = challengeNotifier
        )

        protonMailRepository = ProtonMailRepository(
            context = this,
            coreEngine = protonCoreEngine,
            torManager = torManager,
            torHttpClient = torHttpClient
        )

        torManager.initialize()
        protonCoreEngine.start()
    }
}
