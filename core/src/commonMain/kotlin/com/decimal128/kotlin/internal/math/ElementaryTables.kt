// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.math

// The constants of the elementary functions, least significant word first, generated
// from decimal128-c 670cf10 by a script: core/include/FixedPointTables.h (which
// decimal128-c-libbid 7180e91's make_fixed_tables.py wrote), and the tables of
// core/src/MultiPrecisionElementary.c with PowerOfTenReciprocals192.inc. Do not edit by
// hand. The 16-bit tables are Ints here. No caller writes an element.

// ln 10 - 2 and ln 2, 256 fraction bits
internal val FIXED_LN10: LongArray = longArrayOf(
    0x0f187a0807c0b5cauL.toLong(), 0x8a3fb3e76977e43auL.toLong(), 0xa95b58ae0b4c28a3uL.toLong(),
    0x4d763776aaa2b05buL.toLong(),
)

internal val FIXED_LN2: LongArray = longArrayOf(
    0x8a0d175b8baafa2cuL.toLong(), 0x40f343267298b62duL.toLong(), 0xc9e3b39803f2f6afuL.toLong(),
    0xb17217f7d1cf79abuL.toLong(),
)

// 1 / ln 2, 511 fraction bits
internal val FIXED_INVLN2_511: LongArray = longArrayOf(
    0xc4bfaf0353df39b3uL.toLong(), 0xea90b9e60c4a909fuL.toLong(), 0x24d92f75c16be0b3uL.toLong(),
    0xde1c43f755176cd6uL.toLong(), 0x8b25166cd1a13247uL.toLong(), 0xeb577aa8dd695a58uL.toLong(),
    0xbe87fed0691d3e88uL.toLong(), 0xb8aa3b295c17f0bbuL.toLong(),
)

// 1 / ln 10, 512 fraction bits
internal val FIXED_INVLN10_512: LongArray = longArrayOf(
    0x37d15c696466d3dauL.toLong(), 0x8c671decfe9c6e5euL.toLong(), 0x4911aac96323250auL.toLong(),
    0x3aa1277d0a0179f9uL.toLong(), 0x1d1f96a27bc7529euL.toLong(), 0x1f71a30122e4d101uL.toLong(),
    0x9aadd557d699ee19uL.toLong(), 0x6f2dec549b9438cauL.toLong(),
)

// 10^-(16 j) is the row / 2^the shift, rounded down
internal val FIXED_P10: Array<LongArray> = arrayOf(
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x8000000000000000uL.toLong()),
    longArrayOf(0x23ccd3484db670aauL.toLong(), 0xbf716c1add27f085uL.toLong(), 0x4c2ebe687989a9b3uL.toLong(), 0xe69594bec44de15buL.toLong()),
    longArrayOf(0x59e338e387ad8e28uL.toLong(), 0x0b5b1aa028ccd99euL.toLong(), 0x67de18eda5814af2uL.toLong(), 0xcfb11ead453994bauL.toLong()),
    longArrayOf(0x2d7c5b2adc630227uL.toLong(), 0x3a63263a538df733uL.toLong(), 0x5560c018580d5d52uL.toLong(), 0xbb127c53b17ec159uL.toLong()),
    longArrayOf(0x0e128b5d938cfb3fuL.toLong(), 0x2a1fee40d90aab31uL.toLong(), 0x3f2398d747b36224uL.toLong(), 0xa87fea27a539e9a5uL.toLong()),
    longArrayOf(0x3ad57881e73ed978uL.toLong(), 0x021da8c6f15375a1uL.toLong(), 0xdccd879fc967d41auL.toLong(), 0x97c560ba6b0919a5uL.toLong()),
)

// the shifts
internal val FIXED_P10_SHIFT: IntArray = intArrayOf(
    255, 309, 362,
    415, 468, 521,
)

// e^(i/4), 188 fraction bits
internal val EXP_T1: Array<LongArray> = arrayOf(
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x1000000000000000uL.toLong()),
    longArrayOf(0xec43887164bbe2b1uL.toLong(), 0x67bc3b69baabe534uL.toLong(), 0x148b5e3c3e818667uL.toLong()),
    longArrayOf(0x1f651f16c130b476uL.toLong(), 0x72dfefab6df33f9buL.toLong(), 0x1a61298e1e069bc9uL.toLong()),
    longArrayOf(0x56208d5aaa84203cuL.toLong(), 0x986addc7dcee21f2uL.toLong(), 0x21df3b68cfb9ef7auL.toLong()),
    longArrayOf(0x762e7160f38b4da5uL.toLong(), 0xabf7158809cf4f3cuL.toLong(), 0x2b7e151628aed2a6uL.toLong()),
    longArrayOf(0xe2b1b9c96cec0a54uL.toLong(), 0xea9e08a299ccb1e2uL.toLong(), 0x37d871db61f5dfcauL.toLong()),
    longArrayOf(0x063c9d08d6a2b332uL.toLong(), 0x6e4658d43e9de43duL.toLong(), 0x47b4ff993f15055fuL.toLong()),
    longArrayOf(0x1715276012d709b2uL.toLong(), 0xe8026f762a8662e9uL.toLong(), 0x5c12da416eb2fab7uL.toLong()),
    longArrayOf(0x11eb9ebd93c887ebuL.toLong(), 0xce8ee881ada2aeeauL.toLong(), 0x763992e35376b730uL.toLong()),
    longArrayOf(0x7ff6f0614a7c1cffuL.toLong(), 0x5732b338b50f59f2uL.toLong(), 0x97cdc417a3f405a6uL.toLong()),
)

// e^(i/32) - 1, 192 fraction bits
internal val EXP_T2: Array<LongArray> = arrayOf(
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong()),
    longArrayOf(0xaa5017852446806buL.toLong(), 0x0bd083aba80c97a6uL.toLong(), 0x08205601127ec98euL.toLong()),
    longArrayOf(0xba29557587c246f9uL.toLong(), 0xb1a019e225c9a951uL.toLong(), 0x1082b577d34ed7d5uL.toLong()),
    longArrayOf(0xe7b47b51d4d864e8uL.toLong(), 0x3d18cdba80eabc29uL.toLong(), 0x192937074e0cd689uL.toLong()),
    longArrayOf(0x78bf0c84a957057duL.toLong(), 0xed688384e06b8d42uL.toLong(), 0x2216045b6f5ccf9cuL.toLong()),
    longArrayOf(0x6542ec4461ea8a1euL.toLong(), 0x3767c0c59d7d934auL.toLong(), 0x2b4b58b372c79501uL.toLong()),
    longArrayOf(0x08e6b0a713048f18uL.toLong(), 0xe0c48cb7c6649345uL.toLong(), 0x34cb8170b58352d4uL.toLong()),
    longArrayOf(0x577607602144b394uL.toLong(), 0x77bdc040c05156d7uL.toLong(), 0x3e98deaa11dcbaa3uL.toLong()),
)

// e^(i/256) - 1, 192 fraction bits
internal val EXP_T3: Array<LongArray> = arrayOf(
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong()),
    longArrayOf(0xbcf00c930cec0edeuL.toLong(), 0x8a2a42d26aa9ee67uL.toLong(), 0x0100802ab55777d2uL.toLong()),
    longArrayOf(0x6f63923ddae1f48duL.toLong(), 0x326382bc73689d32uL.toLong(), 0x0202015600445b0cuL.toLong()),
    longArrayOf(0x65b11db81591418buL.toLong(), 0xd9411a1cee76ca2duL.toLong(), 0x0304848362076a08uL.toLong()),
    longArrayOf(0x6f21041f46276ecbuL.toLong(), 0xb864b3e9044e6b45uL.toLong(), 0x04080ab55de3917auL.toLong()),
    longArrayOf(0x4ef6a65a3035e9a8uL.toLong(), 0xda1f7b86de3f8e86uL.toLong(), 0x050c94ef7a206dc2uL.toLong()),
    longArrayOf(0x857a4e668c209c14uL.toLong(), 0x5659d75e95b76e1auL.toLong(), 0x06122436410dd14euL.toLong()),
    longArrayOf(0x7ec98c18610614cduL.toLong(), 0xdb328b919e690984uL.toLong(), 0x0718b98f42084efbuL.toLong()),
)

// 1/n!, 192 fraction bits
internal val FIXED_FACT: Array<LongArray> = arrayOf(
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong()),
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong()),
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x8000000000000000uL.toLong()),
    longArrayOf(0xaaaaaaaaaaaaaaabuL.toLong(), 0xaaaaaaaaaaaaaaaauL.toLong(), 0x2aaaaaaaaaaaaaaauL.toLong()),
    longArrayOf(0xaaaaaaaaaaaaaaabuL.toLong(), 0xaaaaaaaaaaaaaaaauL.toLong(), 0x0aaaaaaaaaaaaaaauL.toLong()),
    longArrayOf(0x2222222222222222uL.toLong(), 0x2222222222222222uL.toLong(), 0x0222222222222222uL.toLong()),
    longArrayOf(0x5b05b05b05b05b06uL.toLong(), 0x05b05b05b05b05b0uL.toLong(), 0x005b05b05b05b05buL.toLong()),
    longArrayOf(0x0d00d00d00d00d01uL.toLong(), 0x00d00d00d00d00d0uL.toLong(), 0x000d00d00d00d00duL.toLong()),
    longArrayOf(0x01a01a01a01a01a0uL.toLong(), 0xa01a01a01a01a01auL.toLong(), 0x0001a01a01a01a01uL.toLong()),
    longArrayOf(0xe3bc74aad8e671f5uL.toLong(), 0x671f5583911ca002uL.toLong(), 0x00002e3bc74aad8euL.toLong()),
    longArrayOf(0xe392d8777c170b65uL.toLong(), 0xd71cbbc05b4fa999uL.toLong(), 0x0000049f93edde27uL.toLong()),
    longArrayOf(0x71c7880adcbc46dbuL.toLong(), 0x138e3f9d1f92e0dfuL.toLong(), 0x0000006b99159fd5uL.toLong()),
    longArrayOf(0xf425f600e7ba5b3duL.toLong(), 0x6c4bdaa26d4c3d67uL.toLong(), 0x00000008f76c77fcuL.toLong()),
    longArrayOf(0xd7b4269d9babdfa2uL.toLong(), 0x43684be51c198e91uL.toLong(), 0x00000000b092309duL.toLong()),
    longArrayOf(0xfd1f2754668c46d5uL.toLong(), 0x603e4e905d6f8a2euL.toLong(), 0x000000000c9cba54uL.toLong()),
    longArrayOf(0x774657f48f5eaf64uL.toLong(), 0x399dc0f88ec32b58uL.toLong(), 0x0000000000d73f9fuL.toLong()),
    longArrayOf(0x8774657f48f5eaf6uL.toLong(), 0xf399dc0f88ec32b5uL.toLong(), 0x00000000000d73f9uL.toLong()),
    longArrayOf(0xcbbb8d7ff53ba469uL.toLong(), 0x3b81856a53593028uL.toLong(), 0x000000000000ca96uL.toLong()),
    longArrayOf(0x4435161554bc33cduL.toLong(), 0x3c31dcbecbbdd802uL.toLong(), 0x0000000000000b41uL.toLong()),
    longArrayOf(0xf61dbdcb3a5abf5cuL.toLong(), 0xa4da340a0ab92650uL.toLong(), 0x0000000000000097uL.toLong()),
    longArrayOf(0x72b4afe3c2eaeff8uL.toLong(), 0x950ae900808941eauL.toLong(), 0x0000000000000007uL.toLong()),
)

// 1/n, 192 fraction bits
internal val FIXED_INV: Array<LongArray> = arrayOf(
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong()),
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong()),
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x8000000000000000uL.toLong()),
    longArrayOf(0x5555555555555555uL.toLong(), 0x5555555555555555uL.toLong(), 0x5555555555555555uL.toLong()),
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x4000000000000000uL.toLong()),
    longArrayOf(0x3333333333333333uL.toLong(), 0x3333333333333333uL.toLong(), 0x3333333333333333uL.toLong()),
    longArrayOf(0xaaaaaaaaaaaaaaabuL.toLong(), 0xaaaaaaaaaaaaaaaauL.toLong(), 0x2aaaaaaaaaaaaaaauL.toLong()),
    longArrayOf(0x9249249249249249uL.toLong(), 0x4924924924924924uL.toLong(), 0x2492492492492492uL.toLong()),
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x2000000000000000uL.toLong()),
    longArrayOf(0x71c71c71c71c71c7uL.toLong(), 0xc71c71c71c71c71cuL.toLong(), 0x1c71c71c71c71c71uL.toLong()),
    longArrayOf(0x999999999999999auL.toLong(), 0x9999999999999999uL.toLong(), 0x1999999999999999uL.toLong()),
    longArrayOf(0x45d1745d1745d174uL.toLong(), 0x745d1745d1745d17uL.toLong(), 0x1745d1745d1745d1uL.toLong()),
    longArrayOf(0x5555555555555555uL.toLong(), 0x5555555555555555uL.toLong(), 0x1555555555555555uL.toLong()),
    longArrayOf(0xb13b13b13b13b13buL.toLong(), 0x3b13b13b13b13b13uL.toLong(), 0x13b13b13b13b13b1uL.toLong()),
    longArrayOf(0x4924924924924925uL.toLong(), 0x2492492492492492uL.toLong(), 0x1249249249249249uL.toLong()),
    longArrayOf(0x1111111111111111uL.toLong(), 0x1111111111111111uL.toLong(), 0x1111111111111111uL.toLong()),
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x1000000000000000uL.toLong()),
    longArrayOf(0x0f0f0f0f0f0f0f0fuL.toLong(), 0x0f0f0f0f0f0f0f0fuL.toLong(), 0x0f0f0f0f0f0f0f0fuL.toLong()),
    longArrayOf(0x38e38e38e38e38e4uL.toLong(), 0xe38e38e38e38e38euL.toLong(), 0x0e38e38e38e38e38uL.toLong()),
    longArrayOf(0x35e50d79435e50d8uL.toLong(), 0xe50d79435e50d794uL.toLong(), 0x0d79435e50d79435uL.toLong()),
    longArrayOf(0xcccccccccccccccduL.toLong(), 0xccccccccccccccccuL.toLong(), 0x0cccccccccccccccuL.toLong()),
    longArrayOf(0x30c30c30c30c30c3uL.toLong(), 0xc30c30c30c30c30cuL.toLong(), 0x0c30c30c30c30c30uL.toLong()),
    longArrayOf(0xa2e8ba2e8ba2e8bauL.toLong(), 0xba2e8ba2e8ba2e8buL.toLong(), 0x0ba2e8ba2e8ba2e8uL.toLong()),
    longArrayOf(0x90b21642c8590b21uL.toLong(), 0x42c8590b21642c85uL.toLong(), 0x0b21642c8590b216uL.toLong()),
    longArrayOf(0xaaaaaaaaaaaaaaabuL.toLong(), 0xaaaaaaaaaaaaaaaauL.toLong(), 0x0aaaaaaaaaaaaaaauL.toLong()),
    longArrayOf(0x3d70a3d70a3d70a4uL.toLong(), 0xa3d70a3d70a3d70auL.toLong(), 0x0a3d70a3d70a3d70uL.toLong()),
)

// a / 2^6, just above 1 / (1 + i/2^3)
internal val LOG_A1: IntArray = intArrayOf(
    64, 57, 52,
    47, 43, 40,
    37, 35,
)

// -ln(a / 2^6), 192 fraction bits
internal val LOG_T1: Array<LongArray> = arrayOf(
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong()),
    longArrayOf(0xee75d01d2f5cf839uL.toLong(), 0x07e9c5ccc062faabuL.toLong(), 0x1da727638446a250uL.toLong()),
    longArrayOf(0xdc622be3d3d16e7cuL.toLong(), 0x57d4ef4b901b99b9uL.toLong(), 0x3527da7915b3c6deuL.toLong()),
    longArrayOf(0x7ac0c1726d83130euL.toLong(), 0x2d81af57139d42afuL.toLong(), 0x4f0949dcccc60ed5uL.toLong()),
    longArrayOf(0xc945d3744ba7641auL.toLong(), 0x16bf4983e3860333uL.toLong(), 0x65ce8d0c4d5ab73buL.toLong()),
    longArrayOf(0x798d58b260eaf47cuL.toLong(), 0x7e3375b2047fb219uL.toLong(), 0x785228689c9b3653uL.toLong()),
    longArrayOf(0x452a3c16f46eba80uL.toLong(), 0xbe2ad19415fe25a5uL.toLong(), 0x8c47720791e53313uL.toLong()),
    longArrayOf(0xf03153c16a18d70auL.toLong(), 0xe549f9aaea3cb5e0uL.toLong(), 0x9a81456cec642e0fuL.toLong()),
)

// a / 2^9, just above 1 / (1 + i/2^6)
internal val LOG_A2: IntArray = intArrayOf(
    512, 505, 497,
    490, 482, 475,
    469, 462, 456,
    449, 443,
)

// -ln(a / 2^9), 192 fraction bits
internal val LOG_T2: Array<LongArray> = arrayOf(
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong()),
    longArrayOf(0xc4ad62c28a05707duL.toLong(), 0x03104602610fe08euL.toLong(), 0x03862e7098ebe0ccuL.toLong()),
    longArrayOf(0xd73c18e035951270uL.toLong(), 0x5b44595cab183c2cuL.toLong(), 0x079cafca04f39457uL.toLong()),
    longArrayOf(0x25e20baa00ae036auL.toLong(), 0x827cca0bcc06c2f9uL.toLong(), 0x0b3e4a796a5dac20uL.toLong()),
    longArrayOf(0x897e8027f5b25513uL.toLong(), 0x3606d89093278a93uL.toLong(), 0x0f7518e0035c3dd8uL.toLong()),
    longArrayOf(0xdccafae851494c99uL.toLong(), 0x4abf23bdc2c4f786uL.toLong(), 0x1333d7f8183f4b6auL.toLong()),
    longArrayOf(0xdaacf95c609055dduL.toLong(), 0x4c9d3301c090ed8auL.toLong(), 0x1674f089365a7999uL.toLong()),
    longArrayOf(0xc7a919c22b3a87bcuL.toLong(), 0x28d77f06f69a6418uL.toLong(), 0x1a4e7640b1bc37a9uL.toLong()),
    longArrayOf(0xee75d01d2f5cf839uL.toLong(), 0x07e9c5ccc062faabuL.toLong(), 0x1da727638446a250uL.toLong()),
    longArrayOf(0x28ddbdcb82b20278uL.toLong(), 0x6affd511b534b72auL.toLong(), 0x219cfd9b9985194buL.toLong()),
    longArrayOf(0xf698d9c23c6ad0f7uL.toLong(), 0x359302e667771d5auL.toLong(), 0x250ea7782357494euL.toLong()),
)

// a / 2^12, just above 1 / (1 + i/2^9)
internal val LOG_A3: IntArray = intArrayOf(
    4096, 4089, 4081,
    4073, 4065, 4057,
    4049, 4041, 4033,
    4026, 4018,
)

// -ln(a / 2^12), 192 fraction bits
internal val LOG_T3: Array<LongArray> = arrayOf(
    longArrayOf(0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong(), 0x0000000000000000uL.toLong()),
    longArrayOf(0x3322f1b219ba36e8uL.toLong(), 0x70aa7986df79c540uL.toLong(), 0x0070188727ae67b8uL.toLong()),
    longArrayOf(0xf93e8d293b96a6e0uL.toLong(), 0x1fc26cccb7e4b5b0uL.toLong(), 0x00f070c68195713fuL.toLong()),
    longArrayOf(0x2abc9c83836bd0bduL.toLong(), 0xf5b5cfc687f50b28uL.toLong(), 0x0171097e8d2eab3fuL.toLong()),
    longArrayOf(0x987e8c12e6b62206uL.toLong(), 0xb21b02c904939d9cuL.toLong(), 0x01f1e2f030b45d7fuL.toLong()),
    longArrayOf(0xec10ca71f2661f23uL.toLong(), 0xeff59b4e44065b64uL.toLong(), 0x0272fd5cb490f8c2uL.toLong()),
    longArrayOf(0x5351020351ad996duL.toLong(), 0x71b546754badea96uL.toLong(), 0x02f45905c4258c91uL.toLong()),
    longArrayOf(0x6f8f018b6abb0920uL.toLong(), 0x8077d52fb696a1ccuL.toLong(), 0x0375f62d6e923361uL.toLong()),
    longArrayOf(0xe14342867623d948uL.toLong(), 0x9ec5f9384d383363uL.toLong(), 0x03f7d51627807b24uL.toLong()),
    longArrayOf(0x2286d000e55d7417uL.toLong(), 0x4daa716eb31a2592uL.toLong(), 0x0469ae46b1cce187uL.toLong()),
    longArrayOf(0xacefb1c8602f43a1uL.toLong(), 0x23a02f82a1d4737cuL.toLong(), 0x04ec092de3159a5euL.toLong()),
)

// ln 2 to nine words: the integer of these words times 2^-576 (MultiPrecisionElementary.c LN2_WORDS)
internal val MULTI_PRECISION_LN2_WORDS: LongArray = longArrayOf(
    0x3e96ca16224ae8c5uL.toLong(), 0x27573b291169b825uL.toLong(), 0xed2eae35c1382144uL.toLong(),
    0x559552fb4afa1b10uL.toLong(), 0xe7b876206debac98uL.toLong(), 0x8a0d175b8baafa2buL.toLong(),
    0x40f343267298b62duL.toLong(), 0xc9e3b39803f2f6afuL.toLong(), 0xb17217f7d1cf79abuL.toLong(),
)

// ln 10 to nine words: the integer of these words times 2^-574 (MultiPrecisionElementary.c LN10_WORDS)
internal val MULTI_PRECISION_LN10_WORDS: LongArray = longArrayOf(
    0x782cf8a28a8c911euL.toLong(), 0xfb8f788402e516d6uL.toLong(), 0x2c622418410be2dauL.toLong(),
    0xcc70cbc02c5f0d68uL.toLong(), 0x962f02d7b1a8105cuL.toLong(), 0x83c61e8201f02d72uL.toLong(),
    0xe28fecf9da5df90euL.toLong(), 0xea56d62b82d30a28uL.toLong(), 0x935d8dddaaa8ac16uL.toLong(),
)

// POWER_OF_TEN_RECIPROCALS[k-1] is the first 192 bits of 10^-k, least significant word
// first: the integer part of 2^(t+191) / 10^k, where 10^k has t bits
// (MultiPrecisionElementary.c, PowerOfTenReciprocals192.inc).
internal val POWER_OF_TEN_RECIPROCALS: Array<LongArray> = arrayOf(
    longArrayOf(0xccccccccccccccccuL.toLong(), 0xccccccccccccccccuL.toLong(), 0xccccccccccccccccuL.toLong()),
    longArrayOf(0xd70a3d70a3d70a3duL.toLong(), 0x3d70a3d70a3d70a3uL.toLong(), 0xa3d70a3d70a3d70auL.toLong()),
    longArrayOf(0x78d4fdf3b645a1cauL.toLong(), 0x645a1cac083126e9uL.toLong(), 0x83126e978d4fdf3buL.toLong()),
    longArrayOf(0xc154c985f06f6944uL.toLong(), 0xd3c36113404ea4a8uL.toLong(), 0xd1b71758e219652buL.toLong()),
    longArrayOf(0xcddd6e04c0592103uL.toLong(), 0x0fcf80dc33721d53uL.toLong(), 0xa7c5ac471b478423uL.toLong()),
    longArrayOf(0xd7e45803cd141a69uL.toLong(), 0xa63f9a49c2c1b10fuL.toLong(), 0x8637bd05af6c69b5uL.toLong()),
    longArrayOf(0x8ca08cd2e1b9c3dbuL.toLong(), 0x3d32907604691b4cuL.toLong(), 0xd6bf94d5e57a42bcuL.toLong()),
    longArrayOf(0x3d4d3d758161697cuL.toLong(), 0xfdc20d2b36ba7c3duL.toLong(), 0xabcc77118461cefcuL.toLong()),
    longArrayOf(0xfdd7645e011abac9uL.toLong(), 0x31680a88f8953030uL.toLong(), 0x89705f4136b4a597uL.toLong()),
    longArrayOf(0x2fbf06fcce912adcuL.toLong(), 0xb573440e5a884d1buL.toLong(), 0xdbe6fecebdedd5beuL.toLong()),
    longArrayOf(0xf2ff38ca3eda88b0uL.toLong(), 0xf78f69a51539d748uL.toLong(), 0xafebff0bcb24aafeuL.toLong()),
    longArrayOf(0xf598fa3b657ba08duL.toLong(), 0xf93f87b7442e45d3uL.toLong(), 0x8cbccc096f5088cbuL.toLong()),
    longArrayOf(0x88f4c3923bf900e2uL.toLong(), 0x2865a5f206b06fb9uL.toLong(), 0xe12e13424bb40e13uL.toLong()),
    longArrayOf(0x6d909c74fcc733e8uL.toLong(), 0x538484c19ef38c94uL.toLong(), 0xb424dc35095cd80fuL.toLong()),
    longArrayOf(0x57a6e390ca38f653uL.toLong(), 0x0f9d37014bf60a10uL.toLong(), 0x901d7cf73ab0acd9uL.toLong()),
    longArrayOf(0xbf716c1add27f085uL.toLong(), 0x4c2ebe687989a9b3uL.toLong(), 0xe69594bec44de15buL.toLong()),
    longArrayOf(0xff8df0157db98d37uL.toLong(), 0x09befeb9fad487c2uL.toLong(), 0xb877aa3236a4b449uL.toLong()),
    longArrayOf(0x32d7f344649470f9uL.toLong(), 0x3aff322e62439fcfuL.toLong(), 0x9392ee8e921d5d07uL.toLong()),
    longArrayOf(0x1e2652070753e7f4uL.toLong(), 0x2b31e9e3d06c32e5uL.toLong(), 0xec1e4a7db69561a5uL.toLong()),
    longArrayOf(0x181ea8059f76532auL.toLong(), 0x88f4bb1ca6bcf584uL.toLong(), 0xbce5086492111aeauL.toLong()),
    longArrayOf(0x467eecd14c5ea8eeuL.toLong(), 0xd3f6fc16ebca5e03uL.toLong(), 0x971da05074da7beeuL.toLong()),
    longArrayOf(0x70cb148213caa7e4uL.toLong(), 0x5324c68b12dd6338uL.toLong(), 0xf1c90080baf72cb1uL.toLong()),
    longArrayOf(0x8d6f439b43088650uL.toLong(), 0x75b7053c0f178293uL.toLong(), 0xc16d9a0095928a27uL.toLong()),
    longArrayOf(0xd78c3615cf3a050cuL.toLong(), 0xc4926a9672793542uL.toLong(), 0x9abe14cd44753b52uL.toLong()),
    longArrayOf(0x8c1389bc7ec33b47uL.toLong(), 0x3a83ddbd83f52204uL.toLong(), 0xf79687aed3eec551uL.toLong()),
    longArrayOf(0x3cdc6e306568fc39uL.toLong(), 0x95364afe032a819duL.toLong(), 0xc612062576589ddauL.toLong()),
    longArrayOf(0xca49f1c05120c9c7uL.toLong(), 0x775ea264cf55347duL.toLong(), 0x9e74d1b791e07e48uL.toLong()),
    longArrayOf(0x76dcb60081ce0fa5uL.toLong(), 0x8bca9d6e188853fcuL.toLong(), 0xfd87b5f28300ca0duL.toLong()),
    longArrayOf(0x5f16f80067d80c84uL.toLong(), 0x096ee45813a04330uL.toLong(), 0xcad2f7f5359a3b3euL.toLong()),
    longArrayOf(0x18df2ccd1fe00a03uL.toLong(), 0xa1258379a94d028duL.toLong(), 0xa2425ff75e14fc31uL.toLong()),
    longArrayOf(0x4718f0a419800802uL.toLong(), 0x80eacf948770ced7uL.toLong(), 0x81ceb32c4b43fcf4uL.toLong()),
    longArrayOf(0x0b5b1aa028ccd99euL.toLong(), 0x67de18eda5814af2uL.toLong(), 0xcfb11ead453994bauL.toLong()),
    longArrayOf(0x6f7c154ced70ae18uL.toLong(), 0xecb1ad8aeacdd58euL.toLong(), 0xa6274bbdd0fadd61uL.toLong()),
    longArrayOf(0xbf967770bdf3be79uL.toLong(), 0xbd5af13bef0b113euL.toLong(), 0x84ec3c97da624ab4uL.toLong()),
    longArrayOf(0x65bd8be79652ca5cuL.toLong(), 0x955e4ec64b44e864uL.toLong(), 0xd4ad2dbfc3d07787uL.toLong()),
    longArrayOf(0xeafe098611dbd516uL.toLong(), 0xdde50bd1d5d0b9e9uL.toLong(), 0xaa242499697392d2uL.toLong()),
    longArrayOf(0xbbfe6e04db164412uL.toLong(), 0x7e50d64177da2e54uL.toLong(), 0x881cea14545c7575uL.toLong()),
    longArrayOf(0x2cca49a15e8a0683uL.toLong(), 0x96e7bd358c904a21uL.toLong(), 0xd9c7dced53c72255uL.toLong()),
)
