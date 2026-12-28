// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import com.decimal128.kotlin.internal.core.d128_isNaN
import com.decimal128.kotlin.internal.finance.d128_amortizationSchedule_tte
import com.decimal128.kotlin.internal.finance.d128_cagr_tte
import com.decimal128.kotlin.internal.finance.d128_compoundInterest_tte
import com.decimal128.kotlin.internal.finance.d128_effectiveAnnualRate_tte
import com.decimal128.kotlin.internal.finance.d128_futureValueAnnuity_tte
import com.decimal128.kotlin.internal.finance.d128_futureValue_tte
import com.decimal128.kotlin.internal.finance.d128_irr_tte
import com.decimal128.kotlin.internal.finance.d128_mirr_tte
import com.decimal128.kotlin.internal.finance.d128_mortgagePayment_tte
import com.decimal128.kotlin.internal.finance.d128_npv_tte
import com.decimal128.kotlin.internal.finance.d128_presentValueAnnuity_tte
import com.decimal128.kotlin.internal.finance.d128_presentValue_tte
import com.decimal128.kotlin.internal.finance.d128_simpleInterest_tte

/** One row in an amortization schedule. */
@ConsistentCopyVisibility
data class AmortizationRow internal constructor(
    /** The 1-based payment period. */
    val period: Int,
    /** The fixed payment made this period. */
    val payment: Decimal128,
    /** The interest portion of this period's payment. */
    val interest: Decimal128,
    /** The principal portion of this period's payment. */
    val principalPaid: Decimal128,
    /** The remaining balance after this period's payment. */
    val balance: Decimal128,
)

/** Financial calculations built on `Decimal128` (IEEE 754-2019 decimal128). */
object Finance {

    private val DEFAULT_GUESS: Decimal128 = Decimal128.parse("0.1")!!
    private val DEFAULT_TOLERANCE: Decimal128 = Decimal128.parse("1e-10")!!

    /** Simple interest earned over `periods` periods: principal * rate * periods. */
    fun simpleInterest(principal: Decimal128, rate: Decimal128, periods: Decimal128): Decimal128 =
        d128_simpleInterest_tte(principal, rate, periods)

    /** Future value with compound interest: principal * (1 + rate)^numPeriods. */
    fun compoundInterest(principal: Decimal128, rate: Decimal128, numPeriods: Int): Decimal128 =
        d128_compoundInterest_tte(principal, rate, numPeriods)

    /** Effective annual rate: (1 + nominalRate / timesPerYear)^timesPerYear - 1. */
    fun effectiveAnnualRate(nominalRate: Decimal128, timesPerYear: Int): Decimal128 =
        d128_effectiveAnnualRate_tte(nominalRate, timesPerYear)

    /** Fixed-rate mortgage / annuity payment. `periodicRate` = 0 -> principal / numPayments. */
    fun mortgagePayment(principal: Decimal128, periodicRate: Decimal128, numPayments: Int): Decimal128 =
        d128_mortgagePayment_tte(principal, periodicRate, numPayments)

    /** Full amortization schedule -- one `AmortizationRow` per payment period. */
    fun amortizationSchedule(principal: Decimal128, periodicRate: Decimal128, numPayments: Int): List<AmortizationRow> =
        d128_amortizationSchedule_tte(principal, periodicRate, numPayments).map {
            AmortizationRow(it.period, it.payment, it.interest, it.principalPaid, it.balance)
        }

    /** Present value of an ordinary annuity. `periodicRate` = 0 -> payment * numPeriods. */
    fun presentValueAnnuity(payment: Decimal128, periodicRate: Decimal128, numPeriods: Int): Decimal128 =
        d128_presentValueAnnuity_tte(payment, periodicRate, numPeriods)

    /** Future value of an ordinary annuity. `periodicRate` = 0 -> payment * numPeriods. */
    fun futureValueAnnuity(payment: Decimal128, periodicRate: Decimal128, numPeriods: Int): Decimal128 =
        d128_futureValueAnnuity_tte(payment, periodicRate, numPeriods)

    /** Present value of a single future cash flow: futureValue / (1+rate)^numPeriods. */
    fun presentValue(futureValue: Decimal128, rate: Decimal128, numPeriods: Int): Decimal128 =
        d128_presentValue_tte(futureValue, rate, numPeriods)

    /** Future value of a single present cash flow: presentValue * (1+rate)^numPeriods. */
    fun futureValue(presentValue: Decimal128, rate: Decimal128, numPeriods: Int): Decimal128 =
        d128_futureValue_tte(presentValue, rate, numPeriods)

    /**
     * Compound annual growth rate: (futureValue/presentValue)^(1/numPeriods) - 1. `presentValue`
     * and `futureValue` must be positive.
     */
    fun cagr(presentValue: Decimal128, futureValue: Decimal128, numPeriods: Int): Decimal128 =
        d128_cagr_tte(presentValue, futureValue, numPeriods)

    /**
     * Net present value of `cashFlows` discounted at `rate`. `cashFlows[0]` is the immediate (t =
     * 0, undiscounted) flow.
     */
    fun npv(rate: Decimal128, cashFlows: List<Decimal128>): Decimal128 =
        d128_npv_tte(rate, cashFlows)

    /**
     * Internal rate of return -- the rate making NPV(cashFlows) = 0, via Newton-Raphson. Returns
     * `null` if it does not converge. Needs >= 2 cash flows.
     */
    fun irr(
        cashFlows: List<Decimal128>,
        guess: Decimal128 = DEFAULT_GUESS,
        tolerance: Decimal128 = DEFAULT_TOLERANCE,
        maxIter: Int = 200,
    ): Decimal128? {
        val result: Decimal128 = d128_irr_tte(cashFlows, guess, tolerance, maxIter)
        return if (d128_isNaN(result)) null else result
    }

    /**
     * Modified IRR -- positive flows reinvested at `reinvestRate`, negative flows discounted at
     * `financeRate`. Needs at least one negative cash flow.
     */
    fun mirr(cashFlows: List<Decimal128>, financeRate: Decimal128, reinvestRate: Decimal128): Decimal128 =
        d128_mirr_tte(cashFlows, financeRate, reinvestRate)
}
