// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.bigint

// Local unsigned less-than (was imported from the legacy decimal package);
// kept here so the BigInt oracle is self-contained.
internal fun unsignedLT(x: Long, y: Long): Boolean =
    (x xor Long.MIN_VALUE) < (y xor Long.MIN_VALUE)
