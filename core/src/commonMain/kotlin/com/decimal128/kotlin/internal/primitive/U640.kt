// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// The full 640-bit product of mulWide_640_320x320 as its (lo, hi) U320 halves
// (D48KotlinWorkOrder.md K-1; Swift returns the tuple (lo:, hi:)). For the tests
// and any non-hot caller: the recipmul kernel carries its 5x5 comba inline.
value class U640(val lo: U320, val hi: U320)
