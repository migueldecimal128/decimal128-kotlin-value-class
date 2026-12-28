// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// Exercises the public `Finance` API (over `Decimal128`). Same checks as the
// Core TestFinance, but through the wrapper, confirming it forwards correctly.
class TestFinanceWrapper {

    private fun dec(s: String): Decimal128 = Decimal128.parse(s)!!

    private fun check(label: String, expected: String, actual: Decimal128, tol: String = "1e-15") {
        val diff = actual.minus(dec(expected)).absoluteValue
        assertTrue(diff.isLessThanOrEqualTo(dec(tol)), "$label: expected $expected")
    }

    @Test
    fun finance() {
        val flows = listOf("-1000", "400", "500", "400").map { dec(it) }

        check("simpleInterest", "150", Finance.simpleInterest(dec("1000"), dec("0.05"), dec("3")))
        check("compoundInterest", "1628.894626777441406250", Finance.compoundInterest(dec("1000"), dec("0.05"), 10))
        check("effectiveAnnualRate", "0.12682503013196972066", Finance.effectiveAnnualRate(dec("0.12"), 12))

        check("mortgagePayment", "1199.10105030550478918292", Finance.mortgagePayment(dec("200000"), dec("0.005"), 360))
        check("mortgagePayment zero-rate", "1000", Finance.mortgagePayment(dec("12000"), dec("0"), 12))

        val sched = Finance.amortizationSchedule(dec("200000"), dec("0.005"), 360)
        check("amort row1 interest", "1000", sched[0].interest, "1e-10")
        check("amort final balance", "0", sched[sched.size - 1].balance, "0.01")

        check("presentValueAnnuity", "10621.6936288139243718", Finance.presentValueAnnuity(dec("500"), dec("0.01"), 24))
        check("futureValueAnnuity", "7867.2209929367732338", Finance.futureValueAnnuity(dec("200"), dec("0.005"), 36))

        check("npv r=0.10", "77.38542449286250939143", Finance.npv(dec("0.10"), flows))
        check("npv r=0.20", "-87.96296296296296296296", Finance.npv(dec("0.20"), flows))

        val irr = Finance.irr(flows)
        assertNotNull(irr, "IRR did not converge")
        check("irr", "0.14332259275356270085", irr)
        check("npv at irr", "0", Finance.npv(irr, flows), "1e-8")

        check("mirr", "0.13490286191516542854", Finance.mirr(flows, dec("0.10"), dec("0.12")))

        check("presentValue", "680.58319703375316322003", Finance.presentValue(dec("1000"), dec("0.08"), 5))
        check("futureValue", "751.8151294956800000", Finance.futureValue(dec("500"), dec("0.06"), 7))
        check("cagr", "0.07177346253629316421", Finance.cagr(dec("1000"), dec("2000"), 10))
    }
}
