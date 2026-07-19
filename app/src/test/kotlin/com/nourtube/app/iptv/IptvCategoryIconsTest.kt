package com.nourtube.app.iptv

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Mosque
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.Sd
import androidx.compose.material.icons.filled.SportsMma
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material.icons.filled.Tv
import org.junit.Assert.assertEquals
import org.junit.Test

class IptvCategoryIconsTest {

    @Test
    fun `special buckets match by id regardless of name`() {
        assertEquals(Icons.Filled.GridView, categoryVisual(SPECIAL_ALL, "ALL").icon)
        assertEquals(Icons.Filled.Star, categoryVisual(SPECIAL_FAVOURITES, "FAVOURITES").icon)
    }

    @Test
    fun `english sports categories get the soccer icon`() {
        assertEquals(Icons.Filled.SportsSoccer, categoryVisual("12", "BEIN SPORT HD").icon)
    }

    @Test
    fun `sports beats the quality tier in mixed names`() {
        // "BEIN SPORT SD 2M" carries both — content type must win over tier.
        assertEquals(Icons.Filled.SportsSoccer, categoryVisual("12", "BEIN SPORT SD 2M").icon)
    }

    @Test
    fun `wwe is combat sports, not soccer`() {
        assertEquals(Icons.Filled.SportsMma, categoryVisual("13", "WWE + UFC").icon)
    }

    @Test
    fun `arabic movie categories match`() {
        assertEquals(Icons.Filled.Movie, categoryVisual("20", "أفلام رمضان").icon)
        assertEquals(Icons.Filled.Movie, categoryVisual("21", "افلام اجنبي").icon)
    }

    @Test
    fun `arabic series kids news and religious categories match`() {
        assertEquals(Icons.Filled.Theaters, categoryVisual("30", "مسلسلات عربية").icon)
        assertEquals(Icons.Filled.ChildCare, categoryVisual("31", "قنوات الأطفال").icon)
        assertEquals(Icons.Filled.Newspaper, categoryVisual("32", "قنوات الأخبار").icon)
        assertEquals(Icons.Filled.Mosque, categoryVisual("33", "قنوات إسلامية").icon)
    }

    @Test
    fun `pure quality tiers get tier icons`() {
        assertEquals(Icons.Filled.Sd, categoryVisual("40", "GENERAL LOW 1M").icon)
    }

    @Test
    fun `unknown categories fall back to the tv icon and neutral tint`() {
        val visual = categoryVisual("50", "SOMETHING ODD")
        assertEquals(Icons.Filled.Tv, visual.icon)
        assertEquals(IptvPalette.TextSecondary, visual.tint)
    }

    @Test
    fun `tints differ per family`() {
        val sports = categoryVisual("1", "SPORTS").tint
        val movies = categoryVisual("2", "MOVIES").tint
        val kids = categoryVisual("3", "KIDS").tint
        assertEquals(3, setOf(sports, movies, kids).size)
    }
}
