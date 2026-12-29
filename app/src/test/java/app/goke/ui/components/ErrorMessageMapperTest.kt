package app.goke.ui.components

import app.goke.R
import app.goke.jxfw.JxfwException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorMessageMapperTest {
    @Test
    fun detectsRawTechnicalStrings() {
        assertTrue(ErrorMessageMapper.looksTechnical("java.net.SocketTimeoutException: timeout"))
        assertTrue(ErrorMessageMapper.looksTechnical("Unable to resolve host \"jxfw.gdut.edu.cn\""))
        assertTrue(ErrorMessageMapper.looksTechnical("GATT error status=133"))
        assertTrue(ErrorMessageMapper.looksTechnical("HTTP 502 Bad Gateway"))
        assertTrue(ErrorMessageMapper.looksTechnical("java.net.BindException: Address already in use"))
        assertTrue(ErrorMessageMapper.looksTechnical(""))
        assertTrue(ErrorMessageMapper.looksTechnical(null))
    }

    @Test
    fun preservesCleanLocalizedChineseCopy() {
        assertFalse(ErrorMessageMapper.looksTechnical("账号或密码错误，请检查后重试"))
        assertFalse(ErrorMessageMapper.looksTechnical("请先连接校园网后再试"))
        assertFalse(ErrorMessageMapper.looksTechnical("报修单已撤销"))
        assertFalse(ErrorMessageMapper.looksTechnical("还未到结课时间!"))
    }

    @Test
    fun classifiesCategoriesAccurately() {
        assertEquals(
            ErrorMessageMapper.ErrorCategory.TIMEOUT,
            ErrorMessageMapper.classify("java.net.SocketTimeoutException: failed to connect"),
        )
        assertEquals(
            ErrorMessageMapper.ErrorCategory.NETWORK,
            ErrorMessageMapper.classify("java.net.UnknownHostException: Unable to resolve host"),
        )
        assertEquals(
            ErrorMessageMapper.ErrorCategory.BLUETOOTH,
            ErrorMessageMapper.classify("BLE GATT status=133"),
        )
        assertEquals(
            ErrorMessageMapper.ErrorCategory.PORT_IN_USE,
            ErrorMessageMapper.classify("java.net.BindException: Address already in use"),
        )
        assertEquals(
            ErrorMessageMapper.ErrorCategory.SESSION_EXPIRED,
            ErrorMessageMapper.classify("HTTP 401 Unauthorized: session expired"),
        )
        assertEquals(
            ErrorMessageMapper.ErrorCategory.CREDENTIALS,
            ErrorMessageMapper.classify("Authentication failed: wrong password"),
        )
        assertEquals(
            ErrorMessageMapper.ErrorCategory.PERMISSION,
            ErrorMessageMapper.classify("java.lang.SecurityException: Permission Denial"),
        )
        assertEquals(
            ErrorMessageMapper.ErrorCategory.SERVER,
            ErrorMessageMapper.classify("HTTP 503 Service Unavailable"),
        )
    }

    @Test
    fun mapsCategoriesToExpectedStringResources() {
        assertEquals(R.string.error_banner_network, ErrorMessageMapper.messageRes(ErrorMessageMapper.ErrorCategory.NETWORK))
        assertEquals(R.string.error_banner_timeout, ErrorMessageMapper.messageRes(ErrorMessageMapper.ErrorCategory.TIMEOUT))
        assertEquals(R.string.error_banner_session_expired, ErrorMessageMapper.messageRes(ErrorMessageMapper.ErrorCategory.SESSION_EXPIRED))
        assertEquals(R.string.error_banner_credentials, ErrorMessageMapper.messageRes(ErrorMessageMapper.ErrorCategory.CREDENTIALS))
        assertEquals(R.string.error_banner_permission, ErrorMessageMapper.messageRes(ErrorMessageMapper.ErrorCategory.PERMISSION))
        assertEquals(R.string.error_banner_bluetooth, ErrorMessageMapper.messageRes(ErrorMessageMapper.ErrorCategory.BLUETOOTH))
        assertEquals(R.string.error_banner_server, ErrorMessageMapper.messageRes(ErrorMessageMapper.ErrorCategory.SERVER))
        assertEquals(R.string.error_banner_port_in_use, ErrorMessageMapper.messageRes(ErrorMessageMapper.ErrorCategory.PORT_IN_USE))
        assertEquals(R.string.error_banner_unsupported, ErrorMessageMapper.messageRes(ErrorMessageMapper.ErrorCategory.UNSUPPORTED))
        assertEquals(R.string.error_banner_generic, ErrorMessageMapper.messageRes(ErrorMessageMapper.ErrorCategory.UNKNOWN))
    }

    @Test
    fun suggestsReloginForSessionAndCredentials() {
        assertTrue(ErrorMessageMapper.suggestsRelogin("any", JxfwException.Kind.CREDENTIALS))
        assertTrue(ErrorMessageMapper.suggestsRelogin("any", JxfwException.Kind.SESSION))
        assertTrue(ErrorMessageMapper.suggestsRelogin("登录已过期，请重新登录"))
        assertTrue(ErrorMessageMapper.suggestsRelogin("HTTP 401 Unauthorized"))
        assertFalse(ErrorMessageMapper.suggestsRelogin("java.net.SocketTimeoutException: timeout"))
    }

    @Test
    fun detectsClassNamesAndBlankMessagesAsTechnical() {
        assertTrue(ErrorMessageMapper.looksTechnical("IllegalStateException"))
        assertTrue(ErrorMessageMapper.looksTechnical("SocketTimeoutException"))
        assertTrue(ErrorMessageMapper.looksTechnical("   "))
    }

    @Test
    fun treatsRejectedAsExpectedPortalFeedbackAndPreservesCleanChineseCopy() {
        assertFalse(ErrorMessageMapper.looksTechnical("还未到结课时间!"))
        assertFalse(ErrorMessageMapper.suggestsRelogin("还未到结课时间!", JxfwException.Kind.REJECTED))
        assertFalse(ErrorMessageMapper.suggestsPortalSelfCheck("还未到结课时间!", JxfwException.Kind.REJECTED))
        assertFalse(ErrorMessageMapper.suggestsRelogin("登录已过期", JxfwException.Kind.REJECTED))
        assertFalse(ErrorMessageMapper.suggestsPortalSelfCheck("timeout", JxfwException.Kind.REJECTED))
    }
}
