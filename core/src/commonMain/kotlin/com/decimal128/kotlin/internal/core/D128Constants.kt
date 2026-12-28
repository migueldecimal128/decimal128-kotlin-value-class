// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core

// ASCII byte constants used by the parse, print and codec text paths. The names
// (ascii_*) are the same in every port, so the case-sensitive A/a distinction
// survives. Powers of ten are not here: every power is read through the
// pow10_128_dw0/pow10_128_dw1 dword surface of the Primitive tables.
//
//     0 1 2 3 4 5 6 7 8 9 A B C D E F
// 2  SP ! " # $ % & ' ( ) * + , - . /
// 3   0 1 2 3 4 5 6 7 8 9 : ; < = > ?
// 4   @ A B C D E F G H I J K L M N O
// 5   P Q R S T U V W X Y Z [ \ ] ^ _
// 6   ` a b c d e f g h i j k l m n o
// 7   p q r s t u v w x y z { | } ~ DEL
//
// In Kotlin: Swift stores these as UInt8; here they are Int (the parse cores read bytes
// into Ints), values unchanged.

internal const val ascii_minus = 0x2D
internal const val ascii_plus = 0x2B
internal const val ascii_dot = 0x2E
internal const val ascii_underbar = 0x5F
internal const val ascii_lParen = 0x28
internal const val ascii_rParen = 0x29
internal const val ascii_lSquare = 0x5B
internal const val ascii_rSquare = 0x5D
internal const val ascii_lCurly = 0x7B
internal const val ascii_rCurly = 0x7D
internal const val ascii_lAngle = 0x3C
internal const val ascii_rAngle = 0x3E

internal const val ascii_0 = 0x30
internal const val ascii_1 = 0x31
internal const val ascii_2 = 0x32
internal const val ascii_3 = 0x33
internal const val ascii_4 = 0x34
internal const val ascii_5 = 0x35
internal const val ascii_6 = 0x36
internal const val ascii_7 = 0x37
internal const val ascii_8 = 0x38
internal const val ascii_9 = 0x39

internal const val ascii_A = 0x41
internal const val ascii_B = 0x42
internal const val ascii_C = 0x43
internal const val ascii_D = 0x44
internal const val ascii_E = 0x45
internal const val ascii_F = 0x46
internal const val ascii_G = 0x47
internal const val ascii_H = 0x48
internal const val ascii_I = 0x49
internal const val ascii_J = 0x4A
internal const val ascii_K = 0x4B
internal const val ascii_L = 0x4C
internal const val ascii_M = 0x4D
internal const val ascii_N = 0x4E
internal const val ascii_O = 0x4F
internal const val ascii_P = 0x50
internal const val ascii_Q = 0x51
internal const val ascii_R = 0x52
internal const val ascii_S = 0x53
internal const val ascii_T = 0x54
internal const val ascii_U = 0x55
internal const val ascii_V = 0x56
internal const val ascii_W = 0x57
internal const val ascii_X = 0x58
internal const val ascii_Y = 0x59
internal const val ascii_Z = 0x5A

internal const val ascii_a = 0x61
internal const val ascii_b = 0x62
internal const val ascii_c = 0x63
internal const val ascii_d = 0x64
internal const val ascii_e = 0x65
internal const val ascii_f = 0x66
internal const val ascii_g = 0x67
internal const val ascii_h = 0x68
internal const val ascii_i = 0x69
internal const val ascii_j = 0x6A
internal const val ascii_k = 0x6B
internal const val ascii_l = 0x6C
internal const val ascii_m = 0x6D
internal const val ascii_n = 0x6E
internal const val ascii_o = 0x6F
internal const val ascii_p = 0x70
internal const val ascii_q = 0x71
internal const val ascii_r = 0x72
internal const val ascii_s = 0x73
internal const val ascii_t = 0x74
internal const val ascii_u = 0x75
internal const val ascii_v = 0x76
internal const val ascii_w = 0x77
internal const val ascii_x = 0x78
internal const val ascii_y = 0x79
internal const val ascii_z = 0x7A
