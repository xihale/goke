package app.goke.data

import app.goke.jxfw.JxfwException
import app.goke.ui.components.ErrorMessageMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FaqCatalogTest {
    private fun loadBundledBundle(): FaqBundle {
        val rawFile = File("src/main/res/raw/offline_faq.json")
        assertTrue("offline_faq.json should exist at ${rawFile.absolutePath}", rawFile.exists())
        return FaqCatalog.parse(rawFile.readText(Charsets.UTF_8))
    }

    @Test
    fun bundledFaqContainsAllCoreCategoriesAndArticles() {
        val bundle = loadBundledBundle()
        val categoryIds = bundle.categories.map { it.id }.toSet()
        assertTrue("campus_network" in categoryIds)
        assertTrue("import_sync" in categoryIds)
        assertTrue("widgets" in categoryIds)
        assertTrue("reminders" in categoryIds)
        assertTrue("backup_recovery" in categoryIds)
        assertTrue("Should have at least 8 FAQ articles", bundle.articles.size >= 8)
        assertNotNull(FaqCatalog.findById(bundle, FaqCatalog.ARTICLE_VPN_GUIDE))
        assertNotNull(FaqCatalog.findById(bundle, FaqCatalog.ARTICLE_PORTAL_TIMEOUT_TLS))
        assertTrue(bundle.articles.all { it.steps.isNotEmpty() })
    }

    @Test
    fun filterByCategoryAndKeywordsWorksOffline() {
        val bundle = loadBundledBundle()
        val vpnMatches = FaqCatalog.filter(bundle, query = "vpn dns")
        assertTrue(vpnMatches.any { it.id == FaqCatalog.ARTICLE_VPN_GUIDE })

        val miuiMatches = FaqCatalog.filter(bundle, categoryId = "widgets", query = "miui")
        assertEquals(1, miuiMatches.size)
        assertEquals("widget_android_oem", miuiMatches.first().id)

        val sidestoreMatches = FaqCatalog.filter(bundle, query = "SideStore")
        assertTrue(sidestoreMatches.any { it.id == "widget_ios_sidestore" })
    }

    @Test
    fun errorMapperSuggestsPortalSelfCheckForNetworkAndTimeoutOnly() {
        assertTrue(ErrorMessageMapper.suggestsPortalSelfCheck("Unable to resolve host authserver.gdut.edu.cn"))
        assertTrue(ErrorMessageMapper.suggestsPortalSelfCheck("SocketTimeoutException: timed out"))
        assertTrue(ErrorMessageMapper.suggestsPortalSelfCheck(null, JxfwException.Kind.NETWORK))
        assertFalse(ErrorMessageMapper.suggestsPortalSelfCheck("密码错误", JxfwException.Kind.CREDENTIALS))
        assertFalse(ErrorMessageMapper.suggestsPortalSelfCheck("登录状态已过期", JxfwException.Kind.SESSION))
    }
}
