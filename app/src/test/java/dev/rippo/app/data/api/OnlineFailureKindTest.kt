package dev.rippo.app.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class OnlineFailureKindTest {

    @Test
    fun sevenKindsHaveDistinctFixedChineseMessages() {
        val kinds = OnlineFailureKind.entries
        assertEquals(7, kinds.size)
        assertEquals(
            setOf("OFFLINE", "NEED_LOGIN", "RISK_OR_CAPTCHA", "RATE_LIMITED", "PARSE_ERROR", "SERVER", "UNKNOWN"),
            kinds.map { it.name }.toSet()
        )
        assertEquals(7, kinds.map { it.userMessage }.toSet().size)
        kinds.forEach { kind ->
            assertTrue(kind.userMessage.isNotBlank())
            assertFalse(kind.userMessage.contains("ok="))
            assertFalse(kind.userMessage.contains("http"))
        }
        assertEquals("访问过于频繁，请稍等片刻再试。", OnlineFailureKind.RATE_LIMITED.userMessage)
        assertEquals("NETWORK", OnlineFailureKind.OFFLINE.authKindName)
        assertEquals("VERIFICATION_REJECTED", OnlineFailureKind.NEED_LOGIN.authKindName)
        assertEquals("UNAVAILABLE", OnlineFailureKind.UNKNOWN.authKindName)
    }

    @Test
    fun httpClassificationCoversRiskRateServerAndLogin() {
        assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA, OnlineFailureKind.fromHttp(418, OnlineResponseShape.HTML))
        assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA, OnlineFailureKind.fromHttp(432, OnlineResponseShape.HTML))
        assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA, OnlineFailureKind.fromHttp(403, OnlineResponseShape.UNKNOWN))
        assertEquals(OnlineFailureKind.RATE_LIMITED, OnlineFailureKind.fromHttp(429, OnlineResponseShape.UNKNOWN))
        assertEquals(OnlineFailureKind.NEED_LOGIN, OnlineFailureKind.fromHttp(401, OnlineResponseShape.UNKNOWN))
        assertEquals(OnlineFailureKind.SERVER, OnlineFailureKind.fromHttp(503, OnlineResponseShape.HTML))
        assertEquals(
            OnlineFailureKind.RISK_OR_CAPTCHA,
            OnlineFailureKind.fromHttp(200, OnlineResponseShape.HTML)
        )
        assertEquals(
            OnlineFailureKind.NEED_LOGIN,
            OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, weiboOk = -100)
        )
        assertEquals(OnlineFailureKind.UNKNOWN, OnlineFailureKind.fromHttp(null, OnlineResponseShape.NO_RESPONSE))
    }

    @Test
    fun throwableClassificationReadsTypesOnly() {
        assertEquals(OnlineFailureKind.OFFLINE, OnlineFailureKind.fromThrowable(SocketTimeoutException()))
        assertEquals(OnlineFailureKind.OFFLINE, OnlineFailureKind.fromThrowable(IOException("anything")))
        assertEquals(OnlineFailureKind.PARSE_ERROR, OnlineFailureKind.fromThrowable(SerializationException("bad")))
        assertEquals(OnlineFailureKind.UNKNOWN, OnlineFailureKind.fromThrowable(IllegalStateException("x")))
        assertEquals(
            OnlineFailureKind.RATE_LIMITED,
            OnlineFailureKind.fromThrowable(
                OnlineException(OnlineFailureKind.RATE_LIMITED, httpStatus = 429)
            )
        )
        assertEquals(
            OnlineFailureKind.NEED_LOGIN,
            OnlineFailureKind.fromThrowable(
                WeiboApiException(httpStatus = 200, weiboOk = -100, message = "hidden")
            )
        )
    }

    @Test
    fun cancellationExceptionIsRethrownUnchanged() {
        val cancelled = CancellationException("stop")
        val thrown = assertThrows(CancellationException::class.java) {
            OnlineFailureKind.fromThrowable(cancelled)
        }
        assertTrue(thrown === cancelled)
    }

    @Test
    fun responseShapeDetectionUsesStatusContentTypeAndFirstCharOnly() {
        assertEquals(
            OnlineResponseShape.NO_RESPONSE,
            OnlineFailureKind.detectResponseShape(null, "application/json", "{}")
        )
        assertEquals(
            OnlineResponseShape.EMPTY,
            OnlineFailureKind.detectResponseShape(200, "application/json", "  ")
        )
        assertEquals(
            OnlineResponseShape.HTML,
            OnlineFailureKind.detectResponseShape(200, "text/html; charset=utf-8", "<html>…")
        )
        assertEquals(
            OnlineResponseShape.HTML,
            OnlineFailureKind.detectResponseShape(200, "application/octet-stream", " <html>")
        )
        assertEquals(
            OnlineResponseShape.JSON_OBJECT,
            OnlineFailureKind.detectResponseShape(200, "application/json", "{\"ok\":1}")
        )
        assertEquals(
            OnlineResponseShape.JSON_OTHER,
            OnlineFailureKind.detectResponseShape(200, "application/json", "[1]")
        )
        assertEquals(
            OnlineResponseShape.OTHER_TEXT,
            OnlineFailureKind.detectResponseShape(200, "text/plain", "hello")
        )
    }

    @Test
    fun diagnosticLineHasExactlySevenWhitelistedFields() {
        val secretMessage = "https://m.weibo.cn/api/config SUB=should_never_log"
        val error = OnlineException(
            OnlineFailureKind.RISK_OR_CAPTCHA,
            httpStatus = 418,
            responseShape = OnlineResponseShape.HTML,
            cause = SocketTimeoutException(secretMessage)
        )
        val line = OnlineDiagnostics.format(
            stage = "session_heartbeat_config",
            kind = OnlineFailureKind.RISK_OR_CAPTCHA,
            throwable = error,
            httpStatus = 418,
            responseShape = OnlineResponseShape.HTML
        )
        assertEquals(
            "stage=session_heartbeat_config authKind=RISK_OR_CAPTCHA onlineKind=RISK_OR_CAPTCHA " +
                "exception=OnlineException cause=SocketTimeoutException httpStatus=418 responseShape=HTML",
            line
        )
        assertEquals(7, line.split(" ").size)
        assertFalse(line.contains("should_never_log"))
        assertFalse(line.contains("m.weibo.cn"))
        assertFalse(line.contains(secretMessage))

        val noneLine = OnlineDiagnostics.format(
            stage = "verify_account",
            kind = OnlineFailureKind.UNKNOWN,
            throwable = null,
            httpStatus = null,
            responseShape = OnlineResponseShape.NO_RESPONSE
        )
        assertTrue(noneLine.contains("httpStatus=none"))
        assertTrue(noneLine.contains("exception=none"))
        assertTrue(noneLine.contains("cause=none"))
    }

    @Test
    fun logDebugNeverThrowsEvenWithUnmockedAndroidLog() {
        // On the JVM, android.util.Log is unmocked; whitelisted logging must swallow that.
        val result = runCatching {
            OnlineDiagnostics.logDebug(
                stage = "session_heartbeat_config",
                kind = OnlineFailureKind.SERVER,
                throwable = IOException("boom SUB=hidden"),
                httpStatus = 503,
                responseShape = OnlineResponseShape.HTML
            )
        }
        assertTrue("logDebug must never throw", result.isSuccess)
        assertEquals(Unit, result.getOrThrow())

        // The only payload it could log is the 7-field whitelist line, never the message.
        val line = OnlineDiagnostics.format(
            "session_heartbeat_config", OnlineFailureKind.SERVER, IOException("boom SUB=hidden"), 503,
            OnlineResponseShape.HTML
        )
        assertEquals(7, line.split(" ").size)
        assertFalse(line.contains("boom"))
        assertFalse(line.contains("SUB="))
    }
}
