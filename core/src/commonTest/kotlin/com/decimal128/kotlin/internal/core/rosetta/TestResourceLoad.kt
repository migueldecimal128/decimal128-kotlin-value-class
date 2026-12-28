// SPDX-FileCopyrightText: 2026 MiguelDecimal128
// SPDX-License-Identifier: MIT

package com.decimal128.kotlin.internal.core.rosetta

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TestResourceLoad {

    @Test
    fun loadDqAdd() {
        val text = TestResource.loadString("dqAdd.decTest", TestResource.DECTEST)
        assertFalse(text.isEmpty())
        assertTrue(text.contains("dqadd"))
    }
}
