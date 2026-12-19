package com.hyperosthemes.app

import com.hyperosthemes.app.data.SourceType
import com.hyperosthemes.app.data.ThemeCatalog
import com.hyperosthemes.app.data.ThemeItem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModelsTest {

    @Test
    fun parsesThemeJsonAndFormatsSize() {
        val json = JSONObject(
            """
            {
              "id": "test-1",
              "title": "Obsidian Hyper",
              "author": "Tester",
              "description": "AMOLED theme",
              "categories": ["AMOLED", "Koyu Mod"],
              "tags": ["dark", "oled"],
              "version": "1.2",
              "romSupport": "Global",
              "sourceType": "OPEN_SOURCE",
              "sourceName": "GitHub",
              "license": "MIT",
              "stars": 42,
              "fileSizeBytes": 2097152,
              "updatedAt": "2026-12-19",
              "previewImages": ["https://example.com/1.png"],
              "downloadUrl": "https://example.com/theme.mtz"
            }
            """.trimIndent()
        )

        val item = ThemeItem.fromJson(json)
        assertEquals("test-1", item.id)
        assertEquals(SourceType.OPEN_SOURCE, item.sourceType)
        assertTrue(item.hasDownload)
        assertEquals("2.0 MB", item.formattedSize)
        assertEquals(listOf("AMOLED", "Koyu Mod"), item.categories)
    }

    @Test
    fun computesAutoCategoriesSortedByCount() {
        val base = JSONObject("""{"title":"A","categories":["Minimal","Koyu Mod"]}""")
        val t1 = ThemeItem.fromJson(base)
        val t2 = ThemeItem.fromJson(JSONObject("""{"title":"B","categories":["Koyu Mod"]}"""))
        val catalog = ThemeCatalog("", "test", listOf(t1, t2))
        val cats = catalog.autoCategories
        assertEquals("Koyu Mod" to 2, cats.first())
        assertEquals("Minimal" to 1, cats[1])
    }
}
