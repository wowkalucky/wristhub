package ua.wristhub

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the hub after reboot / app update so the calendar keeps refreshing without opening the app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        SvitloWidget.updateAll(ctx) // alarms do not survive reboot: redraw and re-arm
        BoxesWidget.updateAll(ctx)
        if (PrefsSettingsStore(ctx).get() == null) return
        try {
            ctx.startForegroundService(Intent(ctx, HubService::class.java))
        } catch (e: Exception) {
            HubLog.add("boot start failed: ${e.message}")
        }
    }
}
