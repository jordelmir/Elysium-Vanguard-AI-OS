package com.elysium369.meet.ride.domain

import com.elysium369.meet.core.money.CurrencyCode
import com.elysium369.meet.core.money.Money
import java.math.BigDecimal
import java.math.RoundingMode

/** Formatting and estimates for UI only; server projections remain authoritative. */
object RideFarePresentation {
    data class DriverEarningsEstimate(
        val grossMinor: Long,
        val platformCommissionMinor: Long,
        val netAfterPlatformCommissionMinor: Long,
        val currency: CurrencyCode,
    )

    /** Prefer canonical minor units; use the legacy major-unit value only for old Room rows. */
    fun storedFareMinor(canonicalMinor: Long, legacyMajor: Double, currency: String): Long? {
        val code = CurrencyCode.fromStringOrNull(currency) ?: return null
        if (canonicalMinor > 0L) return canonicalMinor
        if (!legacyMajor.isFinite() || legacyMajor <= 0.0) return null
        return runCatching {
            BigDecimal.valueOf(legacyMajor)
                .movePointRight(code.decimalPlaces)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
        }.getOrNull()?.takeIf { it > 0L }
    }

    fun formatStoredFare(canonicalMinor: Long, legacyMajor: Double, currency: String): String =
        storedFareMinor(canonicalMinor, legacyMajor, currency)?.let { formatMinor(it, currency) }
            ?: "Importe no disponible"

    fun formatFinalOrOffer(
        finalMinor: Long?,
        finalMajor: Double?,
        offerMinor: Long,
        offerMajor: Double,
        currency: String,
    ): String {
        val hasFinalAmount = (finalMinor ?: 0L) > 0L || (finalMajor ?: 0.0) > 0.0
        return if (hasFinalAmount) {
            formatStoredFare(finalMinor ?: 0L, finalMajor ?: 0.0, currency)
        } else {
            formatStoredFare(offerMinor, offerMajor, currency)
        }
    }

    fun formatMinor(amountMinor: Long, currency: String): String {
        val code = CurrencyCode.fromStringOrNull(currency) ?: return "Moneda no disponible"
        if (amountMinor < 0L) return "Importe no disponible"
        return Money(amountMinor, code).formatted()
    }

    fun majorUnitsFromMinor(amountMinor: Long, currency: String): Double? {
        val code = CurrencyCode.fromStringOrNull(currency) ?: return null
        if (amountMinor < 0L) return null
        return BigDecimal.valueOf(amountMinor)
            .movePointLeft(code.decimalPlaces)
            .toDouble()
    }

    fun minorFromMajor(majorUnits: Double, currency: String): Long? {
        val code = CurrencyCode.fromStringOrNull(currency) ?: return null
        if (!majorUnits.isFinite() || majorUnits <= 0.0) return null
        return runCatching {
            BigDecimal.valueOf(majorUnits)
                .movePointRight(code.decimalPlaces)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
        }.getOrNull()?.takeIf { it > 0L }
    }

    fun parseAmountInputToMinor(input: String, currency: String): Long? {
        val code = CurrencyCode.fromStringOrNull(currency) ?: return null
        val normalized = input.trim().replace(',', '.')
        if (normalized.isEmpty()) return null
        return runCatching {
            BigDecimal(normalized)
                .movePointRight(code.decimalPlaces)
                .setScale(0, RoundingMode.UNNECESSARY)
                .longValueExact()
        }.getOrNull()?.takeIf { it >= 0L }
    }

    fun amountInputFromMinor(amountMinor: Long, currency: String): String {
        val code = CurrencyCode.fromStringOrNull(currency) ?: return ""
        return BigDecimal.valueOf(amountMinor, code.decimalPlaces)
            .stripTrailingZeros()
            .toPlainString()
    }

    /** Estimates driver proceeds using the same 5% policy used by ride settlement. */
    fun estimateDriverEarnings(grossFareMinor: Long, currency: String): DriverEarningsEstimate? {
        val code = CurrencyCode.fromStringOrNull(currency) ?: return null
        if (grossFareMinor <= 0L) return null
        val gross = runCatching { AmountMinor.of(grossFareMinor) }.getOrNull() ?: return null
        val commission = runCatching {
            CommissionCalculator.calculate(gross, RideCommissionPolicy.platformRate).value
        }.getOrNull() ?: return null
        if (commission > grossFareMinor) return null
        return DriverEarningsEstimate(
            grossMinor = grossFareMinor,
            platformCommissionMinor = commission,
            netAfterPlatformCommissionMinor = grossFareMinor - commission,
            currency = code,
        )
    }
}
