package com.fieldrepository.app.ui

import com.fieldrepository.app.data.UserDto
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordDangerZoneTest {

    private fun user(role: String) = UserDto(id = role, email = "$role@example.org", name = role, role = role)

    @Test
    fun `content admins see it whether or not admin view is on`() {
        FieldPermissions.CONTENT_ADMIN_ROLES.forEach { role -> assertTrue(role, RecordDangerZone.visible(user(role))) }
        assertTrue(RecordDangerZone.visible(user("MINISTRY_ADMIN")))
        assertTrue(mayDelete(user("MINISTRY_ADMIN")))
        assertFalse("admin view chrome still needs the switch", contentAdminChrome(user("MINISTRY_ADMIN"), adminView = false))
    }

    @Test
    fun `no other role ever sees it`() {
        listOf("RESEARCHER", "DESIGNER", "PROFESSOR")
            .forEach { role -> assertFalse(role, RecordDangerZone.visible(user(role))) }
        assertFalse(RecordDangerZone.visible(null))
    }
}
