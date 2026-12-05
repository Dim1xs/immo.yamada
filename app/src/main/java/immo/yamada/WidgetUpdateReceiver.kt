package immo.yamada

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Small bridge that lets any installed app update the generic External widget.
 * The app sends an explicit broadcast with [EXTRA_TEXT] and/or [EXTRA_ICON].
 */
class WidgetUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_UPDATE) return
        val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
        val icon = intent.getStringExtra(EXTRA_ICON).orEmpty()
        if (text.isBlank() && icon.isEmpty()) return
        runCatching { WidgetSettings.updateExternal(context.applicationContext, text, icon) }
            .onFailure { Log.w("Lockery", "Could not apply an external widget update", it) }
    }

    companion object {
        const val ACTION_UPDATE = "immo.yamada.action.UPDATE_WIDGET"
        const val EXTRA_TEXT = "text"
        const val EXTRA_ICON = "icon"
    }
}
