package com.elysium369.meet.ride.domain

object RideFareBidPolicy {
    const val CRC_STEP_MINOR = 300L
    const val CRC_MINIMUM_MINOR = 900L
    const val USD_STEP_MINOR = 100L
    const val USD_MINIMUM_MINOR = 180L // ₡900 using the existing ₡500/USD reference.
    const val CRC_PER_USD = 500L
    const val MAXIMUM_SUPPORTED_MINOR = Long.MAX_VALUE

    @Deprecated("Use stepMinor instead", replaceWith = ReplaceWith("stepMinor(currency)"))
    const val CRC_STEP = 300.0
    @Deprecated("Use minimumMinor instead", replaceWith = ReplaceWith("minimumMinor(currency)"))
    const val CRC_MINIMUM = 900.0
    @Deprecated("Use stepMinor instead", replaceWith = ReplaceWith("stepMinor(currency)"))
    const val USD_STEP = 1.0

    fun stepMinor(currency: String): Long =
        if (currency.equals("CRC", ignoreCase = true)) CRC_STEP_MINOR else USD_STEP_MINOR

    fun minimumMinor(currency: String): Long =
        if (currency.equals("USD", ignoreCase = true)) USD_MINIMUM_MINOR else CRC_MINIMUM_MINOR

    fun normalizeMinor(amountMinor: Long, currency: String): Long {
        return amountMinor.coerceIn(minimumMinor(currency), MAXIMUM_SUPPORTED_MINOR)
    }

    fun adjustMinor(amountMinor: Long, currency: String, direction: Int): Long {
        val step = stepMinor(currency)
        val delta = step * direction.coerceIn(-1, 1)
        val adjusted = when {
            delta > 0L && amountMinor > Long.MAX_VALUE - delta -> Long.MAX_VALUE
            delta < 0L && amountMinor < Long.MIN_VALUE - delta -> Long.MIN_VALUE
            else -> amountMinor + delta
        }
        return normalizeMinor(adjusted, currency)
    }

    /** Uses the same ₡500/USD display reference already used by the Costa Rica fare form. */
    fun convertCrcUsdMinor(amountMinor: Long, fromCurrency: String, toCurrency: String): Long {
        val from = fromCurrency.uppercase()
        val to = toCurrency.uppercase()
        if (from == to) return normalizeMinor(amountMinor, to)
        require((from == "CRC" && to == "USD") || (from == "USD" && to == "CRC")) {
            "Only CRC/USD conversion is available for this market"
        }
        val converted = if (from == "CRC") {
            // CRC minor units have no decimal places; USD minor units are cents.
            ceilDivide(amountMinor, CRC_PER_USD / 100L)
        } else {
            if (amountMinor > Long.MAX_VALUE / (CRC_PER_USD / 100L)) {
                Long.MAX_VALUE
            } else {
                amountMinor * (CRC_PER_USD / 100L)
            }
        }
        return normalizeMinor(converted, to)
    }

    private fun ceilDivide(numerator: Long, denominator: Long): Long {
        require(numerator >= 0L && denominator > 0L)
        if (numerator == 0L) return 0L
        return numerator / denominator + if (numerator % denominator == 0L) 0L else 1L
    }

    @Deprecated("Use stepMinor instead", replaceWith = ReplaceWith("stepMinor(currency)"))
    fun step(currency: String): Double =
        if (currency.equals("CRC", ignoreCase = true)) CRC_STEP else USD_STEP

    @Deprecated("Use normalizeMinor instead", replaceWith = ReplaceWith("normalizeMinor(amountMinor.toLong(), currency)"))
    fun normalize(amount: Double, currency: String): Double {
        require(amount.isFinite() && amount >= 0.0)
        // This legacy API receives major display units (for example USD dollars),
        // while minimumMinor is stored in currency minor units (USD cents).
        val minimumMajor = if (currency.equals("USD", ignoreCase = true)) {
            minimumMinor(currency) / 100.0
        } else {
            minimumMinor(currency).toDouble()
        }
        return amount.coerceAtLeast(minimumMajor)
    }

    @Deprecated("Use adjustMinor instead", replaceWith = ReplaceWith("adjustMinor(amountMinor.toLong(), currency, direction)"))
    fun adjust(amount: Double, currency: String, direction: Int): Double =
        normalize(amount + step(currency) * direction.coerceIn(-1, 1), currency)
}
