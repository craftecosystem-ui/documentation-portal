package com.fieldrepository.app.ui

import com.fieldrepository.app.data.UserDto
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class PasswordSetupCopyTest {

    private fun user(
        mustChange: Boolean? = null,
        hasPassword: Boolean? = null,
        passwordSetAt: String? = null,
    ) = UserDto(
        id = "u1",
        email = "researcher@example.org",
        name = "A Researcher",
        role = "RESEARCHER",
        mustChangePassword = mustChange,
        hasPassword = hasPassword,
        passwordSetAt = passwordSetAt
    )

    private fun answer(code: Int, vararg headers: String): HttpException = HttpException(
        Response.error<Any>(
            "{\"detail\":\"the server's sentence\"}".toResponseBody("application/json".toMediaTypeOrNull()),
            okhttp3.Response.Builder()
                .code(code)
                .message("refused")
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .headers(Headers.headersOf(*headers))
                .request(okhttp3.Request.Builder().url("http://localhost/api/auth/change-password").build())
                .build()
        )
    )

    @Test
    fun `only a true flag gates`() {
        assertTrue(mustChangePasswordBlocks(user(mustChange = true)))
        assertFalse(mustChangePasswordBlocks(user(mustChange = false)))
        assertFalse("a server older than the column blocks nobody", mustChangePasswordBlocks(user(mustChange = null)))
        assertFalse(mustChangePasswordBlocks(null))
    }

    @Test
    fun `a pasted link yields its token, from the query or the fragment`() {
        assertEquals("abc.def", passwordLinkToken("https://field-repository.vercel.app/set-password?token=abc.def"))
        assertEquals("abc.def", passwordLinkToken("https://field-repository.vercel.app/set-password#token=abc.def"))
        assertEquals("a=b.c", passwordLinkToken("https://x/set-password?token=a%3Db.c&utm=1"))
        assertEquals("abc.def", passwordLinkToken("Your link: https://x/set-password?token=abc.def It expires soon"))
        assertEquals("abc.def", passwordLinkToken("  abc.def  "))
        assertEquals("", passwordLinkToken("   "))
    }

    @Test
    fun `only an https link to this app's set-password path is an administrator's link`() {
        assertTrue(isSetPasswordLinkAddress("https", "field-repository.vercel.app", "/set-password"))
        assertTrue(isSetPasswordLinkAddress("HTTPS", "Field-Repository.vercel.app", "/set-password/"))
        assertFalse(isSetPasswordLinkAddress("http", "field-repository.vercel.app", "/set-password"))
        assertFalse(isSetPasswordLinkAddress("https", "designer-repository.vercel.app", "/set-password"))
        assertFalse(isSetPasswordLinkAddress("content", "field-repository.vercel.app", "/set-password"))
        assertFalse(isSetPasswordLinkAddress("https", "field-repository.vercel.app", "/set-password-now"))
    }
}
