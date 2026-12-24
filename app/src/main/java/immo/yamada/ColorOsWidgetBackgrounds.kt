package immo.yamada

import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.View
import immo.controlcentre.ControlCentreModule
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap

internal class ColorOsWidgetBackgrounds(
    private val pluginLoader: ClassLoader,
    private val module: XposedModule,
    private val hostContext: Context,
) {
    private val cardClient = Class.forName("com.nearme.instant.xcard.CardClient", false, pluginLoader)
    private val getClient = cardClient.getMethod("getInstance")
    private val delegator = cardClient.getDeclaredField("mService").apply { isAccessible = true }
    private val service = delegator.type.getDeclaredField("service").apply { isAccessible = true }
    private val views = WeakHashMap<WidgetCardView, Int>()
    private val engines = mutableMapOf<ClassLoader, Engine?>()
    private val activeTileMaterial by lazy {
        val loader = (module as? ControlCentreModule)?.panelClassLoader() ?: hostContext.classLoader
        runCatching { ActiveLogoMaterial(loader) }
            .onFailure { Log.d(TAG, "Active tile material unavailable", it) }
            .getOrNull()
    }
    private val windowBlur by lazy {
        if (hostContext.packageName == WidgetSettings.SYSTEM_UI) {
            runCatching { SystemWidgetBlur(hostContext) }
                .onFailure { Log.w(TAG, "SystemUI widget window blur unavailable", it) }
                .getOrNull()
        } else null
    }
    private val main = Handler(Looper.getMainLooper())
    private val strokeObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            if (observingStroke) main.postDelayed({ refresh() }, 850)
        }
    }
    private var observingStroke = false
    private var loggedSetupError = false
    private var loggedWindowBlur = false
    private var loggedWindowError = false

    fun track(view: WidgetCardView, colorId: Int) {
        views[view] = colorId
        if (observingStroke) return
        observingStroke = runCatching {
            hostContext.contentResolver.registerContentObserver(
                Settings.System.getUriFor("system_material_stroke_enable"), false, strokeObserver,
            )
        }.isSuccess
    }

    fun close() {
        if (observingStroke) {
            observingStroke = false
            hostContext.contentResolver.unregisterContentObserver(strokeObserver)
        }
        main.removeCallbacksAndMessages(null)
        views.clear()
    }

    fun refresh(colorId: Int? = null) {
        for ((view, id) in views.entries.map { it.key to it.value }) {
            if ((colorId == null || id == colorId) && view.isAttachedToWindow) view.invalidateBackground()
        }
    }

    fun colorModeMethod(): Method {
        val integer = Int::class.javaPrimitiveType!!
        val boolean = Boolean::class.javaPrimitiveType!!
        return Class.forName(
            "com.oplus.keyguard.style.widgets.container.controller.UxColorMasterController", false, pluginLoader,
        ).getDeclaredMethod(
            "updateUxColorMasterMode", integer, integer, boolean, integer, Bitmap::class.java, boolean, integer,
        )
    }

    fun createLogo(view: View, outline: Path): ActiveLogoMaterial.Surface? {
        if (hostContext.packageName != WidgetSettings.SYSTEM_UI) return null
        return runCatching { activeTileMaterial?.create(view, outline) }
            .onFailure { Log.d(TAG, "Could not attach the active tile shader to a widget logo", it) }
            .getOrNull()
    }

    fun create(view: View, mode: WidgetBackground, colorId: Int, isAod: Boolean): Drawable? {
        val stock = cardMaterial(view, mode, colorId, isAod)
        val material = stock?.drawable
        // A ColorOS 17 stock material can be applied as a view render effect, in which case the card
        // engine returns a transparent ColorDrawable by design. Keep it: it owns the glass tint,
        // the blur and the contour glow, so neither the flat-tint check nor the window blur may
        // replace it.
        val viewEffect = stock?.usesViewEffect == true
        val flatTint = !viewEffect && material is ColorDrawable &&
            (mode == WidgetBackground.BLUR || Color.alpha(material.color) < 255)
        // The ColorOS 17 blurred-window helper returns ColorDrawable(0) when the target view has
        // no ViewRootImpl/SurfaceControl yet, without attaching any effect. Treat that empty
        // placeholder as a failed material so the card retries instead of going fully transparent.
        val emptyTint = !viewEffect && material is ColorDrawable && Color.alpha(material.color) == 0
        if (!isAod && (material == null || flatTint)) {
            val nativeBlur = runCatching { windowBlur?.create(view) }.getOrElse {
                if (!loggedWindowError) {
                    loggedWindowError = true
                    Log.w(TAG, "Could not attach the SystemUI widget window blur", it)
                }
                null
            }
            if (nativeBlur != null) {
                if (!loggedWindowBlur) {
                    loggedWindowBlur = true
                    Log.i(TAG, "Widget background using SystemUI window blur")
                }
                return nativeBlur
            }
        }
        if (emptyTint) {
            Log.d(TAG, "$mode card material unavailable: transparent placeholder without a view effect")
            return null
        }
        return material
    }

    private fun cardMaterial(view: View, mode: WidgetBackground, colorId: Int, isAod: Boolean): Engine.Stock? {
        return runCatching {
            val client = getClient.invoke(null)
            val worker = delegator.get(client)?.let { service.get(it) } ?: return null
            val loader = worker.javaClass.classLoader ?: return null
            if (!engines.containsKey(loader)) {
                engines[loader] = null
                engines[loader] = Engine(loader, module)
            }
            val stock = engines[loader]?.background(view, colorId, isAod, mode == WidgetBackground.BLUR)
            if (stock != null) {
                Log.d(
                    TAG,
                    "$mode card background: ${stock.drawable.javaClass.simpleName} " +
                        "(colorId=$colorId, viewEffect=${stock.usesViewEffect})",
                )
            }
            stock
        }.getOrElse {
            if (!loggedSetupError) {
                loggedSetupError = true
                Log.w(TAG, "Could not create $mode background", it)
            }
            null
        }
    }

    private class Engine(loader: ClassLoader, module: XposedModule) {
        private val integer = Int::class.javaPrimitiveType!!
        private val boolean = Boolean::class.javaPrimitiveType!!
        private val float = Float::class.javaPrimitiveType!!

        /**
         * ColorOS 17 anchors stock card materials on the unobfuscated
         * `com.oplus.uxicon.colormaster.core.ColorMasterImpl`, so the effect helpers can be resolved
         * without hardcoding the obfuscated `card.apk` class names.
         */
        private val colorMaster = runCatching {
            Class.forName("com.oplus.uxicon.colormaster.core.ColorMasterImpl", false, loader)
        }.getOrNull()
        private val colorMasterGet = colorMaster?.let { runCatching { it.getMethod("b", integer) }.getOrNull() }
        private val colorMasterConfig = colorMasterGet?.returnType
        private val colorMasterReady = colorMasterConfig?.let { runCatching { it.getMethod("e") }.getOrNull() }
        private val colorMasterMode = colorMasterConfig?.let { runCatching { it.getMethod("b") }.getOrNull() }
        private val colorMasterHelpers = colorMasterConfig?.let { config ->
            // mode 1 -> o (MaterialEffectHelper: glass + contour glow)
            // mode 2 -> n (SingleClockEffectHelper)
            // mode 3 -> m (SingleWallpaperEffectHelper)
            // mode 4 -> l (InverseColorEffectHelper: inverse glass + contour glow)
            // other  -> p (NoneEffectHelper)
            listOf("l", "m", "n", "o", "p").map { name ->
                runCatching { config.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
            }.takeIf { fields -> fields.all { it != null } }?.map { it!! }
        }
        private val colorMasterBackgrounds = mutableMapOf<Class<*>, Method?>()
        private val colorMasterCrossBlur = mutableMapOf<Class<*>, Field?>()
        private var loggedColorMaster = false

        private val getEffect = runCatching {
            Class.forName("a.a.a.v110017.Ro0", false, loader).getMethod("c", integer)
        }.getOrNull()
        private val getBackground = runCatching {
            Class.forName("a.a.a.v110017.MG", false, loader)
                .getMethod("b", View::class.java, float, boolean)
        }.getOrNull()
        private val disableStroke = ThreadLocal<Boolean>()
        private val strokeHookInstalled = runCatching {
            val strokeEnabled = Class.forName("a.a.a.v110017.vT", false, loader)
                .getMethod("b", Context::class.java)
            val material = Class.forName("a.a.a.v110017.Ih", false, loader)
            val colorState = Class.forName("a.a.a.v110017.Sg", false, loader)
            module.hook(strokeEnabled).intercept { chain ->
                if (disableStroke.get() == true) false else chain.proceed()
            }
            module.deoptimize(material.getDeclaredMethod("d", colorState, boolean))
            module.deoptimize(material.getDeclaredMethod("f", colorState, boolean))
        }.onFailure { Log.w(TAG, "Could not resolve unoutlined ColorOS cards", it) }.isSuccess

        data class Stock(val drawable: Drawable, val usesViewEffect: Boolean)

        fun background(view: View, colorId: Int, isAod: Boolean, withoutStroke: Boolean): Stock? {
            // Blur intentionally keeps the outline-free legacy drawable; the ColorOS 17 glass with
            // its contour glow is the "stock" material.
            if (withoutStroke) return legacy(view, colorId, isAod, withoutStroke = true)
            return colorMaster(view, colorId, isAod) ?: legacy(view, colorId, isAod, withoutStroke = false)
        }

        private fun colorMaster(view: View, colorId: Int, isAod: Boolean): Stock? {
            val get = colorMasterGet ?: return null
            val ready = colorMasterReady ?: return null
            val mode = colorMasterMode ?: return null
            val helpers = colorMasterHelpers ?: return null
            return runCatching {
                val data = get.invoke(null, colorId) ?: return@runCatching null
                if (ready.invoke(data) != true) return@runCatching null
                val helper = when (mode.invoke(data) as Int) {
                    1 -> helpers[3].get(data)
                    2 -> helpers[2].get(data)
                    3 -> helpers[1].get(data)
                    4 -> helpers[0].get(data)
                    else -> helpers[4].get(data)
                } ?: return@runCatching null
                val method = backgroundMethod(helper.javaClass) ?: return@runCatching null
                val drawable = method.invoke(helper, view, 1f, isAod) as? Drawable ?: return@runCatching null
                val viewEffect = usesViewRenderEffect(helper)
                if (!loggedColorMaster) {
                    loggedColorMaster = true
                    Log.i(
                        TAG,
                        "Stock card material via ColorMaster (${helper.javaClass.simpleName}, viewEffect=$viewEffect)",
                    )
                }
                Stock(drawable, viewEffect)
            }.getOrNull()
        }

        private fun legacy(view: View, colorId: Int, isAod: Boolean, withoutStroke: Boolean): Stock? {
            val effectMethod = getEffect ?: return null
            val backgroundMethod = getBackground ?: return null
            return runCatching {
                val effect = effectMethod.invoke(null, colorId) ?: return@runCatching null
                val drawable = if (!withoutStroke) {
                    backgroundMethod.invoke(effect, view, 1f, isAod) as? Drawable
                } else {
                    if (!strokeHookInstalled) return@runCatching null
                    disableStroke.set(true)
                    try {
                        backgroundMethod.invoke(effect, view, 1f, isAod) as? Drawable
                    } finally {
                        disableStroke.remove()
                    }
                } ?: return@runCatching null
                Stock(drawable, usesViewEffect = false)
            }.getOrNull()
        }

        private fun backgroundMethod(type: Class<*>): Method? = synchronized(colorMasterBackgrounds) {
            colorMasterBackgrounds.getOrPut(type) {
                runCatching { type.getMethod("b", View::class.java, float, boolean) }.getOrNull()
            }
        }

        private fun usesViewRenderEffect(helper: Any): Boolean {
            val type = helper.javaClass
            val field = synchronized(colorMasterCrossBlur) {
                colorMasterCrossBlur.getOrPut(type) {
                    runCatching {
                        type.getDeclaredField("c").takeIf { it.type == boolean }?.apply { isAccessible = true }
                    }.getOrNull()
                }
            } ?: return false
            return runCatching { field.get(helper) as? Boolean == false }.getOrDefault(false)
        }
    }

    private companion object {
        const val TAG = "Lockery"
    }
}
