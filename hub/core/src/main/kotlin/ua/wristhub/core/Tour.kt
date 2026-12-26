package ua.wristhub.core

/**
 * A step of an app's guide: coach mark over the view tagged «tour:[target]» on its screen. [helpId] — the help section
 * «Детальніше →» opens. Steps whose view is not on the screen (no data yet, switched off) are skipped.
 */
data class TourStep(val target: String, val title: String, val body: String, val helpId: String)
