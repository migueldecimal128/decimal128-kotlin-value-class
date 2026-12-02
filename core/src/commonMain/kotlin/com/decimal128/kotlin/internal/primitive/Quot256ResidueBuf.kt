// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// JVM-family fill-in buffer (CrossPlatformArchitecture.md §6.4 / the §5a
// allocation rule): a mutable, reusable carrier for a 256-bit quotient magnitude
// paired with its classified residue. One instance is reused across the 1-6
// Barrett chunks of a single div_256_pow10_q256res call, so that loop allocates
// one buffer instead of a Quot256Residue (and a U256) per chunk — the same
// allocation collapse the Quot64Rem128 buffer gives the DIV3BY2 step loop.
//
// Value-struct ports (Swift/C/Rust/Go) have no allocation to remove: they keep
// the immutable, value-returned Quot256Residue and let the compiler scalarize the
// per-chunk aggregate, so this buffer is a JVM-family (Java/Kotlin) divergence.
class Quot256ResidueBuf(
    var quotDw0: Long,
    var quotDw1: Long,
    var quotDw2: Long,
    var quotDw3: Long,
    var residue: Int,
) {
    constructor() : this(0L, 0L, 0L, 0L, 0)
}
