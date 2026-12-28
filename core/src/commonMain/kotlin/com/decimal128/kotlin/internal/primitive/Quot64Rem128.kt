// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Division result aggregate: 64-bit quotient paired with 128-bit remainder.
//
// Produced by the Moller-Granlund DIV3BY2 step
// (`divRem_q64r128_192x128x64_v_mg`): one quotient word, a < d remainder that
// can occupy the full 128 bits of the two-limb divisor.
//
// Stored as dword limbs (PrimitiveLayer.md D23): the field list -- names,
// types, declaration order (role-major, ascending) -- is the uniform
// cross-platform surface; constructors and typed accessors are
// platform-local spellings.
//
// Cross-platform shape (CrossPlatformArchitecture.md Section 5): Swift and C
// return this struct by value; decimal128-kotlin fills a caller-supplied mutable
// instance (fill-in, PrimitiveLayer.md Section 6.4). This repo: a value class,
// value-returned.
value class Quot64Rem128(val quotDw0: Long, val remDw0: Long, val remDw1: Long)
