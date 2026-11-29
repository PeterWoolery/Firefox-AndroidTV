package org.firefoxandroidtv.browser

import android.app.Application
import mozilla.components.browser.engine.gecko.GeckoEngine
import mozilla.components.browser.engine.gecko.fetch.GeckoViewFetchClient
import mozilla.components.browser.state.engine.EngineMiddleware
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.DefaultSettings
import mozilla.components.feature.addons.AddonManager
import mozilla.components.feature.addons.amo.AMOAddonsProvider
import mozilla.components.feature.addons.update.DefaultAddonUpdater
import mozilla.components.feature.addons.update.GlobalAddonDependencyProvider
import mozilla.components.feature.session.SessionUseCases
import mozilla.components.feature.tabs.TabsUseCases
import mozilla.components.support.webextensions.WebExtensionSupport
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

class FirefoxTvApp : Application() {

    lateinit var geckoRuntime: GeckoRuntime
        private set
    lateinit var engine: GeckoEngine
        private set
    lateinit var store: BrowserStore
        private set
    lateinit var sessionUseCases: SessionUseCases
        private set
    lateinit var tabsUseCases: TabsUseCases
        private set
    lateinit var addonManager: AddonManager
        private set
    lateinit var addonUpdater: DefaultAddonUpdater
        private set

    override fun onCreate() {
        super.onCreate()

        val runtimeSettings = GeckoRuntimeSettings.Builder()
            .extensionsWebAPIEnabled(true)
            .extensionsProcessEnabled(true)
            .consoleOutput(BuildConfig.DEBUG)
            .debugLogging(BuildConfig.DEBUG)
            .build()

        geckoRuntime = GeckoRuntime.create(this, runtimeSettings)

        val defaultSettings = DefaultSettings(
            javascriptEnabled = true,
            domStorageEnabled = true,
            webFontsEnabled = true,
            mediaPlaybackRequiresUserGesture = false,
            remoteDebuggingEnabled = BuildConfig.DEBUG,
            supportMultipleWindows = true,
            allowFileAccess = true,
            allowContentAccess = true,
        )

        engine = GeckoEngine(
            context = this,
            defaultSettings = defaultSettings,
            runtime = geckoRuntime,
        )

        store = BrowserStore(
            middleware = EngineMiddleware.create(engine),
        )

        sessionUseCases = SessionUseCases(store)
        tabsUseCases = TabsUseCases(store)

        WebExtensionSupport.initialize(
            runtime = engine,
            store = store,
            openPopupInTab = true,
            onNewTabOverride = { _, engineSession, url, _, _ ->
                tabsUseCases.addTab(
                    url = url,
                    selectTab = true,
                    engineSession = engineSession,
                )
            },
            onCloseTabOverride = { _, sessionId ->
                tabsUseCases.removeTab(sessionId)
            },
            onSelectTabOverride = { _, sessionId ->
                tabsUseCases.selectTab(sessionId)
            },
        )

        val fetchClient = GeckoViewFetchClient(this, geckoRuntime)
        val addonsProvider = AMOAddonsProvider(
            context = this,
            client = fetchClient,
            maxCacheAgeInMinutes = 60,
        )
        addonUpdater = DefaultAddonUpdater(
            applicationContext = this,
            store = store,
        )
        addonManager = AddonManager(
            store = store,
            runtime = engine,
            addonsProvider = addonsProvider,
            addonUpdater = addonUpdater,
        )
        GlobalAddonDependencyProvider.initialize(addonManager, addonUpdater)
    }
}
