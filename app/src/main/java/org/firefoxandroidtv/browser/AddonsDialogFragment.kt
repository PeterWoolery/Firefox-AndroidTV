package org.firefoxandroidtv.browser

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.feature.addons.Addon
import mozilla.components.feature.addons.AddonManager
import mozilla.components.feature.addons.ui.translateName
import mozilla.components.feature.addons.ui.translateSummary

class AddonsDialogFragment : DialogFragment() {

    var onOpenAmoRequested: (() -> Unit)? = null

    private lateinit var addonManager: AddonManager
    private lateinit var statusView: TextView
    private lateinit var recycler: RecyclerView
    private val adapter = AddonsAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.Theme_FirefoxTv)
        addonManager = (requireActivity().application as FirefoxTvApp).addonManager
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
        )
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.dialog_addons, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        statusView = view.findViewById(R.id.addonsStatus)
        recycler = view.findViewById(R.id.addonsRecycler)
        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter

        view.findViewById<View>(R.id.btnOpenAmo).setOnClickListener {
            dismiss()
            onOpenAmoRequested?.invoke()
        }
        view.findViewById<View>(R.id.btnCloseAddons).setOnClickListener {
            dismiss()
        }

        loadAddons()
    }

    private fun loadAddons() {
        statusView.text = getString(R.string.addons_loading)
        lifecycleScope.launch {
            try {
                val addons = withContext(Dispatchers.IO) {
                    addonManager.getAddons(waitForPendingActions = true, allowCache = false)
                }
                val sorted = addons.sortedWith(
                    compareByDescending<Addon> { it.isInstalled() }
                        .thenBy { it.translateName(requireContext()).lowercase() }
                )
                adapter.submit(sorted)
                val installedCount = sorted.count { it.isInstalled() }
                statusView.text = "Installed: $installedCount • Recommended from addons.mozilla.org: ${sorted.size} (use 'Browse addons.mozilla.org' for any extension)"
            } catch (e: Exception) {
                statusView.text = "Could not load AMO catalog (${e.message}). You can still browse addons.mozilla.org directly."
            }
        }
    }

    private fun installAddon(addon: Addon) {
        statusView.text = "Installing ${addon.translateName(requireContext())}…"
        addonManager.installAddon(
            url = addon.downloadUrl,
            onSuccess = {
                activity?.runOnUiThread {
                    Toast.makeText(
                        requireContext(),
                        "Installed ${addon.translateName(requireContext())}",
                        Toast.LENGTH_SHORT,
                    ).show()
                    loadAddons()
                }
            },
            onError = { err ->
                activity?.runOnUiThread {
                    statusView.text = "Install failed: ${err.message}"
                }
            },
        )
    }

    private fun toggleAddon(addon: Addon) {
        if (addon.isEnabled()) {
            addonManager.disableAddon(
                addon = addon,
                onSuccess = { activity?.runOnUiThread { loadAddons() } },
                onError = { err -> activity?.runOnUiThread { statusView.text = "Disable failed: ${err.message}" } },
            )
        } else {
            addonManager.enableAddon(
                addon = addon,
                onSuccess = { activity?.runOnUiThread { loadAddons() } },
                onError = { err -> activity?.runOnUiThread { statusView.text = "Enable failed: ${err.message}" } },
            )
        }
    }

    private fun uninstallAddon(addon: Addon) {
        addonManager.uninstallAddon(
            addon = addon,
            onSuccess = {
                activity?.runOnUiThread {
                    Toast.makeText(
                        requireContext(),
                        "Removed ${addon.translateName(requireContext())}",
                        Toast.LENGTH_SHORT,
                    ).show()
                    loadAddons()
                }
            },
            onError = { msg, err ->
                activity?.runOnUiThread { statusView.text = "Uninstall failed: ${err.message ?: msg}" }
            },
        )
    }

    private inner class AddonsAdapter : RecyclerView.Adapter<AddonsAdapter.Holder>() {
        private var items: List<Addon> = emptyList()

        fun submit(newItems: List<Addon>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_addon, parent, false)
            return Holder(v)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val addon = items[position]
            val ctx = holder.itemView.context
            holder.name.text = addon.translateName(ctx)
            holder.summary.text = addon.translateSummary(ctx)

            if (addon.isInstalled()) {
                holder.badge.text = if (addon.isEnabled()) {
                    ctx.getString(R.string.addon_installed)
                } else {
                    ctx.getString(R.string.addon_disabled)
                }
                holder.btnPrimary.text = if (addon.isEnabled()) {
                    ctx.getString(R.string.addon_disable)
                } else {
                    ctx.getString(R.string.addon_enable)
                }
                holder.btnPrimary.setOnClickListener { toggleAddon(addon) }
                holder.btnRemove.visibility = View.VISIBLE
                holder.btnRemove.setOnClickListener { uninstallAddon(addon) }
            } else {
                holder.badge.text = ""
                holder.btnPrimary.text = ctx.getString(R.string.addon_install)
                holder.btnPrimary.setOnClickListener { installAddon(addon) }
                holder.btnRemove.visibility = View.GONE
            }
        }

        inner class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val name: TextView = v.findViewById(R.id.addonName)
            val badge: TextView = v.findViewById(R.id.addonBadge)
            val summary: TextView = v.findViewById(R.id.addonSummary)
            val btnPrimary: TextView = v.findViewById(R.id.btnAddonPrimary)
            val btnRemove: TextView = v.findViewById(R.id.btnAddonRemove)
        }
    }
}
