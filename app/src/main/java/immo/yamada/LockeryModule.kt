package immo.yamada

import android.content.Context
import android.os.UserHandle
import android.util.Log
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.util.Collections
import java.util.WeakHashMap

class LockeryModule : XposedModule() {
    private lateinit var processName: String
    private val seenLoaders = Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>())

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        val host = param.packageName
        if (host != processName || host !in setOf(WidgetSettings.SYSTEM_UI, WidgetSettings.EDITOR)) return
        runCatching {
            // ColorOS obtains the plugin's class loader from its package context.
            val createPluginContext = Class.forName("android.app.ContextImpl").getDeclaredMethod(
                "createPackageContextAsUser", String::class.java, Int::class.javaPrimitiveType, UserHandle::class.java,
            )
            hook(createPluginContext).intercept { chain ->
                val original = chain.proceed()
                val flags = chain.getArg(1) as Int
                if (chain.getArg(0) == WIDGET_PLUGIN && flags and Context.CONTEXT_INCLUDE_CODE != 0) {
                    val hostContext = chain.thisObject as Context
                    (original as? Context)?.let { install(it, host, hostContext) }
                }
                original
            }
            log(Log.INFO, TAG, "Waiting for the widget plugin in $host")
        }.onFailure { logFailure("Could not observe the widget plugin in $host", it) }
    }

    @Synchronized
    private fun install(pluginContext: Context, host: String, context: Context) {
        val loader = pluginContext.classLoader
        if (!seenLoaders.add(loader)) return
        runCatching {
            ColorOsWidgets(pluginContext, host, context.applicationContext ?: context).install(this)
        }.onSuccess {
            log(Log.INFO, TAG, "Lockery widget bridge installed in $host")
        }.onFailure {
            seenLoaders.remove(loader)
            logFailure("Unsupported widget plugin in $host", it)
        }
    }

    private fun logFailure(message: String, failure: Throwable) {
        log(Log.WARN, TAG, "$message: $failure")
        Log.w(TAG, message, failure)
    }

    private companion object {
        const val TAG = "Lockery"
        const val WIDGET_PLUGIN = "com.oplus.keyguard.style.widgets"
    }
}

