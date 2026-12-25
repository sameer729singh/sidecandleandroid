package com.sidecandle.app.ui.chart

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForexUsdChartUrlPolicyTest {

    @Test
    fun allowsAllSevenConfiguredChartPages() {
        ForexUsdChartPage.entries.forEach { page ->
            assertTrue(
                "Expected URL to be allowed: ${page.url}",
                ForexUsdChartUrlPolicy.isAllowedNavigationUrl(page.url)
            )
        }
    }

    @Test
    fun allowsTrailingSlashAndQueryParamsOnAllowedHostAndPath() {
        assertTrue(
            ForexUsdChartUrlPolicy.isAllowedNavigationUrl(
                "https://idouble.github.io/Forex-USD-Currency-Market-Chart/"
            )
        )
        assertTrue(
            ForexUsdChartUrlPolicy.isAllowedNavigationUrl(
                "https://idouble.github.io/Forex-USD-Currency-Market-Chart/USDJPY?range=1y"
            )
        )
        assertTrue(
            ForexUsdChartUrlPolicy.isAllowedNavigationUrl(
                "https://idouble.github.io:443/Forex-USD-Currency-Market-Chart/USDEUR"
            )
        )
    }

    @Test
    fun rejectsHttpOtherHostsLookalikesAndDangerousSchemes() {
        val blocked = listOf(
            null,
            "",
            "   ",
            "http://idouble.github.io/Forex-USD-Currency-Market-Chart",
            "https://github.com/IDouble/Forex-USD-Currency-Market-Chart",
            "https://evil.com/Forex-USD-Currency-Market-Chart",
            "https://idouble.github.io.evil.com/Forex-USD-Currency-Market-Chart",
            "https://evil-idouble.github.io/Forex-USD-Currency-Market-Chart",
            "https://user:pass@idouble.github.io/Forex-USD-Currency-Market-Chart",
            "https://idouble.github.io:8443/Forex-USD-Currency-Market-Chart",
            "https://idouble.github.io/other-repo/page",
            "https://idouble.github.io/Forex-USD-Currency-Market-Chart-evil",
            "https://idouble.github.io/Forex-USD-Currency-Market-Chart/../other",
            "https://idouble.github.io/Forex-USD-Currency-Market-Chart\\..\\other",
            "javascript:alert(1)",
            "file:///android_asset/index.html",
            "content://com.example/secret",
            "data:text/html,<script>alert(1)</script>"
        )
        blocked.forEach { url ->
            assertFalse(
                "Expected URL to be blocked: $url",
                ForexUsdChartUrlPolicy.isAllowedNavigationUrl(url)
            )
        }
    }
}
