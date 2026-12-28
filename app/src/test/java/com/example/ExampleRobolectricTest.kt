package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.AppLanguage
import com.example.core.model.ConnectionState
import com.example.core.model.VpnProtocol
import com.example.ui.util.createLocalizedContext
import com.example.ui.util.formatBytes
import com.example.ui.util.formatDuration
import com.example.vpn.engine.ProtocolEngineRegistry
import com.example.vpn.service.VpnSessionManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Rule

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `main activity launches without activity result registry crash`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_connect_button").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_servers").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_settings").assertIsDisplayed()
    }

    @Test
    fun `persian default and english localized resources load properly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("ArminVPN", context.getString(R.string.app_name))

        val faCtx = createLocalizedContext(context, AppLanguage.PERSIAN)
        val enCtx = createLocalizedContext(context, AppLanguage.ENGLISH)

        assertEquals("اتصال", faCtx.getString(R.string.home_connect_button))
        assertEquals("Connect", enCtx.getString(R.string.home_connect_button))
        assertTrue(AppLanguage.PERSIAN.isRtl)
        assertFalse(AppLanguage.ENGLISH.isRtl)
    }

    @Test
    fun `engine registry reports bundled xray and hevtunnel cores accurately`() {
        val registry = ProtocolEngineRegistry()
        val byGroup = registry.allStatuses().associateBy { it.protocolGroup }
        assertEquals(4, byGroup.size)
        assertTrue(byGroup.getValue(com.example.core.model.ProtocolGroup.V2RAY).nativeCoreBundled)
        assertTrue(byGroup.getValue(com.example.core.model.ProtocolGroup.SHADOWSOCKS).nativeCoreBundled)
        assertTrue(byGroup.getValue(com.example.core.model.ProtocolGroup.SOCKS5).nativeCoreBundled)
        assertFalse(byGroup.getValue(com.example.core.model.ProtocolGroup.OPENVPN).nativeCoreBundled)
    }

    @Test
    fun `session manager tracks honest core unavailable state and formatters work`() {
        VpnSessionManager.updateState(
            ConnectionState.CoreUnavailable(
                protocol = VpnProtocol.VLESS,
                requiredArtifact = "libv2ray.aar",
                message = "Not bundled"
            )
        )
        assertTrue(VpnSessionManager.connectionState.value is ConnectionState.CoreUnavailable)
        VpnSessionManager.updateState(ConnectionState.Disconnected)

        assertEquals("01:02:03", formatDuration(3723))
        assertEquals("512 B", formatBytes(512))
        assertEquals("2.0 KB", formatBytes(2048))
    }
}
