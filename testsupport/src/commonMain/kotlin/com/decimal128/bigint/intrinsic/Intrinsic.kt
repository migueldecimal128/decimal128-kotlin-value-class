// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.bigint.intrinsic

// High 64 bits of the unsigned 64x64 product. Kept independent of the
// primitive layer under test (an oracle must not share an implementation
// with the code it verifies): JVM uses the JDK intrinsic, Native a
// self-contained decomposition.
expect fun unsignedMulHi(x: Long, y: Long): Long

fun unsignedMulHi(x: ULong, y: ULong): ULong =
    unsignedMulHi(x.toLong(), y.toLong()).toULong()
