package com.fieldrepository.app.ui

import com.fieldrepository.app.data.PasswordMode
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddPersonCopyTest {
    private val wire = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Test
    fun `each sign-in choice sends only its own keys`() {
        val set = wire.encodeToString(addPersonBody("Asha ", " A@B.org", "RESEARCHER", PasswordMode.SET, "long enough", false, true, true))
        assertTrue(set.contains("\"password\":\"long enough\""))
        assertTrue(set.contains("\"mustChangePassword\":false"))
        assertTrue(set.contains("\"email\":\"a@b.org\""))
        assertFalse(set.contains("sendPasswordLink"))

        val generate = wire.encodeToString(addPersonBody("Asha", "a@b.org", "RESEARCHER", PasswordMode.GENERATE, "typed", true, true, true))
        assertFalse(generate.contains("\"password\""))
        assertFalse(generate.contains("mustChangePassword"))
        assertTrue(generate.contains("\"passwordMode\":\"GENERATE\""))

        val linked = wire.encodeToString(addPersonBody("Asha", "a@b.org", "RESEARCHER", PasswordMode.NONE, "", true, true, true))
        assertTrue(linked.contains("\"sendPasswordLink\":true"))
        val noMail = wire.encodeToString(addPersonBody("Asha", "a@b.org", "RESEARCHER", PasswordMode.NONE, "", true, true, false))
        assertFalse(noMail.contains("sendPasswordLink"))
    }
}
