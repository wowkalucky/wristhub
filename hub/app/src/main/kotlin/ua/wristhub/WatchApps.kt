package ua.wristhub

/** Watch micro-apps served by this hub. fingerprint = "<bundle>_<base64 of the watch signing public key>". */
data class WatchApp(val app: String, val pkg: String, val fingerprint: String)

object WatchApps {
    val all = listOf(
        WatchApp(
            app = "svitlo",
            pkg = "ua.wristhub.svitlo",
            fingerprint = "ua.wristhub.svitlo_BK2enD4kqdDburQOEFvfqEUk1zM53BW8lA8NlziLOHPJZUXwL+Ap232YgR6rCFDlK06uy31tW3C5WbJDU490tbY=",
        ),
    )
}
