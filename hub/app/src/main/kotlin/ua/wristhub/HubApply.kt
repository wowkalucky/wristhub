package ua.wristhub

import android.content.Context
import android.content.Intent

/** What switching a micro-app on or off sets going — from the hub settings and from a restore. */
object HubApply {
    /** What switching an app on or off sets going right away. */
    fun applied(ctx: Context, key: String) {
        when (key) {
            "tarify" -> if (TarifyJob.wanted(ctx)) TarifyJob.schedule(ctx) else TarifyJob.cancel(ctx)
            // WAKE relinks the watch (dropping the link when «Світло» is off); the hourly job follows the switch.
            "svitlo" -> {
                ctx.startService(Intent(ctx, HubService::class.java).setAction(HubService.ACTION_WAKE))
                if (Lab.on(ctx, "svitlo")) SvitloJob.schedule(ctx) else SvitloJob.cancel(ctx)
            }
        }
        KursyJob.schedule(ctx) // rates are fetched while «Курси» is on
        Shortcuts.refreshLauncher(ctx)
    }
}
