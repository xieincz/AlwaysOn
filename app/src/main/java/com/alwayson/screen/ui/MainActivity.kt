package com.alwayson.screen.ui

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.alwayson.screen.R
import com.alwayson.screen.core.AlwaysOnController
import com.alwayson.screen.core.LocaleHelper
import com.alwayson.screen.core.OemHelper
import com.alwayson.screen.core.PrefsStore
import com.alwayson.screen.core.RootHelper
import com.alwayson.screen.core.SystemTimeoutHelper
import com.alwayson.screen.core.WatchdogScheduler
import com.alwayson.screen.core.XposedBridgeManager
import com.alwayson.screen.service.AlwaysOnTileService
import com.alwayson.screen.service.KeepAliveAccessibilityService
import com.alwayson.screen.widget.AlwaysOnWidgetSmall
import com.alwayson.screen.widget.AlwaysOnWidgetWide

class MainActivity : Activity() {

    private lateinit var prefs: PrefsStore

    // Header & Hero views
    private lateinit var tvHeaderMeta: TextView
    private lateinit var btnLangChip: TextView
    private lateinit var heroCard: LinearLayout
    private lateinit var btnPower: FrameLayout
    private lateinit var ivPowerIcon: ImageView
    private lateinit var tvHeroStatus: TextView
    private lateinit var tvHeroSub: TextView
    private lateinit var tvRamReadout: TextView
    private lateinit var btnAddTile: TextView
    private lateinit var btnPinSmall: TextView
    private lateinit var btnPinWide: TextView
    private lateinit var settingsContainer: LinearLayout

    // Dynamic setting bindings refreshed in refreshUi()
    private lateinit var swAutoDisable: Switch
    private lateinit var swAllowDim: Switch
    private lateinit var tvTimerValue: TextView
    private lateinit var tvLowBatteryValue: TextView
    private lateinit var tvLangValue: TextView

    private lateinit var tvLspBadge: TextView
    private lateinit var swLspPower: Switch
    private lateinit var lspActionRow: LinearLayout
    private lateinit var btnLspRequestScope: TextView
    private lateinit var btnLspZeroRam: TextView

    private lateinit var swWakeLock: Switch
    private lateinit var notifActionRow: LinearLayout
    private lateinit var btnGrantNotif: TextView

    private lateinit var tvTimeoutBadge: TextView
    private lateinit var swSystemTimeout: Switch

    private lateinit var tvOverlayBadge: TextView
    private lateinit var swOverlay: Switch

    private lateinit var tvBatteryOptBadge: TextView
    private lateinit var swWatchdog: Switch
    private lateinit var swExcludeRecents: Switch
    private lateinit var tvAccessibilityBadge: TextView

    private lateinit var tvRootBadge: TextView
    private lateinit var swRootMode: Switch
    private lateinit var btnRootWhitelist: TextView
    private lateinit var swRootOom: Switch
    private lateinit var swRootTimeout: Switch

    private lateinit var tvLspAntiKillBadge: TextView
    private lateinit var swLspAntiKill: Switch

    private var updatingViews = false
    private var rootChecked = false
    private var rootAvailable = false

    private val stateListener: () -> Unit = {
        runOnUiThread { refreshUi() }
    }

    private val xposedListener: () -> Unit = {
        runOnUiThread { refreshUi() }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PrefsStore(this)
        setContentView(R.layout.activity_main)

        setupSystemBarsAndInsets()
        bindHeroViews()
        buildSettingsCards()
        applyExcludeFromRecents()
        refreshUi()
        probeRootAsync()
    }

    override fun onStart() {
        super.onStart()
        AlwaysOnController.addStateListener(stateListener)
        XposedBridgeManager.addListener(xposedListener)
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
        if (prefs.useRootMode && !rootAvailable) {
            probeRootAsync()
        }
    }

    override fun onStop() {
        AlwaysOnController.removeStateListener(stateListener)
        XposedBridgeManager.removeListener(xposedListener)
        super.onStop()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_POST_NOTIFICATIONS) {
            refreshUi()
            if (prefs.isActive) {
                AlwaysOnController.reapplyIfActive(this)
            }
        }
    }

    private fun setupSystemBarsAndInsets() {
        val rootScroll = findViewById<View>(R.id.root_scroll)
        val rootContainer = findViewById<View>(R.id.root_container)
        val baseLeft = rootContainer.paddingLeft
        val baseTop = rootContainer.paddingTop
        val baseRight = rootContainer.paddingRight
        val baseBottom = rootContainer.paddingBottom

        rootScroll.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, 0)
            rootContainer.setPadding(baseLeft, baseTop, baseRight, baseBottom + bars.bottom)
            insets
        }

        val isNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        window.insetsController?.let { ctrl ->
            val appearance = if (isNight) 0 else (
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                )
            ctrl.setSystemBarsAppearance(
                appearance,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            )
        }
    }

    private fun bindHeroViews() {
        tvHeaderMeta = findViewById(R.id.tv_header_meta)
        btnLangChip = findViewById(R.id.btn_lang_chip)
        heroCard = findViewById(R.id.hero_card)
        btnPower = findViewById(R.id.btn_power)
        ivPowerIcon = findViewById(R.id.iv_power_icon)
        tvHeroStatus = findViewById(R.id.tv_hero_status)
        tvHeroSub = findViewById(R.id.tv_hero_sub)
        tvRamReadout = findViewById(R.id.tv_ram_readout)
        btnAddTile = findViewById(R.id.btn_add_tile)
        btnPinSmall = findViewById(R.id.btn_pin_small)
        btnPinWide = findViewById(R.id.btn_pin_wide)
        settingsContainer = findViewById(R.id.settings_container)

        val romName = when (OemHelper.detectRom()) {
            OemHelper.RomType.MIUI_HYPEROS -> getString(R.string.rom_miui)
            OemHelper.RomType.COLOROS -> getString(R.string.rom_coloros)
            OemHelper.RomType.STOCK_OTHER -> getString(R.string.rom_stock)
        }
        tvHeaderMeta.text = "$romName · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

        btnLangChip.setOnClickListener { showLanguageDialog() }

        btnPower.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            AlwaysOnController.toggle(this)
            refreshUi()
        }

        btnAddTile.setOnClickListener { requestAddQuickTile() }
        btnPinSmall.setOnClickListener { requestPinWidget(AlwaysOnWidgetSmall::class.java) }
        btnPinWide.setOnClickListener { requestPinWidget(AlwaysOnWidgetWide::class.java) }
    }

    private fun buildSettingsCards() {
        settingsContainer.removeAllViews()

        // 1. Behavior Card
        val behaviorCard = createSectionCard(getString(R.string.section_behavior))
        swAutoDisable = addSwitchRow(
            behaviorCard,
            getString(R.string.pref_auto_disable_title),
            getString(R.string.pref_auto_disable_desc)
        ) { checked ->
            prefs.autoDisableOnScreenOff = checked
            AlwaysOnController.reapplyIfActive(this)
        }
        addDivider(behaviorCard)

        swAllowDim = addSwitchRow(
            behaviorCard,
            getString(R.string.pref_allow_dim_title),
            getString(R.string.pref_allow_dim_desc)
        ) { checked ->
            prefs.allowDim = checked
            AlwaysOnController.reapplyIfActive(this)
        }
        addDivider(behaviorCard)

        tvTimerValue = addChoiceRow(
            behaviorCard,
            getString(R.string.pref_timer_title)
        ) { showTimerDialog() }
        addDivider(behaviorCard)

        tvLowBatteryValue = addChoiceRow(
            behaviorCard,
            getString(R.string.pref_low_battery_title)
        ) { showLowBatteryDialog() }
        addDivider(behaviorCard)

        tvLangValue = addChoiceRow(
            behaviorCard,
            getString(R.string.pref_language_title)
        ) { showLanguageDialog() }

        // 2. Keep-Screen-On Engines Card
        val enginesCard = createSectionCard(getString(R.string.section_mechanisms))

        val lspRow = addSwitchWithBadgeRow(
            enginesCard,
            getString(R.string.pref_lsp_power_title),
            getString(R.string.pref_lsp_power_desc),
            onRowClick = null
        ) { checked ->
            prefs.useLspPowerHook = checked
            AlwaysOnController.reapplyIfActive(this)
            refreshUi()
        }
        swLspPower = lspRow.first
        tvLspBadge = lspRow.second

        lspActionRow = createActionChipRow()
        btnLspRequestScope = createActionChip(getString(R.string.btn_lsp_request_scope)) {
            XposedBridgeManager.requestSystemScope { ok, msg ->
                val text = if (ok) {
                    getString(R.string.toast_lsp_scope_ok)
                } else {
                    getString(R.string.toast_lsp_scope_fail, msg)
                }
                Toast.makeText(this, text, Toast.LENGTH_LONG).show()
                refreshUi()
            }
        }
        btnLspZeroRam = createActionChip(getString(R.string.btn_lsp_zero_ram_preset)) {
            prefs.useLspPowerHook = true
            prefs.useWakeLockFgs = false
            prefs.useOverlayWindow = false
            prefs.useSystemTimeout = false
            prefs.keepAliveWatchdog = false
            AlwaysOnController.reapplyIfActive(this)
            refreshUi()
            Toast.makeText(this, R.string.toast_lsp_zero_ram_applied, Toast.LENGTH_SHORT).show()
        }
        lspActionRow.addView(btnLspRequestScope)
        lspActionRow.addView(btnLspZeroRam)
        enginesCard.addView(lspActionRow)

        addDivider(enginesCard)

        swWakeLock = addSwitchRow(
            enginesCard,
            getString(R.string.pref_wakelock_title),
            getString(R.string.pref_wakelock_desc)
        ) { checked ->
            prefs.useWakeLockFgs = checked
            AlwaysOnController.reapplyIfActive(this)
            refreshUi()
        }
        notifActionRow = createActionChipRow()
        btnGrantNotif = createActionChip(getString(R.string.btn_grant_notif)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_POST_NOTIFICATIONS)
            }
        }
        notifActionRow.addView(btnGrantNotif)
        enginesCard.addView(notifActionRow)

        addDivider(enginesCard)

        val timeoutRow = addSwitchWithBadgeRow(
            enginesCard,
            getString(R.string.pref_timeout_title),
            getString(R.string.pref_timeout_desc),
            onRowClick = {
                if (!SystemTimeoutHelper.canWriteNormally(this)) {
                    OemHelper.openWriteSettingsPermission(this)
                }
            }
        ) { checked ->
            prefs.useSystemTimeout = checked
            if (checked && !SystemTimeoutHelper.canWriteNormally(this) &&
                !(prefs.useRootMode && prefs.rootTimeoutWrite)
            ) {
                OemHelper.openWriteSettingsPermission(this)
            }
            AlwaysOnController.reapplyIfActive(this)
            refreshUi()
        }
        swSystemTimeout = timeoutRow.first
        tvTimeoutBadge = timeoutRow.second

        addDivider(enginesCard)

        val overlayRow = addSwitchWithBadgeRow(
            enginesCard,
            getString(R.string.pref_overlay_title),
            getString(R.string.pref_overlay_desc),
            onRowClick = {
                if (!Settings.canDrawOverlays(this)) {
                    OemHelper.openOverlayPermission(this)
                }
            }
        ) { checked ->
            prefs.useOverlayWindow = checked
            if (checked && !Settings.canDrawOverlays(this)) {
                OemHelper.openOverlayPermission(this)
            }
            AlwaysOnController.reapplyIfActive(this)
            refreshUi()
        }
        swOverlay = overlayRow.first
        tvOverlayBadge = overlayRow.second

        // 3. Keep-Alive & Anti-Kill Card
        val keepAliveCard = createSectionCard(getString(R.string.section_keep_alive))

        // Subsection: Standard (No Root)
        addSubHeader(keepAliveCard, getString(R.string.subsection_non_root))

        tvBatteryOptBadge = addActionRowWithBadge(
            keepAliveCard,
            getString(R.string.pref_battery_opt_title),
            getString(R.string.pref_battery_opt_desc)
        ) {
            OemHelper.openBatteryOptimizationDialog(this)
        }
        addDivider(keepAliveCard)

        val rom = OemHelper.detectRom()
        val autoStartDesc = when (rom) {
            OemHelper.RomType.MIUI_HYPEROS -> getString(R.string.pref_oem_autostart_desc_miui)
            OemHelper.RomType.COLOROS -> getString(R.string.pref_oem_autostart_desc_coloros)
            OemHelper.RomType.STOCK_OTHER -> getString(R.string.pref_oem_autostart_desc_stock)
        }
        addSimpleActionRow(
            keepAliveCard,
            getString(R.string.pref_oem_autostart_title),
            autoStartDesc
        ) {
            OemHelper.openOemAutoStartSettings(this)
        }
        addDivider(keepAliveCard)

        val batteryPolicyDesc = when (rom) {
            OemHelper.RomType.MIUI_HYPEROS -> getString(R.string.pref_oem_battery_desc_miui)
            OemHelper.RomType.COLOROS -> getString(R.string.pref_oem_battery_desc_coloros)
            OemHelper.RomType.STOCK_OTHER -> getString(R.string.pref_oem_battery_desc_stock)
        }
        addSimpleActionRow(
            keepAliveCard,
            getString(R.string.pref_oem_battery_title),
            batteryPolicyDesc
        ) {
            OemHelper.openOemBatteryPolicySettings(this)
        }
        addDivider(keepAliveCard)

        swWatchdog = addSwitchRow(
            keepAliveCard,
            getString(R.string.pref_watchdog_title),
            getString(R.string.pref_watchdog_desc)
        ) { checked ->
            prefs.keepAliveWatchdog = checked
            AlwaysOnController.reapplyIfActive(this)
        }
        addDivider(keepAliveCard)

        swExcludeRecents = addSwitchRow(
            keepAliveCard,
            getString(R.string.pref_exclude_recents_title),
            getString(R.string.pref_exclude_recents_desc)
        ) { checked ->
            prefs.excludeFromRecents = checked
            applyExcludeFromRecents()
        }
        addDivider(keepAliveCard)

        tvAccessibilityBadge = addActionRowWithBadge(
            keepAliveCard,
            getString(R.string.pref_accessibility_title),
            getString(R.string.pref_accessibility_desc)
        ) {
            OemHelper.openAccessibilitySettings(this)
        }

        // Subsection: Root Enhancements
        addDivider(keepAliveCard)
        addSubHeader(keepAliveCard, getString(R.string.subsection_root))

        val rootRow = addSwitchWithBadgeRow(
            keepAliveCard,
            getString(R.string.pref_root_enable_title),
            getString(R.string.pref_root_enable_desc),
            onRowClick = { probeRootAsync() }
        ) { checked ->
            prefs.useRootMode = checked
            if (checked) {
                probeRootAsync()
            }
            AlwaysOnController.reapplyIfActive(this)
            refreshUi()
        }
        swRootMode = rootRow.first
        tvRootBadge = rootRow.second

        val rootActionRow = createActionChipRow()
        btnRootWhitelist = createActionChip(getString(R.string.btn_root_whitelist)) {
            btnRootWhitelist.isEnabled = false
            AlwaysOnController.runOnIo {
                val res = RootHelper.applyBackgroundWhitelistAndPermissions(this)
                runOnUiThread {
                    btnRootWhitelist.isEnabled = true
                    rootChecked = true
                    rootAvailable = res.rootAvailable
                    if (res.rootAvailable) {
                        prefs.useRootMode = true
                        Toast.makeText(
                            this,
                            getString(R.string.toast_root_whitelist_ok, res.detail),
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        Toast.makeText(
                            this,
                            getString(R.string.toast_root_whitelist_fail, res.detail),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    AlwaysOnController.reapplyIfActive(this)
                    refreshUi()
                }
            }
        }
        rootActionRow.addView(btnRootWhitelist)
        keepAliveCard.addView(rootActionRow)
        addDivider(keepAliveCard)

        swRootOom = addSwitchRow(
            keepAliveCard,
            getString(R.string.pref_root_oom_title),
            getString(R.string.pref_root_oom_desc)
        ) { checked ->
            prefs.rootOomProtect = checked
            AlwaysOnController.reapplyIfActive(this)
            refreshUi()
        }
        addDivider(keepAliveCard)

        swRootTimeout = addSwitchRow(
            keepAliveCard,
            getString(R.string.pref_root_timeout_title),
            getString(R.string.pref_root_timeout_desc)
        ) { checked ->
            prefs.rootTimeoutWrite = checked
            AlwaysOnController.reapplyIfActive(this)
            refreshUi()
        }

        // Subsection: LSPosed Anti-Kill
        addDivider(keepAliveCard)
        addSubHeader(keepAliveCard, getString(R.string.subsection_lsposed))

        val antiKillRow = addSwitchWithBadgeRow(
            keepAliveCard,
            getString(R.string.pref_lsp_antikill_title),
            getString(R.string.pref_lsp_antikill_desc),
            onRowClick = null
        ) { checked ->
            prefs.useLspAntiKill = checked
            XposedBridgeManager.syncToRemotePreferences(this)
            refreshUi()
        }
        swLspAntiKill = antiKillRow.first
        tvLspAntiKillBadge = antiKillRow.second
    }

    private fun refreshUi() {
        updatingViews = true
        try {
            val active = AlwaysOnController.isActive(this)
            val remainMin = AlwaysOnController.getRemainingMinutes(this)
            val mechanisms = AlwaysOnController.getActiveMechanismTags(this)
            val lspStatus = XposedBridgeManager.getStatus()

            // Hero Card
            heroCard.setBackgroundResource(if (active) R.drawable.bg_hero_on else R.drawable.bg_hero_off)
            btnPower.setBackgroundResource(if (active) R.drawable.bg_power_btn_on else R.drawable.bg_power_btn_off)
            ivPowerIcon.setImageResource(if (active) R.drawable.ic_tile_sun else R.drawable.ic_tile_sun_off)
            ivPowerIcon.imageTintList = ColorStateList.valueOf(
                getColor(if (active) android.R.color.white else R.color.accent_off_icon)
            )
            tvHeroStatus.text = getString(if (active) R.string.hero_status_on else R.string.hero_status_off)

            tvHeroSub.text = when {
                !active -> getString(R.string.hero_tap_to_turn_on)
                remainMin > 0 -> getString(
                    R.string.hero_active_timer_info,
                    remainMin,
                    mechanisms.joinToString(" · ")
                )
                else -> getString(R.string.hero_active_info, mechanisms.joinToString(" · "))
            }

            // RAM readout
            val isPureZeroRamLsp = active &&
                prefs.useLspPowerHook &&
                lspStatus.connected &&
                lspStatus.systemScoped &&
                !prefs.useWakeLockFgs &&
                !(prefs.useOverlayWindow && Settings.canDrawOverlays(this))

            val ramDetail = if (isPureZeroRamLsp) {
                getString(R.string.ram_zero_lsp)
            } else {
                val memInfo = Debug.MemoryInfo()
                Debug.getMemoryInfo(memInfo)
                val pssMb = memInfo.totalPss / 1024.0
                getString(R.string.ram_mb_format, pssMb)
            }
            tvRamReadout.text = getString(R.string.ram_readout, ramDetail)
            if (isPureZeroRamLsp) {
                styleBadge(tvRamReadout, BadgeKind.OK)
            } else {
                styleBadge(tvRamReadout, BadgeKind.MUTED)
            }

            // Behavior switches & values
            swAutoDisable.isChecked = prefs.autoDisableOnScreenOff
            swAllowDim.isChecked = prefs.allowDim
            tvTimerValue.text = formatTimerLabel(prefs.timerMinutes)
            tvLowBatteryValue.text = formatLowBatteryLabel(prefs.lowBatteryThreshold)
            tvLangValue.text = formatLanguageLabel(prefs.languageMode)

            // LSPosed Engine status
            swLspPower.isChecked = prefs.useLspPowerHook
            when {
                lspStatus.connected && lspStatus.systemScoped -> {
                    tvLspBadge.text = getString(
                        R.string.lsp_status_ready,
                        lspStatus.frameworkName,
                        lspStatus.frameworkVersion,
                        lspStatus.apiVersion
                    )
                    styleBadge(tvLspBadge, BadgeKind.OK)
                    lspActionRow.visibility = View.VISIBLE
                    btnLspRequestScope.visibility = View.GONE
                    btnLspZeroRam.visibility = View.VISIBLE
                }
                lspStatus.connected -> {
                    tvLspBadge.text = getString(
                        R.string.lsp_status_no_scope,
                        lspStatus.frameworkName,
                        lspStatus.frameworkVersion
                    )
                    styleBadge(tvLspBadge, BadgeKind.WARN)
                    lspActionRow.visibility = View.VISIBLE
                    btnLspRequestScope.visibility = View.VISIBLE
                    btnLspZeroRam.visibility = View.GONE
                }
                else -> {
                    tvLspBadge.text = getString(R.string.lsp_status_inactive)
                    styleBadge(tvLspBadge, BadgeKind.MUTED)
                    lspActionRow.visibility = View.GONE
                    btnLspRequestScope.visibility = View.GONE
                    btnLspZeroRam.visibility = View.GONE
                }
            }

            // WakeLock FGS & Notification permission
            swWakeLock.isChecked = prefs.useWakeLockFgs
            val needsNotifPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            val showNotifBtn = needsNotifPerm && prefs.useWakeLockFgs
            notifActionRow.visibility = if (showNotifBtn) View.VISIBLE else View.GONE
            btnGrantNotif.visibility = if (showNotifBtn) View.VISIBLE else View.GONE

            // System Timeout
            swSystemTimeout.isChecked = prefs.useSystemTimeout
            when {
                SystemTimeoutHelper.canWriteNormally(this) -> {
                    tvTimeoutBadge.text = getString(R.string.badge_granted)
                    styleBadge(tvTimeoutBadge, BadgeKind.OK)
                }
                prefs.useRootMode && prefs.rootTimeoutWrite -> {
                    tvTimeoutBadge.text = getString(R.string.badge_root_write)
                    styleBadge(tvTimeoutBadge, BadgeKind.OK)
                }
                else -> {
                    tvTimeoutBadge.text = getString(R.string.badge_need_perm)
                    styleBadge(tvTimeoutBadge, BadgeKind.WARN)
                }
            }

            // Overlay
            swOverlay.isChecked = prefs.useOverlayWindow
            if (Settings.canDrawOverlays(this)) {
                tvOverlayBadge.text = getString(R.string.badge_granted)
                styleBadge(tvOverlayBadge, BadgeKind.OK)
            } else {
                tvOverlayBadge.text = getString(R.string.badge_need_perm)
                styleBadge(tvOverlayBadge, BadgeKind.WARN)
            }

            // Keep-Alive Non-Root
            if (OemHelper.isIgnoringBatteryOptimizations(this)) {
                tvBatteryOptBadge.text = getString(R.string.badge_granted)
                styleBadge(tvBatteryOptBadge, BadgeKind.OK)
            } else {
                tvBatteryOptBadge.text = getString(R.string.badge_need_perm)
                styleBadge(tvBatteryOptBadge, BadgeKind.WARN)
            }

            swWatchdog.isChecked = prefs.keepAliveWatchdog
            swExcludeRecents.isChecked = prefs.excludeFromRecents

            val a11yEnabled = KeepAliveAccessibilityService.isConnected ||
                OemHelper.isAccessibilityKeepAliveEnabled(this)
            if (a11yEnabled) {
                tvAccessibilityBadge.text = getString(R.string.badge_enabled)
                styleBadge(tvAccessibilityBadge, BadgeKind.OK)
            } else {
                tvAccessibilityBadge.text = getString(R.string.badge_disabled)
                styleBadge(tvAccessibilityBadge, BadgeKind.MUTED)
            }

            // Root section
            swRootMode.isChecked = prefs.useRootMode
            if (rootAvailable) {
                tvRootBadge.text = getString(R.string.root_status_ok)
                styleBadge(tvRootBadge, BadgeKind.OK)
            } else {
                tvRootBadge.text = getString(R.string.root_status_no)
                styleBadge(tvRootBadge, BadgeKind.MUTED)
            }
            swRootOom.isChecked = prefs.rootOomProtect
            swRootOom.isEnabled = prefs.useRootMode
            swRootTimeout.isChecked = prefs.rootTimeoutWrite
            swRootTimeout.isEnabled = prefs.useRootMode

            // LSPosed Anti-Kill
            swLspAntiKill.isChecked = prefs.useLspAntiKill
            if (lspStatus.connected && lspStatus.systemScoped) {
                tvLspAntiKillBadge.text = getString(R.string.badge_granted)
                styleBadge(tvLspAntiKillBadge, BadgeKind.OK)
            } else {
                tvLspAntiKillBadge.text = getString(R.string.lsp_status_inactive)
                styleBadge(tvLspAntiKillBadge, BadgeKind.MUTED)
            }
        } finally {
            updatingViews = false
        }
    }

    private fun probeRootAsync() {
        AlwaysOnController.runOnIo {
            val ok = RootHelper.isRootAvailable()
            rootChecked = true
            rootAvailable = ok
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    refreshUi()
                }
            }
        }
    }

    private fun applyExcludeFromRecents() {
        runCatching {
            val am = getSystemService(ActivityManager::class.java)
            am?.appTasks?.firstOrNull()?.setExcludeFromRecents(prefs.excludeFromRecents)
        }
    }

    private fun requestAddQuickTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sbm = getSystemService(StatusBarManager::class.java)
            if (sbm != null) {
                runCatching {
                    sbm.requestAddTileService(
                        ComponentName(this, AlwaysOnTileService::class.java),
                        getString(R.string.tile_label),
                        Icon.createWithResource(this, R.drawable.ic_tile_sun),
                        mainExecutor
                    ) { resultCode ->
                        val msgRes = when (resultCode) {
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                                R.string.toast_tile_added
                            else -> R.string.toast_tile_manual
                        }
                        Toast.makeText(this, msgRes, Toast.LENGTH_SHORT).show()
                    }
                    return
                }
            }
        }
        Toast.makeText(this, R.string.toast_tile_manual, Toast.LENGTH_LONG).show()
    }

    private fun requestPinWidget(providerClass: Class<*>) {
        val manager = AppWidgetManager.getInstance(this)
        if (manager != null && manager.isRequestPinAppWidgetSupported) {
            val requested = runCatching {
                manager.requestPinAppWidget(ComponentName(this, providerClass), null, null)
            }.getOrDefault(false)
            if (requested) {
                Toast.makeText(this, R.string.toast_widget_requested, Toast.LENGTH_SHORT).show()
                return
            }
        }
        Toast.makeText(this, R.string.toast_widget_unsupported, Toast.LENGTH_LONG).show()
    }

    private fun showTimerDialog() {
        val options = intArrayOf(0, 5, 15, 30, 60, 120)
        val labels = options.map { formatTimerLabel(it) }.toTypedArray()
        val currentIdx = options.indexOf(prefs.timerMinutes).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle(R.string.pref_timer_title)
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val minutes = options[which]
                prefs.timerMinutes = minutes
                if (prefs.isActive) {
                    if (minutes > 0) {
                        val expireAt = SystemClock.elapsedRealtime() + minutes * 60_000L
                        prefs.expireAtElapsed = expireAt
                        WatchdogScheduler.scheduleTimerExpiration(this, expireAt)
                    } else {
                        prefs.expireAtElapsed = 0L
                        WatchdogScheduler.cancelTimerExpiration(this)
                    }
                    AlwaysOnController.reapplyIfActive(this)
                }
                refreshUi()
                dialog.dismiss()
            }
            .show()
    }

    private fun showLowBatteryDialog() {
        val options = intArrayOf(0, 10, 15, 20, 30)
        val labels = options.map { formatLowBatteryLabel(it) }.toTypedArray()
        val currentIdx = options.indexOf(prefs.lowBatteryThreshold).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle(R.string.pref_low_battery_title)
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                prefs.lowBatteryThreshold = options[which]
                AlwaysOnController.reapplyIfActive(this)
                refreshUi()
                dialog.dismiss()
            }
            .show()
    }

    private fun showLanguageDialog() {
        val modes = arrayOf(PrefsStore.LANG_SYSTEM, PrefsStore.LANG_ZH, PrefsStore.LANG_EN)
        val labels = arrayOf(
            getString(R.string.lang_system),
            getString(R.string.lang_zh),
            getString(R.string.lang_en)
        )
        val currentIdx = modes.indexOf(prefs.languageMode).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle(R.string.pref_language_title)
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val selected = modes[which]
                dialog.dismiss()
                if (selected != prefs.languageMode) {
                    prefs.languageMode = selected
                    AlwaysOnController.syncAllChannels(this)
                    recreate()
                }
            }
            .show()
    }

    private fun formatTimerLabel(minutes: Int): String =
        if (minutes <= 0) getString(R.string.pref_timer_forever)
        else getString(R.string.pref_timer_minutes, minutes)

    private fun formatLowBatteryLabel(pct: Int): String =
        if (pct <= 0) getString(R.string.pref_low_battery_off)
        else getString(R.string.pref_low_battery_pct, pct)

    private fun formatLanguageLabel(mode: String): String = when (mode) {
        PrefsStore.LANG_ZH -> getString(R.string.lang_zh)
        PrefsStore.LANG_EN -> getString(R.string.lang_en)
        else -> getString(R.string.lang_system)
    }

    // --- Lightweight UI Builder Helpers (Zero Jetpack overhead) ---

    private enum class BadgeKind { OK, WARN, MUTED }

    private fun styleBadge(tv: TextView, kind: BadgeKind) {
        when (kind) {
            BadgeKind.OK -> {
                tv.setBackgroundResource(R.drawable.bg_badge_ok)
                tv.setTextColor(getColor(R.color.badge_ok_text))
            }
            BadgeKind.WARN -> {
                tv.setBackgroundResource(R.drawable.bg_badge_warn)
                tv.setTextColor(getColor(R.color.badge_warn_text))
            }
            BadgeKind.MUTED -> {
                tv.setBackgroundResource(R.drawable.bg_badge_muted)
                tv.setTextColor(getColor(R.color.badge_muted_text))
            }
        }
    }

    private fun createSectionCard(title: String): LinearLayout {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(14)
            }
        }

        val header = TextView(this).apply {
            text = title
            setTextColor(getColor(R.color.text_section))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(4), dp(2), dp(4), dp(6))
        }
        wrapper.addView(header)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        wrapper.addView(card)
        // Return the inner card for adding rows, while attaching wrapper via tag trick?
        // Simpler: return wrapper and store card as tag, or add wrapper immediately.
        // We'll return card and add wrapper to settingsContainer in a dedicated container!
        settingsContainer.addView(wrapper)
        return card
    }

    private fun addSubHeader(card: LinearLayout, title: String) {
        val tv = TextView(this).apply {
            text = title
            setTextColor(getColor(R.color.accent_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(10), 0, dp(4))
        }
        card.addView(tv)
    }

    private fun addDivider(card: LinearLayout) {
        val v = View(this).apply {
            setBackgroundColor(getColor(R.color.divider))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1)
            )
        }
        card.addView(v)
    }

    private fun addSwitchRow(
        card: LinearLayout,
        title: String,
        desc: String,
        onToggle: (Boolean) -> Unit
    ): Switch {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            }
        }
        textCol.addView(makeTitleText(title))
        textCol.addView(makeDescText(desc))

        val sw = Switch(this)
        sw.setOnCheckedChangeListener { _, isChecked ->
            if (!updatingViews) onToggle(isChecked)
        }

        row.setOnClickListener {
            if (sw.isEnabled) sw.isChecked = !sw.isChecked
        }

        row.addView(textCol)
        row.addView(sw)
        card.addView(row)
        return sw
    }

    private fun addSwitchWithBadgeRow(
        card: LinearLayout,
        title: String,
        desc: String,
        onRowClick: (() -> Unit)?,
        onToggle: (Boolean) -> Unit
    ): Pair<Switch, TextView> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(8))
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            }
        }
        textCol.addView(makeTitleText(title))
        textCol.addView(makeDescText(desc))
        val badge = makeBadgeView()
        textCol.addView(badge)

        val sw = Switch(this)
        sw.setOnCheckedChangeListener { _, isChecked ->
            if (!updatingViews) onToggle(isChecked)
        }

        row.setOnClickListener {
            if (onRowClick != null) {
                onRowClick()
            } else if (sw.isEnabled) {
                sw.isChecked = !sw.isChecked
            }
        }

        row.addView(textCol)
        row.addView(sw)
        card.addView(row)
        return sw to badge
    }

    private fun addChoiceRow(
        card: LinearLayout,
        title: String,
        onClick: () -> Unit
    ): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

        val tvTitle = makeTitleText(title).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }

        val tvValue = TextView(this).apply {
            setTextColor(getColor(R.color.accent_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.END
        }

        row.addView(tvTitle)
        row.addView(tvValue)
        card.addView(row)
        return tvValue
    }

    private fun addActionRowWithBadge(
        card: LinearLayout,
        title: String,
        desc: String,
        onClick: () -> Unit
    ): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            }
        }
        textCol.addView(makeTitleText(title))
        textCol.addView(makeDescText(desc))

        val badge = makeBadgeView().apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        row.addView(textCol)
        row.addView(badge)
        card.addView(row)
        return badge
    }

    private fun addSimpleActionRow(
        card: LinearLayout,
        title: String,
        desc: String,
        onClick: () -> Unit
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }
        textCol.addView(makeTitleText(title))
        textCol.addView(makeDescText(desc))

        val arrow = TextView(this).apply {
            text = "›"
            setTextColor(getColor(R.color.text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        }

        row.addView(textCol)
        row.addView(arrow)
        card.addView(row)
    }

    private fun createActionChipRow(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(8))
        }
    }

    private fun createActionChip(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setBackgroundResource(R.drawable.bg_chip)
            setTextColor(getColor(R.color.chip_text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(8)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeTitleText(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(getColor(R.color.text_primary))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
        setTypeface(null, Typeface.BOLD)
    }

    private fun makeDescText(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextColor(getColor(R.color.text_secondary))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setPadding(0, dp(2), 0, 0)
    }

    private fun makeBadgeView(): TextView = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        setTypeface(null, Typeface.BOLD)
        setPadding(dp(8), dp(2), dp(8), dp(2))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(5)
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val REQ_POST_NOTIFICATIONS = 1001
    }
}
