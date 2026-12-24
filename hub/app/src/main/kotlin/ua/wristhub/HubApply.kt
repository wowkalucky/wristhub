package ua.wristhub

import android.content.Context
import android.content.Intent

/** What switching a micro-app on or off sets going — from the hub settings and from a restore. */
object HubApply {
    /** What switching an app on or off sets going right away. */
    fun applied(ctx: Context, key: String) {
        when (key) {
            "boxes" -> if (Lab.on(ctx, "boxes")) BoxesLinkService.start(ctx) else ctx.stopService(Intent(ctx, BoxesLinkService::class.java))
            // Every app: off — its background work stops (what is already stored or in a calendar stays); on — scheduled again.
            "remonty" -> { BuildLinkService.follow(ctx); if (Lab.on(ctx, "remonty")) RatesJob.schedule(ctx) else RatesJob.cancel(ctx) }
            "koshel" -> if (Lab.on(ctx, "koshel")) KoshelSync.schedule(ctx) else KoshelSync.cancel(ctx)
            "oseli" -> { if (Lab.on(ctx, "oseli")) OseliJob.schedule(ctx) else OseliJob.cancel(ctx); if (TarifyJob.wanted(ctx)) TarifyJob.schedule(ctx) else TarifyJob.cancel(ctx) }
            "kolesa" -> { if (Lab.on(ctx, "kolesa")) KolesaJob.schedule(ctx) else KolesaJob.cancel(ctx); if (TarifyJob.wanted(ctx)) TarifyJob.schedule(ctx) else TarifyJob.cancel(ctx) }
            // «Тарифи» prices also feed «Колеса» (home charging): their daily job runs while either is on.
            "tarify" -> if (TarifyJob.wanted(ctx)) TarifyJob.schedule(ctx) else TarifyJob.cancel(ctx)
            // WAKE relinks the watch (dropping the link when «Світло» is off); the hourly job follows the switch.
            "svitlo" -> {
                ctx.startService(Intent(ctx, HubService::class.java).setAction(HubService.ACTION_WAKE))
                if (Lab.on(ctx, "svitlo")) SvitloJob.schedule(ctx) else SvitloJob.cancel(ctx)
            }
        }
        KursyJob.schedule(ctx) // rates are needed while «Курси», «Будови» or «Колеса» are on
        Shortcuts.refreshLauncher(ctx)
    }
}
