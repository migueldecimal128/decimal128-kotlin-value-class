// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.finance

import com.decimal128.kotlin.Decimal128

import com.decimal128.kotlin.internal.core.d128_abs
import com.decimal128.kotlin.internal.core.d128_add_tte
import com.decimal128.kotlin.internal.core.d128_divide_tte
import com.decimal128.kotlin.internal.core.d128_fromInt64
import com.decimal128.kotlin.internal.core.d128_isGreater
import com.decimal128.kotlin.internal.core.d128_isLess
import com.decimal128.kotlin.internal.core.d128_isZero
import com.decimal128.kotlin.internal.core.d128_multiply_tte
import com.decimal128.kotlin.internal.core.d128_negate
import com.decimal128.kotlin.internal.core.d128_parse
import com.decimal128.kotlin.internal.core.D128_QNAN0
import com.decimal128.kotlin.internal.core.D128_ZERO
import com.decimal128.kotlin.internal.core.d128_subtract_tte
import com.decimal128.kotlin.internal.math.d128_compound_tte
import com.decimal128.kotlin.internal.math.d128_rootn_tte
import com.decimal128.kotlin.internal.primitive.demand
import com.decimal128.kotlin.internal.primitive.verify

// Financial functions built on the decimal128 Core ops. They live in Core (not the
// wrapper) so every platform shares one byte-identical implementation. These are
// compositions of the IEEE primitives, not IEEE operations themselves, so they expose
// no rounding/flag ladder -- a single ties-to-even (_tte) form each. compound(x, n) is
// (1+x)^n (d128_compound); rootn is the integer root.

private val FIN_ONE = d128_fromInt64(1L)
private val FIN_ZERO = D128_ZERO
private val FIN_HALF_CENT = d128_parse("0.005")!!

// Simple interest earned over `periods` periods: principal * rate * periods.
internal fun d128_simpleInterest_tte(principal: Decimal128, rate: Decimal128, periods: Decimal128): Decimal128 {
    return d128_multiply_tte(d128_multiply_tte(principal, rate), periods)
}

// Future value with compound interest: principal * (1 + rate)^numPeriods.
internal fun d128_compoundInterest_tte(principal: Decimal128, rate: Decimal128, numPeriods: Int): Decimal128 {
    return d128_multiply_tte(principal, d128_compound_tte(rate, numPeriods))
}

// Effective annual rate: (1 + nominalRate / timesPerYear)^timesPerYear - 1.
internal fun d128_effectiveAnnualRate_tte(nominalRate: Decimal128, timesPerYear: Int): Decimal128 {
    val perPeriod = d128_divide_tte(nominalRate, d128_fromInt64(timesPerYear.toLong()))
    return d128_subtract_tte(d128_compound_tte(perPeriod, timesPerYear), FIN_ONE)
}

// Fixed-rate mortgage / annuity payment: PV * r * (1+r)^n / ((1+r)^n - 1).
// r = 0 -> PV / n (interest-free loan).
internal fun d128_mortgagePayment_tte(principal: Decimal128, periodicRate: Decimal128, numPayments: Int): Decimal128 {
    if (d128_isZero(periodicRate)) {
        return d128_divide_tte(principal, d128_fromInt64(numPayments.toLong()))
    }
    val factor = d128_compound_tte(periodicRate, numPayments) // (1+r)^n
    val num = d128_multiply_tte(d128_multiply_tte(principal, periodicRate), factor)
    val denom = d128_subtract_tte(factor, FIN_ONE)
    return d128_divide_tte(num, denom)
}

// Not a value class in this repo: 13 slots, over the 6-slot register-return limit
// (workorder KotlinValueClassWorkOrder.md §12.4).
internal data class AmortizationRow(
    val period: Int,
    val payment: Decimal128,
    val interest: Decimal128,
    val principalPaid: Decimal128,
    val balance: Decimal128
)

// Full amortization schedule -- one `AmortizationRow` per payment period. The
// final balance is clamped to exactly zero when its magnitude is below half a
// cent (fixed-payment rounding artifact).
internal fun d128_amortizationSchedule_tte(principal: Decimal128, periodicRate: Decimal128, numPayments: Int): List<AmortizationRow> {
    demand("amortizationSchedule: numPayments exceeds 100000", numPayments <= 100_000)
    val payment = d128_mortgagePayment_tte(principal, periodicRate, numPayments)
    val rows = ArrayList<AmortizationRow>(maxOf(0, numPayments))
    var balance = principal
    var p = 1
    while (p <= numPayments) {
        val interest = d128_multiply_tte(balance, periodicRate)
        val principalPaid = d128_subtract_tte(payment, interest)
        balance = d128_subtract_tte(balance, principalPaid)
        if (p == numPayments && d128_isLess(d128_abs(balance), FIN_HALF_CENT)) {
            balance = FIN_ZERO
        }
        rows.add(AmortizationRow(p, payment, interest, principalPaid, balance))
        p += 1
    }
    return rows
}

// Present value of an ordinary annuity: PMT * (1 - (1+r)^-n) / r. r = 0 -> PMT * n.
internal fun d128_presentValueAnnuity_tte(payment: Decimal128, periodicRate: Decimal128, numPeriods: Int): Decimal128 {
    if (d128_isZero(periodicRate)) {
        return d128_multiply_tte(payment, d128_fromInt64(numPeriods.toLong()))
    }
    val discount = d128_divide_tte(FIN_ONE, d128_compound_tte(periodicRate, numPeriods))
    val oneMinus = d128_subtract_tte(FIN_ONE, discount)
    return d128_divide_tte(d128_multiply_tte(payment, oneMinus), periodicRate)
}

// Future value of an ordinary annuity: PMT * ((1+r)^n - 1) / r. r = 0 -> PMT * n.
internal fun d128_futureValueAnnuity_tte(payment: Decimal128, periodicRate: Decimal128, numPeriods: Int): Decimal128 {
    if (d128_isZero(periodicRate)) {
        return d128_multiply_tte(payment, d128_fromInt64(numPeriods.toLong()))
    }
    val growth = d128_subtract_tte(d128_compound_tte(periodicRate, numPeriods), FIN_ONE)
    return d128_divide_tte(d128_multiply_tte(payment, growth), periodicRate)
}

// Present value of a single future cash flow: FV / (1+r)^n.
internal fun d128_presentValue_tte(futureValue: Decimal128, rate: Decimal128, numPeriods: Int): Decimal128 {
    return d128_divide_tte(futureValue, d128_compound_tte(rate, numPeriods))
}

// Future value of a single present cash flow: PV * (1+r)^n.
internal fun d128_futureValue_tte(presentValue: Decimal128, rate: Decimal128, numPeriods: Int): Decimal128 {
    return d128_multiply_tte(presentValue, d128_compound_tte(rate, numPeriods))
}

// Compound annual growth rate: (FV/PV)^(1/n) - 1. PV and FV must be positive.
internal fun d128_cagr_tte(presentValue: Decimal128, futureValue: Decimal128, numPeriods: Int): Decimal128 {
    verify("cagr: presentValue must be positive") { d128_isGreater(presentValue, FIN_ZERO) }
    verify("cagr: futureValue must be positive") { d128_isGreater(futureValue, FIN_ZERO) }
    val ratio = d128_divide_tte(futureValue, presentValue)
    return d128_subtract_tte(d128_rootn_tte(ratio, numPeriods), FIN_ONE)
}

// Net present value of `cashFlows` discounted at `rate`. `cashFlows[0]` is the
// immediate (t = 0, undiscounted) flow. NPV = sum CF_t / (1+rate)^t.
internal fun d128_npv_tte(rate: Decimal128, cashFlows: List<Decimal128>): Decimal128 {
    var result = FIN_ZERO
    var t = 0
    while (t < cashFlows.size) {
        val factor = d128_compound_tte(rate, t) // (1+rate)^t
        result = d128_add_tte(result, d128_divide_tte(cashFlows[t], factor))
        t += 1
    }
    return result
}

// Internal rate of return -- the rate making NPV(cashFlows) = 0, via
// Newton-Raphson with the analytic derivative. Returns NaN if the derivative
// vanishes or it fails to converge within `maxIter`. Needs >= 2 cash flows.
internal fun d128_irr_tte(cashFlows: List<Decimal128>, guess: Decimal128, tolerance: Decimal128, maxIter: Int): Decimal128 {
    verify("irr: need at least 2 cash flows") { cashFlows.size >= 2 }
    var rate = guess
    var iter = 0
    while (iter < maxIter) {
        var npvVal = FIN_ZERO
        var npvDeriv = FIN_ZERO
        var divisor = FIN_ONE
        val onePlusR = d128_add_tte(FIN_ONE, rate)
        var t = 0
        while (t < cashFlows.size) {
            val cf = cashFlows[t]
            npvVal = d128_add_tte(npvVal, d128_divide_tte(cf, divisor))
            if (t > 0) {
                // derivative term: -t * CF_t / (divisor * (1+r))
                val cfT = d128_multiply_tte(cf, d128_fromInt64(t.toLong()))
                val denom = d128_multiply_tte(divisor, onePlusR)
                npvDeriv = d128_subtract_tte(npvDeriv, d128_divide_tte(cfT, denom))
            }
            divisor = d128_multiply_tte(divisor, onePlusR)
            t += 1
        }
        if (d128_isZero(npvDeriv)) {
            return D128_QNAN0
        }
        val step = d128_divide_tte(npvVal, npvDeriv)
        rate = d128_subtract_tte(rate, step)
        if (d128_isLess(d128_abs(step), tolerance)) {
            return rate
        }
        iter += 1
    }
    return D128_QNAN0 // did not converge
}

// Modified IRR -- positive flows reinvested at `reinvestRate`, negative flows
// discounted at `financeRate`: (FV_pos / |PV_neg|)^(1/(n-1)) - 1. Needs at
// least one negative cash flow.
internal fun d128_mirr_tte(cashFlows: List<Decimal128>, financeRate: Decimal128, reinvestRate: Decimal128): Decimal128 {
    val n = cashFlows.size
    var pvNeg = FIN_ZERO
    var fvPos = FIN_ZERO
    var t = 0
    while (t < n) {
        val cf = cashFlows[t]
        if (d128_isLess(cf, FIN_ZERO)) {
            pvNeg = d128_add_tte(pvNeg, d128_divide_tte(cf, d128_compound_tte(financeRate, t)))
        } else if (d128_isGreater(cf, FIN_ZERO)) {
            fvPos = d128_add_tte(fvPos, d128_multiply_tte(cf, d128_compound_tte(reinvestRate, n - 1 - t)))
        }
        t += 1
    }
    verify("mirr: no negative cash flows found") { !d128_isZero(pvNeg) }
    val ratio = d128_divide_tte(fvPos, d128_negate(pvNeg))
    return d128_subtract_tte(d128_rootn_tte(ratio, n - 1), FIN_ONE)
}
