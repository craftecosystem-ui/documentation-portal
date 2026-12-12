package com.fieldrepository.app.ui

import com.fieldrepository.app.data.apiFailure
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class AccessRosterTest {

    @Test
    fun `loading every queue page reaches the last request`() = kotlinx.coroutines.runBlocking {
        val everyone = (1..62).map { "r$it" }
        val asked = mutableListOf<Int>()
        val fetch: suspend (Int) -> com.fieldrepository.app.data.PageResponse<String> = { page ->
            asked += page
            val rows = everyone.drop((page - 1) * 25).take(25)
            com.fieldrepository.app.data.PageResponse(rows, total = 62, page = page, pageSize = 25, pages = 3)
        }
        assertEquals(25, accessQueuePages(1, fetch).items.size)
        val all = accessQueuePages(3, fetch)
        assertEquals(everyone, all.items)
        assertEquals("r62", all.items.last())
        assertNull(accessQueueNotice(shown = all.items.size, total = 62))
        assertEquals(listOf(1, 1, 2, 3), asked)
    }

    @Test
    fun `an admin cannot offer a tier above their own`() {
        val offered = assignableRoleOptions("ADMIN").map { it.value }
        assertEquals(
            listOf("ADMIN", "PROFESSOR", "RESEARCHER", "FIELD_CONTRIBUTOR", "CROWDSOURCE_VOLUNTEER"),
            offered
        )
    }

    @Test
    fun `the master admin may mint anything, highest first`() {
        val offered = assignableRoleOptions("MASTER_ADMIN").map { it.value }
        assertEquals("MASTER_ADMIN", offered.first())
        assertEquals(6, offered.size)
    }

    private fun httpFailure(status: Int, body: String): HttpException =
        HttpException(Response.error<Any>(status, body.toResponseBody("application/json".toMediaType())))

    @Test
    fun `the pending refusal reaches the screen instead of HTTP 403 Forbidden`() {
        val failure = httpFailure(
            403,
            """{"detail":{"code":"ACCESS_PENDING","message":"Your access request is awaiting approval by an administrator."}}"""
        ).apiFailure("Login failed")

        assertEquals("ACCESS_PENDING", failure.code)
        assertEquals("Your access request is awaiting approval by an administrator.", failure.message)
    }

    @Test
    fun `a refused person and a suspended person get different answers`() {
        val rejected = httpFailure(
            403,
            """{"detail":{"code":"ACCESS_REJECTED","message":"This address is not approved for access to the repository."}}"""
        ).apiFailure("Login failed")
        val suspended = httpFailure(
            403,
            """{"detail":{"code":"ACCESS_SUSPENDED","message":"Your access to the repository has been suspended."}}"""
        ).apiFailure("Login failed")

        assertEquals("ACCESS_REJECTED", rejected.code)
        assertEquals("ACCESS_SUSPENDED", suspended.code)
        assertTrue(
            "telling a rejected person they are awaiting approval has them waiting forever",
            rejected.message != suspended.message
        )
    }
}
