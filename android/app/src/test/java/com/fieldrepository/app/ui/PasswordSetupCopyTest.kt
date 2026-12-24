package com.fieldrepository.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordSetupCopyTest {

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
