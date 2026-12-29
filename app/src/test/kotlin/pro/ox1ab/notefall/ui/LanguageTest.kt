package pro.ox1ab.notefall.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageTest {
    @Test
    fun tagsOfTheChoicesReadBack() {
        for (language in Language.entries) assertEquals(language, Language.of(language.tag))
    }

    @Test
    fun theSystemsFullTagsAreUnderstood() {
        assertEquals(Language.ENGLISH, Language.of("en-GB"))
        assertEquals(Language.TRADITIONAL, Language.of("zh-Hant-TW"))
        assertEquals(Language.TRADITIONAL, Language.of("zh-HK"))
        assertEquals(Language.SIMPLIFIED, Language.of("zh-Hans-CN"))
        assertEquals(Language.SIMPLIFIED, Language.of("zh-CN"))
        assertEquals(Language.SYSTEM, Language.of("ja-JP"))
        assertEquals(Language.SYSTEM, Language.of(null))
    }
}
