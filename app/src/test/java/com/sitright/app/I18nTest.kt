package com.sitright.app

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Locale

class I18nTest {

    private lateinit var previousLocale: Locale

    @Before
    fun saveLocale() {
        previousLocale = Locale.getDefault()
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(previousLocale)
    }

    @Test
    fun `chinese system locale uses chinese copy`() {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        assertEquals("已选 3 个", tr("已选 %d 个", "%d selected", 3))
    }

    @Test
    fun `english and other unsupported locales fall back to english`() {
        Locale.setDefault(Locale.US)
        assertEquals("3 selected", tr("已选 %d 个", "%d selected", 3))
        Locale.setDefault(Locale.JAPAN)
        assertEquals("3 selected", tr("已选 %d 个", "%d selected", 3))
    }

    @Test
    fun `pin key labels are localized while digit keys stay unchanged`() {
        Locale.setDefault(Locale.US)
        assertEquals("Clear", pinKeyLabel("清空"))
        assertEquals("Del", pinKeyLabel("删除"))
        assertEquals("7", pinKeyLabel("7"))
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        assertEquals("清空", pinKeyLabel("清空"))
    }
}
