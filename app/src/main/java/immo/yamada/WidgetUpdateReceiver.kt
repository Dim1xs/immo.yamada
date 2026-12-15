package immo.yamada

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/**
 * Small bridge that lets any installed app update the generic External widget.
 * The app sends an explicit broadcast with [EXTRA_TEXT] and/or [EXTRA_ICON],
 * optionally with separate payloads for the two widget sizes:
 * 1x1 ([EXTRA_TEXT_1X1] / [EXTRA_ICON_1X1]) and 2x1 ([EXTRA_TEXT_2X1] /
 * [EXTRA_ICON_2X1]). Size-specific extras take precedence; the generic ones
 * remain as a fallback for older senders.
 *
 * Every External widget can be bound to one source app in Yamada, so several
 * apps can drive their own widget without overwriting each other. Widgets with
 * no source app accept updates from every sender.
 */
class WidgetUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_UPDATE) return
        val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
        val icon = intent.getStringExtra(EXTRA_ICON).orEmpty()
        val compact = externalContent(intent, EXTRA_TEXT_1X1, EXTRA_ICON_1X1)
        val wide = externalContent(intent, EXTRA_TEXT_2X1, EXTRA_ICON_2X1)
        if (text.isBlank() && icon.isEmpty() && compact == null && wide == null) return
        // Android 14+ only exposes the sender package when the app opts in with
        // BroadcastOptions.setShareIdentityEnabled(true), so accept an explicit
        // package extra as a fallback. A verified sender always wins.
        val source = senderPackage(context) ?: intent.getStringExtra(EXTRA_SOURCE)
        runCatching {
            WidgetSettings.updateExternal(
                context.applicationContext,
                text,
                icon,
                source,
                compact,
                wide,
            )
        }.onFailure { Log.w("Lockery", "Could not apply an external widget update", it) }
    }

    private fun externalContent(
        intent: Intent,
        textKey: String,
        iconKey: String,
    ): WidgetSettings.ExternalContent? {
        if (!intent.hasExtra(textKey) && !intent.hasExtra(iconKey)) return null
        return WidgetSettings.ExternalContent(
            text = intent.getStringExtra(textKey).orEmpty(),
            icon = intent.getStringExtra(iconKey).orEmpty(),
        )
    }

    /** Package that sent the broadcast, or null when it cannot be resolved. */
    private fun senderPackage(context: Context): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            sentFromPackage?.let { return it }
        }
        val uid = senderUid() ?: return null
        if (uid < 0) return null
        return context.packageManager.getPackagesForUid(uid)?.firstOrNull()
    }

    private fun senderUid(): Int? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            sentFromUid
        } else {
            // getSendingUid() is gone from the API 37 stubs, but it still
            // exists on Android 13 devices, so reach it reflectively there.
            runCatching {
                BroadcastReceiver::class.java.getMethod("getSendingUid").invoke(this) as Int
            }.getOrNull()
        }

    companion object {
        const val ACTION_UPDATE = "immo.yamada.action.UPDATE_WIDGET"
        const val EXTRA_TEXT = "text"
        const val EXTRA_ICON = "icon"
        const val EXTRA_SOURCE = "source"
        const val EXTRA_TEXT_1X1 = "text_1x1"
        const val EXTRA_ICON_1X1 = "icon_1x1"
        const val EXTRA_TEXT_2X1 = "text_2x1"
        const val EXTRA_ICON_2X1 = "icon_2x1"
    }
}
