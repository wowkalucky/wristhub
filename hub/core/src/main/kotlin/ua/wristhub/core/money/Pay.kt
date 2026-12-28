package ua.wristhub.core.money

import kotlinx.serialization.Serializable

/**
 * «Чим оплачено» on an app record. CARD — a duplicate of a bank operation (it only adds analytics); CASH — a refinement of
 * cash withdrawn; WALLET — paid from a prepaid wallet whose top-up was the spending. null — not said: counted as before.
 */
@Serializable enum class Pay { CARD, CASH, WALLET }
