package immo.customizer

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import immo.controlcentre.PanelSettings
import immo.yamada.LockeryApplication
import immo.yamada.R
import immo.yamada.WidgetActivity
import immo.yamada.WidgetSettings
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Slider
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.window.WindowDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val settingsWrites = Dispatchers.IO.limitedParallelism(1)

open class CustomizerActivity : ComponentActivity() {
    private enum class Page { HOME, GRID, GRID_APPEARANCE, SETTINGS }
    private enum class Export(val title: Int, val incomplete: Int, val failed: Int) {
        REPORT(R.string.report_export, R.string.report_logs_unavailable, R.string.report_failed),
        APKS(R.string.apks_export, R.string.apks_incomplete, R.string.apks_failed),
    }
    private enum class Restart(val title: Int, val description: Int, val command: String) {
        SYSTEM_UI(
            R.string.restart_system_ui,
            R.string.restart_system_ui_help,
            "pid=\$(/system/bin/pidof -s ${WidgetSettings.SYSTEM_UI}) && kill -TERM \"\$pid\"",
        ),
        WALLPAPERS(
            R.string.restart_wallpapers,
            R.string.restart_wallpapers_help,
            "/system/bin/am force-stop --user current ${WidgetSettings.EDITOR}",
        ),
    }
    private val page by lazy {
        if (this is CustomizerDetailActivity) {
            Page.entries.firstOrNull { it.name == intent.getStringExtra("page") } ?: Page.HOME
        } else Page.HOME
    }

    private var gridEnabled by mutableStateOf(false)
    private var widgetCount by mutableIntStateOf(0)
    private var exporting by mutableStateOf<Export?>(null)
    private var restarting by mutableStateOf<Restart?>(null)
    private var standaloneGrid by mutableStateOf(false)
    private val moduleConnection get() = (application as LockeryApplication).moduleConnected
    private val version by lazy {
        packageManager.getPackageInfo(packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
            .versionName.orEmpty()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = isSystemInDarkTheme()
            val colors = remember(dark) { SettingsColors(dark) }
            COUITheme(colors = colors.scheme) {
                CustomizerScreen(colors)
            }
        }
        if (page == Page.HOME && savedInstanceState == null) openWidgetLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openWidgetLink(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshModules()
    }

    private fun refreshModules() {
        if (page != Page.HOME && page != Page.GRID) return
        lifecycleScope.launch {
            if (page == Page.HOME) {
                widgetCount = withContext(Dispatchers.IO) { WidgetSettings.instances(applicationContext).count { it.active } }
            }
            standaloneGrid = withContext(Dispatchers.IO) { PanelSettings.standaloneInstalled(applicationContext) }
        }
        gridEnabled = PanelSettings.configured(this)
    }

    private fun saveSetting(write: () -> Boolean, restore: () -> Unit) {
        lifecycleScope.launch {
            if (!withContext(settingsWrites + NonCancellable) { write() }) {
                restore()
                toast(R.string.customizer_save_error)
            }
        }
    }

    private fun openWidgetLink(intent: Intent?) {
        if (intent?.action == "immo.yamada.action.EDIT_WIDGETS") openWidgetEditor()
    }

    private fun openWidgetEditor() = startActivity(Intent(this, WidgetActivity::class.java))

    private fun export(kind: Export, includeLogs: Boolean = false) {
        if (exporting != null) return
        exporting = kind
        lifecycleScope.launch {
            try {
                val archive = withContext(Dispatchers.IO) {
                    when (kind) {
                        Export.REPORT -> BugReport.createDiagnostics(application as LockeryApplication, mapOf(
                            "Control centre grid enabled" to PanelSettings.configured(applicationContext).toString(),
                            "Lock screen widgets configured" to WidgetSettings.instances(applicationContext).count { it.active }.toString(),
                            "LSPosed preferences service connected" to moduleConnection.value.toString(),
                        ), includeLogs)
                        Export.APKS -> BugReport.createSystemApks(applicationContext)
                    }
                }
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, archive.uri)
                    clipData = ClipData.newRawUri("Yamada", archive.uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(send, getString(kind.title)))
                if (archive.incomplete) toast(kind.incomplete)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: ActivityNotFoundException) {
                toast(R.string.report_share_unavailable)
            } catch (_: Exception) {
                toast(kind.failed)
            } finally {
                exporting = null
            }
        }
    }

    private fun toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun restart(target: Restart) {
        if (restarting != null || exporting != null) return
        val wallpapers = if (target == Restart.WALLPAPERS) {
            Intent(Intent.ACTION_SET_WALLPAPER).setPackage(WidgetSettings.EDITOR)
        } else null
        if (wallpapers != null && wallpapers.resolveActivity(packageManager) == null) {
            toast(R.string.restart_wallpapers_unavailable)
            return
        }
        restarting = target
        lifecycleScope.launch {
            try {
                if (!withContext(Dispatchers.IO) { runRootCommand(target.command, 60) }) {
                    toast(R.string.restart_failed)
                } else if (wallpapers != null) {
                    startActivity(wallpapers)
                } else {
                    toast(R.string.restart_system_ui_started)
                }
            } catch (_: ActivityNotFoundException) {
                toast(R.string.restart_wallpapers_unavailable)
            } catch (_: SecurityException) {
                toast(R.string.restart_wallpapers_unavailable)
            } finally {
                restarting = null
            }
        }
    }

    private fun openDashboardLink(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            toast(R.string.dashboard_link_error)
        }
    }

    @Composable
    private fun CustomizerScreen(colors: SettingsColors) {
        var pages by rememberSaveable { mutableStateOf(arrayListOf(page)) }
        val stateHolder = rememberSaveableStateHolder()
        val current = pages.last()
        fun back() {
            if (pages.size > 1) pages = ArrayList(pages.dropLast(1)) else finish()
        }
        BackHandler(enabled = pages.size > 1, onBack = ::back)
        AnimatedContent(
            targetState = current,
            modifier = Modifier.fillMaxSize().clipToBounds(),
            transitionSpec = {
                val direction = if (initialState in pages) 1 else -1
                val duration = 235
                val motion = tween<IntOffset>(duration, easing = FastOutSlowInEasing)
                val enter = slideInHorizontally(motion) { direction * it / 12 } +
                    fadeIn(tween(duration, easing = FastOutSlowInEasing), initialAlpha = .15f)
                (enter togetherWith
                    slideOutHorizontally(motion) { -direction * it / 20 }).using(null)
            },
            label = "settings pages",
        ) { visible ->
            stateHolder.SaveableStateProvider(visible.name) {
                PageContent(colors, visible, active = visible == current, openPage = { next ->
                    if (visible == pages.last() && next != visible) pages = ArrayList(pages + next)
                }, onBack = ::back)
            }
        }
    }

    @Composable
    private fun PageContent(
        colors: SettingsColors, page: Page, active: Boolean, openPage: (Page) -> Unit, onBack: () -> Unit,
    ) {
        val connected by moduleConnection.collectAsState()
        val back = stringResource(R.string.customizer_back)
        if (page == Page.HOME) {
            YamadaDashboard(colors, active) { tab, dockSpace ->
                SettingsPage(
                    colors, stringResource(tab.label), back, onBack = null,
                    expandedTitle = tab == DashboardTab.MODULES, bottomOverlay = dockSpace,
                    headerEffect = if (tab == DashboardTab.HOME) SettingsHeaderEffect.NONE else SettingsHeaderEffect.FROSTED,
                    toolbarActions = {
                        if (tab == DashboardTab.HOME) {
                            IconButton(onClick = { openPage(Page.SETTINGS) }, material = true) {
                                Icon(
                                    painterResource(R.drawable.ic_dashboard_settings),
                                    contentDescription = stringResource(R.string.customizer_settings),
                                    modifier = Modifier.size(22.dp),
                                    tint = colors.primary,
                                )
                            }
                        }
                    },
                ) {
                    when (tab) {
                        DashboardTab.HOME -> HomeContent(colors, connected)
                        DashboardTab.MODULES -> ModulesContent(colors, connected, openPage)
                    }
                }
            }
            return
        }
        var includeLogs by rememberSaveable { mutableStateOf(true) }
        val title = stringResource(when (page) {
            Page.HOME -> R.string.customizer_home
            Page.GRID -> R.string.control_centre
            Page.GRID_APPEARANCE -> R.string.grid_appearance
            Page.SETTINGS -> R.string.customizer_settings
        })
        SettingsPage(colors, title, back, onBack = onBack) {
            when (page) {
                Page.HOME -> Unit
                Page.GRID -> {
                    var cascade by rememberSaveable { mutableIntStateOf(PanelSettings.configuredCascade(this@CustomizerActivity)) }
                    var wideFolders by rememberSaveable { mutableStateOf(PanelSettings.configuredWideFolders(this@CustomizerActivity)) }
                    var whiteWideTiles by rememberSaveable { mutableStateOf(PanelSettings.configuredWhiteWideTiles(this@CustomizerActivity)) }
                    SettingsGroup(colors) {
                        SettingsToggle(
                            stringResource(R.string.enable_grid), stringResource(R.string.enable_grid_help), gridEnabled,
                        ) { checked ->
                            gridEnabled = checked
                            saveSetting({ PanelSettings.setConfigured(applicationContext, checked) }) {
                                if (gridEnabled == checked) gridEnabled = PanelSettings.configured(applicationContext)
                            }
                        }
                    }
                    SettingsGroup(colors) {
                        SettingsRow(colors, stringResource(R.string.grid_appearance),
                            stringResource(R.string.grid_appearance_help),
                            onClick = { openPage(Page.GRID_APPEARANCE) })
                        SettingsDivider(colors)
                        SettingsToggle(stringResource(R.string.grid_wide_folders),
                            stringResource(R.string.grid_wide_folders_help), wideFolders) { checked ->
                            wideFolders = checked
                            saveSetting({ PanelSettings.setWideFolders(applicationContext, checked) }) {
                                if (wideFolders == checked) wideFolders = PanelSettings.configuredWideFolders(applicationContext)
                            }
                        }
                        SettingsDivider(colors)
                        SettingsToggle(stringResource(R.string.grid_white_wide_tiles),
                            stringResource(R.string.grid_white_wide_tiles_help), whiteWideTiles) { checked ->
                            whiteWideTiles = checked
                            saveSetting({ PanelSettings.setWhiteWideTiles(applicationContext, checked) }) {
                                if (whiteWideTiles == checked) whiteWideTiles = PanelSettings.configuredWhiteWideTiles(applicationContext)
                            }
                        }
                    }
                    SettingsGroup(colors) {
                        SettingsRow(colors, stringResource(R.string.grid_opening_cascade),
                            stringResource(R.string.grid_opening_cascade_value, cascade))
                        Slider(
                            value = cascade.toFloat(),
                            onValueChange = { cascade = it.roundToInt() },
                            onValueChangeFinished = {
                                val requested = cascade
                                saveSetting({ PanelSettings.setCascade(applicationContext, requested) }) {
                                    if (cascade == requested) cascade = PanelSettings.configuredCascade(applicationContext)
                                }
                            },
                            valueRange = 0f..200f,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
                        )
                    }
                    SettingsGroup(colors, stringResource(R.string.customizer_usage)) {
                        SettingsRow(colors, stringResource(R.string.grid_edit_title), stringResource(R.string.grid_edit_help))
                        SettingsDivider(colors)
                        SettingsRow(colors, stringResource(R.string.grid_resize_title), stringResource(R.string.grid_resize_help))
                        SettingsDivider(colors)
                        SettingsRow(colors, stringResource(R.string.grid_pages_title), stringResource(R.string.grid_pages_help))
                    }
                    if (!connected) SettingsNote(colors, stringResource(R.string.lsposed_help))
                    if (standaloneGrid && !gridEnabled) SettingsNote(colors, stringResource(R.string.grid_legacy_help))
                }
                Page.GRID_APPEARANCE -> GridAppearance(colors)
                Page.SETTINGS -> {
                    SettingsGroup(colors, stringResource(R.string.customizer_diagnostics)) {
                        SettingsRow(
                            colors, stringResource(Export.REPORT.title),
                            stringResource(if (exporting == Export.REPORT) R.string.report_exporting else R.string.report_contents),
                            enabled = exporting == null && restarting == null, onClick = { export(Export.REPORT, includeLogs) },
                        )
                        SettingsDivider(colors)
                        SettingsRow(
                            colors, stringResource(Export.APKS.title),
                            stringResource(if (exporting == Export.APKS) R.string.report_exporting else R.string.apks_contents),
                            enabled = exporting == null && restarting == null, onClick = { export(Export.APKS) },
                        )
                        SettingsDivider(colors)
                        SettingsToggle(
                            stringResource(R.string.report_include_logs), stringResource(R.string.report_logs_help),
                            includeLogs, enabled = exporting == null,
                        ) { includeLogs = it }
                    }
                    RestartSettings(colors)
                    SettingsGroup(colors, stringResource(R.string.customizer_about)) {
                        SettingsRow(
                            colors, "LSPosed",
                            summary = if (!connected) stringResource(R.string.lsposed_help) else null,
                            value = stringResource(if (connected) R.string.lsposed_connected else R.string.lsposed_disconnected),
                        )
                        SettingsDivider(colors)
                        SettingsRow(colors, stringResource(R.string.customizer_version), value = version)
                    }
                }
            }
        }
    }

    @Composable
    private fun GridAppearance(colors: SettingsColors) {
        var appearance by remember { mutableStateOf(PanelSettings.appearance(this)) }
        val numberFormat = remember(resources.configuration.locales[0]) {
            java.text.NumberFormat.getNumberInstance(resources.configuration.locales[0]).apply {
                maximumFractionDigits = 1
            }
        }
        fun save() {
            val requested = appearance
            saveSetting({ PanelSettings.setAppearance(applicationContext, requested) }) {
                if (appearance == requested) appearance = PanelSettings.appearance(applicationContext)
            }
        }
        SettingsGroup(colors, stringResource(R.string.grid_corners)) {
            listOf("1×1", "2×1", "1×2", "2×2", "4×1", "4×2").forEachIndexed { index, size ->
                if (index > 0) SettingsDivider(colors)
                val radius = appearance.radiusPercent(index)
                val value = if (radius < 0) {
                    stringResource(R.string.grid_system_radius)
                } else {
                    stringResource(
                        R.string.grid_radius_percent,
                        numberFormat.format(radius.toDouble()),
                    )
                }
                SettingsRow(colors, size, value = value)
                Slider(
                    value = if (radius < 0) -5f else radius, valueRange = -5f..100f,
                    steps = 20,
                    onValueChange = {
                        appearance = appearance.withRadiusPercent(index, (it / 5).roundToInt() * 5)
                    },
                    onValueChangeFinished = ::save,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
                )
            }
        }
        SettingsGroup(colors) {
            SettingsRow(colors, stringResource(R.string.grid_icon_scale),
                value = stringResource(R.string.grid_scale_percent, appearance.iconPercent()))
            Slider(
                value = appearance.iconPercent().toFloat(), valueRange = 75f..150f, steps = 14,
                onValueChange = {
                    appearance = PanelSettings.Appearance(appearance.radii(), (it / 5).roundToInt() * 5)
                },
                onValueChangeFinished = ::save,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
            )
        }
        SettingsGroup(colors) {
            SettingsRow(colors, stringResource(R.string.grid_reset_appearance), onClick = {
                val previous = appearance
                val defaults = PanelSettings.defaultAppearance()
                appearance = defaults
                saveSetting({ PanelSettings.resetAppearance(applicationContext) }) {
                    if (appearance == defaults) appearance = previous
                }
            })
        }
    }

    @Composable
    private fun RestartSettings(colors: SettingsColors) {
        var target by rememberSaveable { mutableStateOf(Restart.SYSTEM_UI) }
        var confirm by rememberSaveable { mutableStateOf(false) }
        SettingsGroup(colors, stringResource(R.string.restart_group)) {
            Restart.entries.forEachIndexed { index, item ->
                if (index > 0) SettingsDivider(colors)
                SettingsRow(
                    colors, stringResource(item.title),
                    stringResource(if (restarting == item) R.string.restart_in_progress else item.description),
                    enabled = restarting == null && exporting == null,
                    onClick = {
                        target = item
                        confirm = true
                    },
                )
            }
        }
        WindowDialog(
            show = confirm,
            title = stringResource(target.title),
            summary = stringResource(target.description),
            onDismissRequest = { confirm = false },
        ) {
            DialogButtonBar(
                negative = DialogButtonBarAction(stringResource(android.R.string.cancel)) { confirm = false },
                positive = DialogButtonBarAction(stringResource(R.string.restart_confirm)) {
                    confirm = false
                    restart(target)
                },
            )
        }
    }

    @Composable
    private fun HomeContent(colors: SettingsColors, connected: Boolean) {
        YamadaHero(version)
        SettingsGroup(colors) {
            SettingsRow(
                colors, "LSPosed",
                summary = if (!connected) stringResource(R.string.lsposed_help) else null,
                value = stringResource(if (connected) R.string.lsposed_connected else R.string.lsposed_disconnected),
            )
            SettingsDivider(colors)
            val model = Build.MODEL
            val device = if (model.startsWith(Build.MANUFACTURER, ignoreCase = true)) model
                else "${Build.MANUFACTURER} $model"
            SettingsRow(colors, stringResource(R.string.dashboard_device), value = device)
            SettingsDivider(colors)
            SettingsRow(colors, stringResource(R.string.dashboard_developer), value = "@immorgue")
            SettingsDivider(colors)
            SettingsRow(colors, stringResource(R.string.dashboard_telegram), onClick = {
                openDashboardLink("https://t.me/CherryPickIcons")
            })
            SettingsDivider(colors)
            SettingsRow(colors, stringResource(R.string.dashboard_donate), onClick = {
                openDashboardLink("https://pay.cloudtips.ru/p/e6230fb4")
            })
        }
    }

    @Composable
    private fun ModulesContent(colors: SettingsColors, connected: Boolean, openPage: (Page) -> Unit) {
        SettingsGroup(colors) {
            SettingsRow(
                colors, stringResource(R.string.control_centre), stringResource(R.string.control_centre_summary),
                icon = SettingsIcon.GRID, onClick = { openPage(Page.GRID) },
            )
            SettingsDivider(colors)
            SettingsRow(
                colors, stringResource(R.string.lock_screen_widgets),
                if (widgetCount > 0) pluralStringResource(R.plurals.widgets_configured, widgetCount, widgetCount)
                else stringResource(R.string.widgets_summary),
                icon = SettingsIcon.WIDGETS, onClick = ::openWidgetEditor,
            )
        }
        if (!connected) SettingsNote(colors, stringResource(R.string.lsposed_help))
    }
}

class CustomizerDetailActivity : CustomizerActivity()
