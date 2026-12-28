// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.primitive

// Shared read-only power-of-ten tables (PrimitiveLayer.md Section 4.5, D16):
// 10^0..10^38 as 128-bit entries, 10^39..10^77 as 256-bit entries, and 5^0..5^13. Core
// reads only the dword surface (pow10_128_dw0/_dw1, pow10_256_dw0..3, pow5_64);
// Primitive composes whole values from those accessors. Every index is masked
// (POW10_BCE and its siblings), so each read is provably in bounds. The values are the
// same in every port; the storage layout is platform-local.
//
// In Kotlin: flat LongArray limb tables, lo first (D23), generated from BigInteger as
// literals; Kotlin range-checks hex Long literals, so the 128/256-bit limbs use the
// uL.toLong() bit-pattern form. POW10 is one 256-long store: (lo, hi) pairs at
// (p shl 1) for 10^0..10^38, (dw0..dw3) quads at 78 + ((p-39) shl 2) for
// 10^39..10^77; 22 longs of tail padding round it up to 256, so and 0xFF (POW10_BCE)
// proves any limb index in bounds.

// Whole-table BCE mask: the store is 256 longs, so masking any limb index with
// 0xFF proves 0 <= idx < 256 to the optimizer. Valid indices never exceed 233,
// so the mask is a no-op on every in-contract access.
const val POW10_BCE: Int = 0xFF

// Offset (in longs) where the 4-limb (U256) region begins: 39 two-limb pairs.
const val POW10_QUAD_BASE: Int = 78

// Offset (in longs) of the POW5_64 region (5^0..5^13) folded into the POW10
// tail: Region B ends at 233, so POW5 occupies 234..247.
const val POW5_64_BASE: Int = 234

// One consolidated store. Region A: 10^0..10^38 as U128 (lo, hi) pairs.
// Region B: 10^39..10^77 as U256 (dw0..dw3) quads. Tail: POW5_64 (5^0..5^13)
// at offsets 234..247, then 8 zero pads to 256 for the `and 0xFF` BCE mask.
internal val POW10: LongArray = longArrayOf(
    // --- Region A: 10^0 .. 10^38 as U128 (lo, hi) pairs, offset (p shl 1) ---
    0x0000000000000001uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^0
    0x000000000000000AuL.toLong(), 0x0000000000000000uL.toLong(),  // 10^1
    0x0000000000000064uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^2
    0x00000000000003E8uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^3
    0x0000000000002710uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^4
    0x00000000000186A0uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^5
    0x00000000000F4240uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^6
    0x0000000000989680uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^7
    0x0000000005F5E100uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^8
    0x000000003B9ACA00uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^9
    0x00000002540BE400uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^10
    0x000000174876E800uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^11
    0x000000E8D4A51000uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^12
    0x000009184E72A000uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^13
    0x00005AF3107A4000uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^14
    0x00038D7EA4C68000uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^15
    0x002386F26FC10000uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^16
    0x016345785D8A0000uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^17
    0x0DE0B6B3A7640000uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^18
    0x8AC7230489E80000uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^19
    0x6BC75E2D63100000uL.toLong(), 0x0000000000000005uL.toLong(),  // 10^20
    0x35C9ADC5DEA00000uL.toLong(), 0x0000000000000036uL.toLong(),  // 10^21
    0x19E0C9BAB2400000uL.toLong(), 0x000000000000021EuL.toLong(),  // 10^22
    0x02C7E14AF6800000uL.toLong(), 0x000000000000152DuL.toLong(),  // 10^23
    0x1BCECCEDA1000000uL.toLong(), 0x000000000000D3C2uL.toLong(),  // 10^24
    0x161401484A000000uL.toLong(), 0x0000000000084595uL.toLong(),  // 10^25
    0xDCC80CD2E4000000uL.toLong(), 0x000000000052B7D2uL.toLong(),  // 10^26
    0x9FD0803CE8000000uL.toLong(), 0x00000000033B2E3CuL.toLong(),  // 10^27
    0x3E25026110000000uL.toLong(), 0x00000000204FCE5EuL.toLong(),  // 10^28
    0x6D7217CAA0000000uL.toLong(), 0x00000001431E0FAEuL.toLong(),  // 10^29
    0x4674EDEA40000000uL.toLong(), 0x0000000C9F2C9CD0uL.toLong(),  // 10^30
    0xC0914B2680000000uL.toLong(), 0x0000007E37BE2022uL.toLong(),  // 10^31
    0x85ACEF8100000000uL.toLong(), 0x000004EE2D6D415BuL.toLong(),  // 10^32
    0x38C15B0A00000000uL.toLong(), 0x0000314DC6448D93uL.toLong(),  // 10^33
    0x378D8E6400000000uL.toLong(), 0x0001ED09BEAD87C0uL.toLong(),  // 10^34
    0x2B878FE800000000uL.toLong(), 0x0013426172C74D82uL.toLong(),  // 10^35
    0xB34B9F1000000000uL.toLong(), 0x00C097CE7BC90715uL.toLong(),  // 10^36
    0x00F436A000000000uL.toLong(), 0x0785EE10D5DA46D9uL.toLong(),  // 10^37
    0x098A224000000000uL.toLong(), 0x4B3B4CA85A86C47AuL.toLong(),  // 10^38
    // --- Region B: 10^39 .. 10^77 as U256 (dw0..dw3) quads, offset 78 + ((p-39) shl 2) ---
    0x5F65568000000000uL.toLong(), 0xF050FE938943ACC4uL.toLong(), 0x0000000000000002uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^39
    0xB9F5610000000000uL.toLong(), 0x6329F1C35CA4BFABuL.toLong(), 0x000000000000001DuL.toLong(), 0x0000000000000000uL.toLong(),  // 10^40
    0x4395CA0000000000uL.toLong(), 0xDFA371A19E6F7CB5uL.toLong(), 0x0000000000000125uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^41
    0xA3D9E40000000000uL.toLong(), 0xBC627050305ADF14uL.toLong(), 0x0000000000000B7AuL.toLong(), 0x0000000000000000uL.toLong(),  // 10^42
    0x6682E80000000000uL.toLong(), 0x5BD86321E38CB6CEuL.toLong(), 0x00000000000072CBuL.toLong(), 0x0000000000000000uL.toLong(),  // 10^43
    0x011D100000000000uL.toLong(), 0x9673DF52E37F2410uL.toLong(), 0x0000000000047BF1uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^44
    0x0B22A00000000000uL.toLong(), 0xE086B93CE2F768A0uL.toLong(), 0x00000000002CD76FuL.toLong(), 0x0000000000000000uL.toLong(),  // 10^45
    0x6F5A400000000000uL.toLong(), 0xC5433C60DDAA1640uL.toLong(), 0x0000000001C06A5EuL.toLong(), 0x0000000000000000uL.toLong(),  // 10^46
    0x5986800000000000uL.toLong(), 0xB4A05BC8A8A4DE84uL.toLong(), 0x00000000118427B3uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^47
    0x7F41000000000000uL.toLong(), 0x0E4395D69670B12BuL.toLong(), 0x00000000AF298D05uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^48
    0xF88A000000000000uL.toLong(), 0x8EA3DA61E066EBB2uL.toLong(), 0x00000006D79F8232uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^49
    0xB564000000000000uL.toLong(), 0x926687D2C40534FDuL.toLong(), 0x000000446C3B15F9uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^50
    0x15E8000000000000uL.toLong(), 0xB8014E3BA83411E9uL.toLong(), 0x000002AC3A4EDBBFuL.toLong(), 0x0000000000000000uL.toLong(),  // 10^51
    0xDB10000000000000uL.toLong(), 0x300D0E549208B31AuL.toLong(), 0x00001ABA4714957DuL.toLong(), 0x0000000000000000uL.toLong(),  // 10^52
    0x8EA0000000000000uL.toLong(), 0xE0828F4DB456FF0CuL.toLong(), 0x00010B46C6CDD6E3uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^53
    0x9240000000000000uL.toLong(), 0xC51999090B65F67DuL.toLong(), 0x000A70C3C40A64E6uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^54
    0xB680000000000000uL.toLong(), 0xB2FFFA5A71FBA0E7uL.toLong(), 0x006867A5A867F103uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^55
    0x2100000000000000uL.toLong(), 0xFDFFC78873D4490DuL.toLong(), 0x04140C78940F6A24uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^56
    0x4A00000000000000uL.toLong(), 0xEBFDCB54864ADA83uL.toLong(), 0x28C87CB5C89A2571uL.toLong(), 0x0000000000000000uL.toLong(),  // 10^57
    0xE400000000000000uL.toLong(), 0x37E9F14D3EEC8920uL.toLong(), 0x97D4DF19D6057673uL.toLong(), 0x0000000000000001uL.toLong(),  // 10^58
    0xE800000000000000uL.toLong(), 0x2F236D04753D5B48uL.toLong(), 0xEE50B7025C36A080uL.toLong(), 0x000000000000000FuL.toLong(),  // 10^59
    0x1000000000000000uL.toLong(), 0xD762422C946590D9uL.toLong(), 0x4F2726179A224501uL.toLong(), 0x000000000000009FuL.toLong(),  // 10^60
    0xA000000000000000uL.toLong(), 0x69D695BDCBF7A87AuL.toLong(), 0x17877CEC0556B212uL.toLong(), 0x0000000000000639uL.toLong(),  // 10^61
    0x4000000000000000uL.toLong(), 0x2261D969F7AC94CAuL.toLong(), 0xEB4AE1383562F4B8uL.toLong(), 0x0000000000003E3AuL.toLong(),  // 10^62
    0x8000000000000000uL.toLong(), 0x57D27E23ACBDCFE6uL.toLong(), 0x30ECCC3215DD8F31uL.toLong(), 0x0000000000026E4DuL.toLong(),  // 10^63
    0x0000000000000000uL.toLong(), 0x6E38ED64BF6A1F01uL.toLong(), 0xE93FF9F4DAA797EDuL.toLong(), 0x0000000000184F03uL.toLong(),  // 10^64
    0x0000000000000000uL.toLong(), 0x4E3945EF7A25360AuL.toLong(), 0x1C7FC3908A8BEF46uL.toLong(), 0x0000000000F31627uL.toLong(),  // 10^65
    0x0000000000000000uL.toLong(), 0x0E3CBB5AC5741C64uL.toLong(), 0x1CFDA3A5697758BFuL.toLong(), 0x00000000097EDD87uL.toLong(),  // 10^66
    0x0000000000000000uL.toLong(), 0x8E5F518BB6891BE8uL.toLong(), 0x21E864761EA97776uL.toLong(), 0x000000005EF4A747uL.toLong(),  // 10^67
    0x0000000000000000uL.toLong(), 0x8FB92F75215B1710uL.toLong(), 0x5313EC9D329EAAA1uL.toLong(), 0x00000003B58E88C7uL.toLong(),  // 10^68
    0x0000000000000000uL.toLong(), 0x9D3BDA934D8EE6A0uL.toLong(), 0x3EC73E23FA32AA4FuL.toLong(), 0x00000025179157C9uL.toLong(),  // 10^69
    0x0000000000000000uL.toLong(), 0x245689C107950240uL.toLong(), 0x73C86D67C5FAA71CuL.toLong(), 0x00000172EBAD6DDCuL.toLong(),  // 10^70
    0x0000000000000000uL.toLong(), 0x6B61618A4BD21680uL.toLong(), 0x85D4460DBBCA8719uL.toLong(), 0x00000E7D34C64A9CuL.toLong(),  // 10^71
    0x0000000000000000uL.toLong(), 0x31CDCF66F634E100uL.toLong(), 0x3A4ABC8955E946FEuL.toLong(), 0x000090E40FBEEA1DuL.toLong(),  // 10^72
    0x0000000000000000uL.toLong(), 0xF20A1A059E10CA00uL.toLong(), 0x46EB5D5D5B1CC5EDuL.toLong(), 0x0005A8E89D752524uL.toLong(),  // 10^73
    0x0000000000000000uL.toLong(), 0x746504382CA7E400uL.toLong(), 0xC531A5A58F1FBB4BuL.toLong(), 0x003899162693736AuL.toLong(),  // 10^74
    0x0000000000000000uL.toLong(), 0x8BF22A31BE8EE800uL.toLong(), 0xB3F07877973D50F2uL.toLong(), 0x0235FADD81C2822BuL.toLong(),  // 10^75
    0x0000000000000000uL.toLong(), 0x7775A5F171951000uL.toLong(), 0x0764B4ABE8652979uL.toLong(), 0x161BCCA7119915B5uL.toLong(),  // 10^76
    0x0000000000000000uL.toLong(), 0xAA987B6E6FD2A000uL.toLong(), 0x49EF0EB713F39EBEuL.toLong(), 0xDD15FE86AFFAD912uL.toLong(),  // 10^77
    // --- Tail: POW5_64 (5^0..5^13) at offsets 234..247 (POW5_64_BASE = 234),
    //     then 8 zero pads to 256. Folded in so 5^p reads share the `and 0xFF`
    //     BCE mask. All values < 2^31, so the Long sign bit is always clear. ---
    1L, 5L, 25L, 125L,  // 5^0..5^3
    625L, 3125L, 15625L, 78125L,  // 5^4..5^7
    390625L, 1953125L, 9765625L, 48828125L,  // 5^8..5^11
    244140625L, 1220703125L,  // 5^12..5^13
    0L, 0L, 0L, 0L,  // (padding)
    0L, 0L, 0L, 0L,  // (padding)
)

// Largest pow10/pow5 covered by the Barrett mu table (D20).
const val BARRETT_POW10_MAX: Int = 13

// mu[i] = floor(2^64 / 5^i) for i in 1..13; index 0 unused (D20).
val BARRETT_POW5_MU: LongArray = longArrayOf(
    0L,  // i = 0 (unused)
    3689348814741910323L,  // i = 1
    737869762948382064L,  // i = 2
    147573952589676412L,  // i = 3
    29514790517935282L,  // i = 4
    5902958103587056L,  // i = 5
    1180591620717411L,  // i = 6
    236118324143482L,  // i = 7
    47223664828696L,  // i = 8
    9444732965739L,  // i = 9
    1888946593147L,  // i = 10
    377789318629L,  // i = 11
    75557863725L,  // i = 12
    15111572745L,  // i = 13
)

// The low-54-bit mask (the coeffHi49 + qExp/sign packing helper); mirrors the
// Java primitive's MASK54L.
const val MASK54L: Long = 0x003F_FFFF_FFFF_FFFFL

// Region A -- 10^p (p <= 38), read as its (lo, hi) Long dwords for the
// core-facing surface. The index is masked with POW10_BCE so the read is
// provably in-bounds (BCE); for in-contract p the mask is a no-op.
fun pow10_128_dw0(p: Int): Long {
    // Stored as a (lo, hi) pair at flat offset (p shl 1). The cross-platform sweep
    // settled on this seam so Core source is byte-identical across languages.
    verify("") { p <= 38 }
    return POW10[(p shl 1) and POW10_BCE]
}

fun pow10_128_dw1(p: Int): Long {
    verify("") { p <= 38 }
    return POW10[((p shl 1) or 1) and POW10_BCE]
}

// Storage: a (dw0..dw3) quad at flat offset POW10_QUAD_BASE + (i shl 2); the final
// index is masked with POW10_BCE (no-op for in-contract i).

// Region B -- 10^(39+i) as its four dwords dw0..dw3, ascending. `i` is the
// 0-based index into the region (i = p - 39), so core call sites need no edits.
fun pow10_256_dw0(i: Int): Long {
    return POW10[(POW10_QUAD_BASE + (i shl 2)) and POW10_BCE]
}

fun pow10_256_dw1(i: Int): Long {
    return POW10[(POW10_QUAD_BASE + (i shl 2) + 1) and POW10_BCE]
}

fun pow10_256_dw2(i: Int): Long {
    return POW10[(POW10_QUAD_BASE + (i shl 2) + 2) and POW10_BCE]
}

fun pow10_256_dw3(i: Int): Long {
    return POW10[(POW10_QUAD_BASE + (i shl 2) + 3) and POW10_BCE]
}

// POW5_64 region -- 5^p (p <= 13) as a single Long limb (5^13 < 2^31, so the
// sign bit is always clear).
fun pow5_64(p: Int): Long {
    // Stored at flat offset POW5_64_BASE + p, folded into the POW10 tail so the read
    // shares the and 0xFF BCE mask.
    verify("") { p <= 13 }
    return POW10[(POW5_64_BASE + p) and POW10_BCE]
}

// Whole-value read of table ENTRY e as a U128. Region-A entries are 10^e;
// Region-B entries are the lo128/hi128 halves of 10^(39 + (e - 39)/2).
fun pow10U128(p: Int): U128 {
    return U128(pow10_128_dw0(p), pow10_128_dw1(p))
}

// The FNZ/canonical coefficient bound predicates over 10^34, the seam form of
// Core's `coeff < 10^34` / `coeff >= 10^34`. Naming follows isZero_bool_128. Non-verify Core reads the dword
// surface, so the body does too. No fixed _38 pair was added: the general
// cmp_int_128x128_pow10 (below) serves the 10^38 and variable-power compares (D40).
fun isLt_pow10_34_bool_128(dw0: Long, dw1: Long): Boolean {
    return cmp_int_128x128(dw0, dw1, pow10_128_dw0(34), pow10_128_dw1(34)) < 0
}

fun isGe_pow10_34_bool_128(dw0: Long, dw1: Long): Boolean {
    return cmp_int_128x128(dw0, dw1, pow10_128_dw0(34), pow10_128_dw1(34)) >= 0
}

// Core's `cmp(coeff, 10^p)` against the POW10 table, with both dword lookups
// folded into the Primitive layer so Core carries no table reads. Returns the
// cmp_int_128x128 sign code (<0 / 0 / >0); Core applies the relational test.
fun cmp_int_128x128_pow10(dw0: Long, dw1: Long, p: Int): Int {
    return cmp_int_128x128(dw0, dw1, pow10_128_dw0(p), pow10_128_dw1(p))
}

// The ties-to-even kernels' reciprocals of 10^j (FinalizeTte): RECIP10_128_M[(j shl 1)+0..1] is m = floor(2^(128+s) / 10^j), lo/hi dwords, for j in
// [1, 76]; RECIP10_128_S[j] is its s. Index 0 and the padding are unused; every index is
// masked, so each read is provably in bounds.
private val RECIP10_128_M: LongArray = longArrayOf(
    0L, 0L, -7378697629483820647L, 1844674407370955161L,
    2951479051793528258L, 184467440737095516L, -1328165573307087717L, 147573952589676412L,
    -5814413732033250670L, 236118324143482260L, -8340879800368510859L, 188894659314785808L,
    -2983355025552898364L, 151115727451828646L, -1084019226142727059L, 241785163922925834L,
    -867215380914181648L, 193428131138340667L, 6684925324752475328L, 154742504910672534L,
    -372165924621770444L, 247588007857076054L, -297732739697416355L, 198070406285660843L,
    3451162622983977239L, 158456325028528675L, 5521860196774363582L, 253530120045645880L,
    4417488157419490866L, 202824096036516704L, 7223339340677503016L, 162259276829213363L,
    7867994130342094502L, 259614842926741381L, 2605046489531765279L, 207691874341393105L,
    2084037191625412223L, 166153499473114484L, -7733586937625071413L, 265845599156983174L,
    -6186869550100057130L, 212676479325586539L, -4949495640080045704L, 170141183460469231L,
    -4229844209386162804L, 272225893536750770L, -7073224182250840566L, 217780714829400616L,
    5409467098425058517L, 174224571863520493L, 4965798542738183304L, 278759314981632789L,
    7661987648932456966L, 223007451985306231L, 2440241304404055249L, 178405961588244985L,
    3904386087046488399L, 285449538541191976L, -565839945104719604L, 228359630832953580L,
    -4142020770825686006L, 182687704666362864L, -3313616616660548805L, 146150163733090291L,
    -1612437771914967765L, 233840261972944466L, -8668647847015794858L, 187072209578355573L,
    -3245569462870725564L, 149657767662684458L, 2185786488890659745L, 239452428260295134L,
    5437978005854438119L, 191561942608236107L, -3028315224800270151L, 153249554086588885L,
    6222742084545298728L, 245199286538542217L, -2400503961847581664L, 196159429230833773L,
    1768945645263844992L, 156927543384667019L, -8237733411803578982L, 251084069415467230L,
    8167208529524778107L, 200867255532373784L, -8223628435347818807L, 160693804425899027L,
    1599589762411131201L, 257110087081438444L, 4969020624670815284L, 205688069665150755L,
    3975216499736652227L, 164550455732120604L, -4707700044647087406L, 263280729171392966L,
    7301886408508061045L, 210624583337114373L, -5226537317419282134L, 168499666669691498L,
    -983762078387030767L, 269599466671506397L, 6591687966774196032L, 215679573337205118L,
    -5794696070806374144L, 172543658669764094L, 9175230360419352986L, 276069853871622551L,
    3650835473593572066L, 220855883097298041L, -768680435867052671L, 176684706477838432L,
    -4919237512129194596L, 282695530364541492L, 3443307619780464969L, 226156424291633194L,
    6443994910566282299L, 180925139433306555L, 5155195928453025839L, 144740111546645244L,
    -2819732958700889627L, 231584178474632390L, -5945135181702622025L, 185267342779705912L,
    2622589484121723026L, 148213874223764730L, 4196143174594756842L, 237142198758023568L,
    -7711131904549925496L, 189713759006418854L, -6168905523639940397L, 151771007205135083L,
    -2491551208340083988L, 242833611528216133L, 1696107848069843132L, 194266889222572907L,
    -6021811351027946141L, 155413511378058325L, 1433148282581017145L, 248661618204893321L,
    -2542830188677096607L, 198929294563914656L, 9033782293284053684L, 159143435651131725L,
    -3992692404455065722L, 254629497041810760L, -6883502738305962901L, 203703597633448608L,
    -1817453375902859997L, 162962878106758886L, 781423413297334328L, 260740604970814219L,
    4314487545379777785L, 208592483976651375L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
)

private val RECIP10_128_S: IntArray = intArrayOf(
    0, 0, 0, 3, 7, 10, 13, 17, 20, 23, 27, 30, 33, 37, 40, 43,
    47, 50, 53, 57, 60, 63, 67, 70, 73, 77, 80, 83, 87, 90, 93, 96,
    100, 103, 106, 110, 113, 116, 120, 123, 126, 130, 133, 136, 140, 143, 146, 150,
    153, 156, 160, 163, 166, 170, 173, 176, 180, 183, 186, 189, 193, 196, 199, 203,
    206, 209, 213, 216, 219, 223, 226, 229, 233, 236, 239, 243, 246, 0, 0, 0,
    0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
    0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
    0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
)

/** The reciprocal m = floor(2^(128+s) / 10^j) as dwords: index (j<<1) is the low dword,
 *  (j<<1)|1 the high, for j in [1, 76]. */
fun recip10_128_m(i: Int): Long {
    return RECIP10_128_M[i and 255]
}

/** The shift s of recip10_128_m's entry j. */
fun recip10_128_s(j: Int): Int {
    return RECIP10_128_S[j and 127]
}

// The one-word reciprocals of 5^k (D128LogBScaleB.kt's quantize entry): for c < 2^64
// and k in [1, 19], c / 10^k = umulHi(c ushr k, RECIP5_64_M[k]) ushr RECIP5_64_S[k].
// Index 0 and the padding (zero) are unused; generated from decimal128-c's values
// (TestDivPow10Recip128.recip5Table checks them).
private val RECIP5_64_M: LongArray = longArrayOf(
    0x0000000000000000uL.toLong(), // k = 0
    0xCCCCCCCCCCCCCCCDuL.toLong(), // k = 1
    0xA3D70A3D70A3D70BuL.toLong(), // k = 2
    0x83126E978D4FDF3CuL.toLong(), // k = 3
    0xD1B71758E219652CuL.toLong(), // k = 4
    0xA7C5AC471B478424uL.toLong(), // k = 5
    0x8637BD05AF6C69B6uL.toLong(), // k = 6
    0xD6BF94D5E57A42BDuL.toLong(), // k = 7
    0xABCC77118461CEFDuL.toLong(), // k = 8
    0x89705F4136B4A598uL.toLong(), // k = 9
    0xDBE6FECEBDEDD5BFuL.toLong(), // k = 10
    0xAFEBFF0BCB24AAFFuL.toLong(), // k = 11
    0x8CBCCC096F5088CCuL.toLong(), // k = 12
    0xE12E13424BB40E14uL.toLong(), // k = 13
    0xB424DC35095CD810uL.toLong(), // k = 14
    0x901D7CF73AB0ACDAuL.toLong(), // k = 15
    0xE69594BEC44DE15CuL.toLong(), // k = 16
    0xB877AA3236A4B44AuL.toLong(), // k = 17
    0x9392EE8E921D5D08uL.toLong(), // k = 18
    0xEC1E4A7DB69561A6uL.toLong(), // k = 19
    0x0000000000000000uL.toLong(), // k = 20
    0x0000000000000000uL.toLong(), // k = 21
    0x0000000000000000uL.toLong(), // k = 22
    0x0000000000000000uL.toLong(), // k = 23
    0x0000000000000000uL.toLong(), // k = 24
    0x0000000000000000uL.toLong(), // k = 25
    0x0000000000000000uL.toLong(), // k = 26
    0x0000000000000000uL.toLong(), // k = 27
    0x0000000000000000uL.toLong(), // k = 28
    0x0000000000000000uL.toLong(), // k = 29
    0x0000000000000000uL.toLong(), // k = 30
    0x0000000000000000uL.toLong(), // k = 31
)
private val RECIP5_64_S: IntArray = intArrayOf(
    0, 2, 4, 6, 9, 11, 13, 16, 18, 20, 23, 25, 27, 30, 32, 34, 37, 39, 41, 44, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
)

/** The reciprocal of 5^k for the one-word quotient by 10^k, k in [1, 19]. */
fun recip5_64_m(k: Int): Long {
    return RECIP5_64_M[k and 31]
}

/** The shift of recip5_64_m's entry k. */
fun recip5_64_s(k: Int): Int {
    return RECIP5_64_S[k and 31]
}

// INV5POW_128[(s shl 1)+0..1] is the inverse of 5^s modulo 2^128, lo/hi dwords, for s in
// [0, 34]; the rest is padding for the index mask. divExactPow10_128 (an exact division by
// 10^s: a shift and a multiply by this inverse) is written into its two callers.
private val INV5POW_128: LongArray = longArrayOf(
    1L, 0L, -3689348814741910323L, -3689348814741910324L,
    -8116567392432202711L, 2951479051793528258L, 2066035336255469781L, 7968993439842526298L,
    -3276141747490816367L, 5283147502710415582L, 6723469279985657373L, -2632719314199827207L,
    8723391485480952121L, -4215892677581875765L, -1944670517645719899L, -4532527350258285477L,
    -4078282918271054303L, -906505470051657096L, -8194354213138031507L, -7559998723494152066L,
    5739826786856214345L, 5866697884784990233L, 1147965357371242869L, 8552037206440818693L,
    3918941886216158897L, -5668290188195656908L, -6594909252240588867L, 2555690777102778941L,
    6059715779035702873L, 511138155420555788L, 8590640785290961221L, -3587121183657799166L,
    -1971220657683718079L, -717424236731559834L, -4083592946278653939L, 7235212782137508679L,
    -4506067403997641111L, -2242306258314408588L, 2788135333942382101L, -7827158881146702364L,
    -3131721747953433903L, -8944129405713161120L, -8005041979074507427L, 5589871748341188422L,
    5777689233668919161L, -2571374465073672639L, -2533810968008126491L, -7892972522498555175L,
    3182586621140285025L, -1578594504499711035L, 636517324228057005L, -315718900899942207L,
    127303464845611401L, 7315553849303832205L, -3663888121772788043L, -2226238044881143883L,
    -8111475253838378255L, -445247608976228777L, -1622295050767675651L, 3600299292946664567L,
    3364889804588375193L, -6658637770894487733L, 8051675590401495685L, -1331727554178897547L,
    1610335118080299137L, 7112352118648041137L, -7056630605867760819L, 5111819238471518550L,
    -5100674935915462487L, -6356333781789516937L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
    0L, 0L, 0L, 0L,
)

/**
 * RECIP_V0[i] = floor((2^19 - 3*2^8) / (256 + i)): the 11-bit first approximation of
 * Moller & Granlund Alg. 2, indexed by the top nine bits of a normalized divisor less 256.
 */
private val RECIP_V0: IntArray = intArrayOf(
    2045, 2037, 2029, 2021, 2013, 2005, 1998, 1990, 1983, 1975, 1968, 1960, 1953, 1946, 1938, 1931,
    1924, 1917, 1910, 1903, 1896, 1889, 1883, 1876, 1869, 1863, 1856, 1849, 1843, 1836, 1830, 1824,
    1817, 1811, 1805, 1799, 1792, 1786, 1780, 1774, 1768, 1762, 1756, 1750, 1745, 1739, 1733, 1727,
    1722, 1716, 1710, 1705, 1699, 1694, 1688, 1683, 1677, 1672, 1667, 1661, 1656, 1651, 1646, 1641,
    1636, 1630, 1625, 1620, 1615, 1610, 1605, 1600, 1596, 1591, 1586, 1581, 1576, 1572, 1567, 1562,
    1558, 1553, 1548, 1544, 1539, 1535, 1530, 1526, 1521, 1517, 1513, 1508, 1504, 1500, 1495, 1491,
    1487, 1483, 1478, 1474, 1470, 1466, 1462, 1458, 1454, 1450, 1446, 1442, 1438, 1434, 1430, 1426,
    1422, 1418, 1414, 1411, 1407, 1403, 1399, 1396, 1392, 1388, 1384, 1381, 1377, 1374, 1370, 1366,
    1363, 1359, 1356, 1352, 1349, 1345, 1342, 1338, 1335, 1332, 1328, 1325, 1322, 1318, 1315, 1312,
    1308, 1305, 1302, 1299, 1295, 1292, 1289, 1286, 1283, 1280, 1276, 1273, 1270, 1267, 1264, 1261,
    1258, 1255, 1252, 1249, 1246, 1243, 1240, 1237, 1234, 1231, 1228, 1226, 1223, 1220, 1217, 1214,
    1211, 1209, 1206, 1203, 1200, 1197, 1195, 1192, 1189, 1187, 1184, 1181, 1179, 1176, 1173, 1171,
    1168, 1165, 1163, 1160, 1158, 1155, 1153, 1150, 1148, 1145, 1143, 1140, 1138, 1135, 1133, 1130,
    1128, 1125, 1123, 1121, 1118, 1116, 1113, 1111, 1109, 1106, 1104, 1102, 1099, 1097, 1095, 1092,
    1090, 1088, 1086, 1083, 1081, 1079, 1077, 1074, 1072, 1070, 1068, 1066, 1064, 1061, 1059, 1057,
    1055, 1053, 1051, 1049, 1047, 1044, 1042, 1040, 1038, 1036, 1034, 1032, 1030, 1028, 1026, 1024,
)

/** The inverse of 5^s modulo 2^128 as dwords: index (s<<1) low, (s<<1)|1 high, s in [0, 34]. */
fun inv5pow_128(i: Int): Long {
    return INV5POW_128[i and 127]
}

/** The Moller & Granlund Alg. 2 seed floor((2^19 - 3*2^8) / (256 + i)), i in [0, 255]. */
fun recip_v0(i: Int): Long {
    return RECIP_V0[i and 255].toLong()
}
