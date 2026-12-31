package com.fieldrepository.app.data

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class UploadTroubleTest {
    private fun http(code: Int) = HttpException(Response.error<Any>(code, "".toResponseBody()))

    @After
    fun clear() = UploadTrouble.clear()

    @Test
    fun `what keeps an entry back is said, and goes with the next one that arrives`() {
        assertNull(UploadTrouble.reason.value)
        UploadTrouble.met(UnknownHostException("minio"))
        assertEquals("Not sent yet: the server's address could not be found. It tries again by itself.", UploadTrouble.reason.value)
        UploadTrouble.clear()
        assertNull(UploadTrouble.reason.value)
    }

    @Test
    fun `each cause has its own words`() {
        assertEquals("Not sent yet: the server has a fault of its own (502). It tries again by itself.", UploadTrouble.sentence(http(502)))
        assertEquals("Not sent yet: the server asks for a pause. It tries again by itself.", UploadTrouble.sentence(http(429)))
        assertEquals("Not sent yet: the connection is too slow or broke off. It tries again by itself.", UploadTrouble.sentence(SocketTimeoutException()))
        assertEquals("Not sent yet: the connection broke off. It tries again by itself.", UploadTrouble.sentence(IOException()))
    }
}
