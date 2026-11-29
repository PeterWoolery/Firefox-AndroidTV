package org.firefoxandroidtv.browser

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mozilla.components.browser.state.action.WebExtensionAction
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.state.extension.WebExtensionPromptRequest
import mozilla.components.concept.engine.webextension.PermissionPromptResponse
import mozilla.components.feature.session.SessionFeature
import mozilla.components.lib.state.ext.flow
import org.firefoxandroidtv.browser.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var app: FirefoxTvApp
    private lateinit var sessionFeature: SessionFeature

    private var defaultDesktopMode = true
    private var cursorModeEnabled = true
    private var chromeHidden = false
    private val desktopInitializedTabIds = mutableSetOf<String>()
    private var activePromptRequest: WebExtensionPromptRequest? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as FirefoxTvApp
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.tvVersionBadge.text = "Gecko ${BuildConfig.FIREFOX_VERSION}"

        sessionFeature = SessionFeature(
            store = app.store,
            goBackUseCase = app.sessionUseCases.goBack,
            goForwardUseCase = app.sessionUseCases.goForward,
            engineView = binding.engineView,
        )

        setupToolbar()
        setupCursorOverlay()
        observeBrowserState()

        val initialUrl = extractIntentUrl(intent) ?: getString(R.string.home_url)
        if (app.store.state.tabs.isEmpty()) {
            openNewTab(initialUrl)
        } else if (extractIntentUrl(intent) != null) {
            openNewTab(initialUrl)
        }

        // Start focused on web viewport with cursor ready
        binding.webContainer.post { focusWebViewport() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        extractIntentUrl(intent)?.let { url ->
            openNewTab(url)
            focusWebViewport()
        }
    }

    override fun onStart() {
        super.onStart()
        sessionFeature.start()
    }

    override fun onStop() {
        super.onStop()
        sessionFeature.stop()
    }

    private fun extractIntentUrl(intent: Intent?): String? {
        if (intent?.action == Intent.ACTION_VIEW) {
            val data: Uri? = intent.data
            if (data != null && (data.scheme == "http" || data.scheme == "https")) {
                return data.toString()
            }
        }
        return null
    }

    private fun setupToolbar() {
        binding.btnBack.setOnClickListener {
            app.sessionUseCases.goBack()
        }
        binding.btnForward.setOnClickListener {
            app.sessionUseCases.goForward()
        }
        binding.btnReload.setOnClickListener {
            val loading = app.store.state.selectedTab?.content?.loading == true
            if (loading) app.sessionUseCases.stopLoading() else app.sessionUseCases.reload()
        }
        binding.btnHome.setOnClickListener {
            loadAddress(getString(R.string.home_url))
            focusWebViewport()
        }
        binding.btnNewTab.setOnClickListener {
            openNewTab(getString(R.string.home_url))
            binding.urlInput.requestFocus()
        }
        binding.btnCursorMode.setOnClickListener {
            cursorModeEnabled = !cursorModeEnabled
            binding.cursorOverlay.cursorEnabled = cursorModeEnabled
            updateModeButtons()
            Toast.makeText(
                this,
                if (cursorModeEnabled) "Virtual cursor enabled" else "Direct D-pad navigation enabled",
                Toast.LENGTH_SHORT,
            ).show()
        }
        binding.btnDesktopMode.setOnClickListener {
            val tab = app.store.state.selectedTab
            val targetDesktop = !(tab?.content?.desktopMode ?: defaultDesktopMode)
            defaultDesktopMode = targetDesktop
            if (tab != null) {
                app.sessionUseCases.requestDesktopSite(enable = targetDesktop, tabId = tab.id)
            }
            updateModeButtons(targetDesktop)
        }
        binding.btnAddons.setOnClickListener {
            showAddonsDialog()
        }
        binding.btnHideBar.setOnClickListener {
            setChromeHidden(true)
            focusWebViewport()
        }

        binding.urlInput.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                submitUrlInput()
                true
            } else {
                false
            }
        }

        binding.urlInput.setOnKeyListener { _, keyCode, event ->
            if ((keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) &&
                event.action == KeyEvent.ACTION_UP
            ) {
                submitUrlInput()
                true
            } else {
                false
            }
        }

        updateModeButtons()
    }

    private fun setupCursorOverlay() {
        binding.cursorOverlay.targetView = binding.engineView
        binding.cursorOverlay.cursorEnabled = cursorModeEnabled
        binding.cursorOverlay.onEscapeToToolbar = {
            focusToolbar()
        }

        val focusListener = View.OnFocusChangeListener { _, _ ->
            updateCursorActivation()
        }
        binding.webContainer.onFocusChangeListener = focusListener
        binding.engineView.onFocusChangeListener = focusListener
        binding.root.viewTreeObserver.addOnGlobalFocusChangeListener { _, _ ->
            updateCursorActivation()
        }
    }

    private fun updateCursorActivation() {
        val focused = currentFocus
        val inWeb = focused == null ||
            focused == binding.webContainer ||
            focused == binding.engineView ||
            isDescendantOf(focused, binding.webContainer)
        binding.cursorOverlay.cursorActive = inWeb && cursorModeEnabled && !binding.urlInput.hasFocus()
        binding.tvHintBanner.visibility = if (binding.cursorOverlay.cursorActive && chromeHidden) {
            View.VISIBLE
        } else {
            View.GONE
        }
    }

    private fun isDescendantOf(view: View?, ancestor: View): Boolean {
        var cur = view
        while (cur != null) {
            if (cur == ancestor) return true
            cur = cur.parent as? View
        }
        return false
    }

    private fun observeBrowserState() {
        lifecycleScope.launch {
            app.store.flow()
                .map { state -> Pair(state.tabs, state.selectedTabId) }
                .distinctUntilChanged()
                .collect { (tabs, selectedId) ->
                    renderTabStrip(tabs, selectedId)
                    // Ensure Desktop mode is applied by default to newly opened tabs
                    tabs.forEach { tab ->
                        if (defaultDesktopMode && desktopInitializedTabIds.add(tab.id) && !tab.content.desktopMode) {
                            app.sessionUseCases.requestDesktopSite(enable = true, tabId = tab.id)
                        }
                    }
                    desktopInitializedTabIds.retainAll(tabs.map { it.id }.toSet())
                }
        }

        lifecycleScope.launch {
            app.store.flow()
                .map { state -> state.selectedTab }
                .distinctUntilChanged()
                .collect { tab ->
                    updateToolbarForTab(tab)
                }
        }

        lifecycleScope.launch {
            app.store.flow()
                .map { state -> state.webExtensionPromptRequest }
                .distinctUntilChanged()
                .collect { request ->
                    if (request != null && request != activePromptRequest) {
                        activePromptRequest = request
                        handleWebExtensionPrompt(request)
                    } else if (request == null) {
                        activePromptRequest = null
                    }
                }
        }
    }

    private fun renderTabStrip(tabs: List<TabSessionState>, selectedTabId: String?) {
        val container = binding.tabsContainer
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)

        tabs.forEach { tab ->
            val itemView = inflater.inflate(R.layout.item_tab, container, false)
            val titleView = itemView.findViewById<TextView>(R.id.tabTitle)
            val closeView = itemView.findViewById<TextView>(R.id.tabClose)

            val label = tab.content.title.ifBlank {
                Uri.parse(tab.content.url).host ?: tab.content.url.ifBlank { "New Tab" }
            }
            titleView.text = label
            titleView.isSelected = tab.id == selectedTabId
            titleView.nextFocusDownId = R.id.urlInput
            closeView.nextFocusDownId = R.id.urlInput

            titleView.setOnClickListener {
                app.tabsUseCases.selectTab(tab.id)
                focusWebViewport()
            }
            closeView.setOnClickListener {
                if (tabs.size <= 1) {
                    app.tabsUseCases.addTab(getString(R.string.home_url), selectTab = true)
                }
                app.tabsUseCases.removeTab(tab.id)
            }

            container.addView(itemView)
        }
    }

    private fun updateToolbarForTab(tab: TabSessionState?) {
        if (tab == null) return
        val content = tab.content

        if (!binding.urlInput.hasFocus()) {
            val currentText = binding.urlInput.text?.toString() ?: ""
            if (currentText != content.url) {
                binding.urlInput.setText(content.url)
            }
        }

        binding.btnBack.alpha = if (content.canGoBack) 1.0f else 0.45f
        binding.btnForward.alpha = if (content.canGoForward) 1.0f else 0.45f
        binding.btnReload.text = if (content.loading) "✕" else "↻"

        if (content.loading) {
            binding.progressBar.visibility = View.VISIBLE
            binding.progressBar.progress = content.progress.coerceIn(5, 100)
        } else {
            binding.progressBar.visibility = View.INVISIBLE
        }

        updateModeButtons(content.desktopMode)
    }

    private fun updateModeButtons(desktopOn: Boolean = defaultDesktopMode) {
        binding.btnCursorMode.text = getString(
            if (cursorModeEnabled) R.string.btn_cursor_on else R.string.btn_cursor_off
        )
        binding.btnCursorMode.setTextColor(
            ContextCompat.getColor(
                this,
                if (cursorModeEnabled) R.color.tv_focus_ring else R.color.tv_text_secondary,
            )
        )
        binding.btnDesktopMode.text = getString(
            if (desktopOn) R.string.btn_desktop_on else R.string.btn_desktop_off
        )
        binding.btnDesktopMode.setTextColor(
            ContextCompat.getColor(
                this,
                if (desktopOn) R.color.tv_accent else R.color.tv_text_secondary,
            )
        )
    }

    private fun openNewTab(url: String) {
        val tabId = app.tabsUseCases.addTab(url = url, selectTab = true)
        if (defaultDesktopMode) {
            desktopInitializedTabIds.add(tabId)
            app.sessionUseCases.requestDesktopSite(enable = true, tabId = tabId)
        }
    }

    private fun submitUrlInput() {
        val raw = binding.urlInput.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) return
        hideKeyboard()
        loadAddress(raw)
        focusWebViewport()
    }

    private fun loadAddress(raw: String) {
        val url = normalizeUrlOrSearch(raw)
        if (app.store.state.selectedTab == null) {
            openNewTab(url)
        } else {
            app.sessionUseCases.loadUrl(url)
        }
    }

    private fun normalizeUrlOrSearch(input: String): String {
        if (input.startsWith("http://", ignoreCase = true) ||
            input.startsWith("https://", ignoreCase = true) ||
            input.startsWith("about:", ignoreCase = true)
        ) {
            return input
        }
        val looksLikeHost = !input.contains(" ") && input.contains(".")
        return if (looksLikeHost) {
            "https://$input"
        } else {
            "https://duckduckgo.com/?q=${Uri.encode(input)}"
        }
    }

    private fun showAddonsDialog() {
        val existing = supportFragmentManager.findFragmentByTag("addons")
        if (existing != null) return
        val dialog = AddonsDialogFragment()
        dialog.onOpenAmoRequested = {
            openNewTab(getString(R.string.amo_url))
            focusWebViewport()
        }
        dialog.show(supportFragmentManager, "addons")
    }

    private fun handleWebExtensionPrompt(request: WebExtensionPromptRequest) {
        when (request) {
            is WebExtensionPromptRequest.InstallationRequested -> {
                val name = request.name ?: request.url
                AlertDialog.Builder(this)
                    .setTitle("Install extension?")
                    .setMessage("Download and install $name from addons.mozilla.org?")
                    .setPositiveButton("Install") { _, _ ->
                        app.store.dispatch(WebExtensionAction.ConsumePromptRequestWebExtensionAction)
                        app.addonManager.installAddon(
                            url = request.url,
                            installationMethod = request.installationMethod,
                            onSuccess = {
                                runOnUiThread {
                                    Toast.makeText(this, "Extension installed", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onError = { err ->
                                runOnUiThread {
                                    Toast.makeText(this, "Install failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                            },
                        )
                    }
                    .setNegativeButton("Cancel") { _, _ ->
                        app.store.dispatch(WebExtensionAction.ConsumePromptRequestWebExtensionAction)
                    }
                    .setOnCancelListener {
                        app.store.dispatch(WebExtensionAction.ConsumePromptRequestWebExtensionAction)
                    }
                    .show()
            }
            is WebExtensionPromptRequest.AfterInstallation.Permissions.Required -> {
                val title = request.extension.getMetadata()?.name ?: request.extension.id
                val perms = (request.permissions + request.origins).joinToString("\n• ", prefix = "• ")
                val msg = if (request.permissions.isEmpty() && request.origins.isEmpty()) {
                    "Allow $title to be installed?"
                } else {
                    "Allow $title with permissions:\n$perms"
                }
                AlertDialog.Builder(this)
                    .setTitle("Add $title?")
                    .setMessage(msg)
                    .setPositiveButton("Allow") { _, _ ->
                        request.onConfirm(
                            PermissionPromptResponse(
                                isPermissionsGranted = true,
                                isPrivateModeGranted = false,
                                isTechnicalAndInteractionDataGranted = false,
                            )
                        )
                        app.store.dispatch(WebExtensionAction.ConsumePromptRequestWebExtensionAction)
                    }
                    .setNegativeButton("Cancel") { _, _ ->
                        request.onConfirm(
                            PermissionPromptResponse(
                                isPermissionsGranted = false,
                                isPrivateModeGranted = false,
                                isTechnicalAndInteractionDataGranted = false,
                            )
                        )
                        app.store.dispatch(WebExtensionAction.ConsumePromptRequestWebExtensionAction)
                    }
                    .setOnCancelListener {
                        request.onConfirm(
                            PermissionPromptResponse(
                                isPermissionsGranted = false,
                                isPrivateModeGranted = false,
                                isTechnicalAndInteractionDataGranted = false,
                            )
                        )
                        app.store.dispatch(WebExtensionAction.ConsumePromptRequestWebExtensionAction)
                    }
                    .show()
            }
            is WebExtensionPromptRequest.AfterInstallation.Permissions.Optional -> {
                val title = request.extension.getMetadata()?.name ?: request.extension.id
                val perms = (request.permissions + request.origins).joinToString("\n• ", prefix = "• ")
                AlertDialog.Builder(this)
                    .setTitle("Optional permissions for $title")
                    .setMessage(perms)
                    .setPositiveButton("Allow") { _, _ ->
                        request.onConfirm(true)
                        app.store.dispatch(WebExtensionAction.ConsumePromptRequestWebExtensionAction)
                    }
                    .setNegativeButton("Deny") { _, _ ->
                        request.onConfirm(false)
                        app.store.dispatch(WebExtensionAction.ConsumePromptRequestWebExtensionAction)
                    }
                    .setOnCancelListener {
                        request.onConfirm(false)
                        app.store.dispatch(WebExtensionAction.ConsumePromptRequestWebExtensionAction)
                    }
                    .show()
            }
            is WebExtensionPromptRequest.AfterInstallation.PostInstallation -> {
                val title = request.extension.getMetadata()?.name ?: request.extension.id
                Toast.makeText(this, "Installed $title", Toast.LENGTH_SHORT).show()
                app.store.dispatch(WebExtensionAction.ConsumePromptRequestWebExtensionAction)
            }
            is WebExtensionPromptRequest.BeforeInstallation.InstallationFailed -> {
                Toast.makeText(
                    this,
                    "Extension install failed: ${request.exception.message}",
                    Toast.LENGTH_LONG,
                ).show()
                app.store.dispatch(WebExtensionAction.ConsumePromptRequestWebExtensionAction)
            }
        }
    }

    private fun setChromeHidden(hidden: Boolean) {
        chromeHidden = hidden
        binding.topChrome.visibility = if (hidden) View.GONE else View.VISIBLE
        updateCursorActivation()
    }

    private fun focusToolbar() {
        setChromeHidden(false)
        binding.cursorOverlay.cursorActive = false
        binding.urlInput.requestFocus()
    }

    private fun focusWebViewport() {
        hideKeyboard()
        binding.engineView.requestFocus()
        updateCursorActivation()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.urlInput.windowToken, 0)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Remote MENU button always toggles between top toolbar and web page
        if (event.keyCode == KeyEvent.KEYCODE_MENU) {
            if (event.action == KeyEvent.ACTION_UP) {
                if (chromeHidden || binding.cursorOverlay.cursorActive || isDescendantOf(currentFocus, binding.webContainer)) {
                    focusToolbar()
                } else {
                    focusWebViewport()
                }
            }
            return true
        }

        // Back button navigation tailored for Android TV remotes
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) {
                if (chromeHidden) {
                    setChromeHidden(false)
                    focusToolbar()
                    return true
                }
                if (binding.urlInput.hasFocus()) {
                    focusWebViewport()
                    return true
                }
                if (sessionFeature.onBackPressed()) {
                    return true
                }
                if (isDescendantOf(currentFocus, binding.webContainer)) {
                    focusToolbar()
                    return true
                }
            } else {
                return true
            }
        }

        // Route D-pad / OK / scroll events to virtual cursor when active on the web viewport
        if (binding.cursorOverlay.cursorActive && binding.cursorOverlay.handleKeyEvent(event)) {
            return true
        }

        return super.dispatchKeyEvent(event)
    }
}
