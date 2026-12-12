package com.fieldrepository.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import com.fieldrepository.app.data.UserDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSearchTest {

    private fun item(group: AppSearchGroup, key: String, title: String, keywords: List<String> = emptyList()) =
        AppSearchItem(group, key, title, Icons.Filled.Star, keywords = keywords) {}

    @Test
    fun `each group is capped and still reports how many matched`() {
        val many = (1..9).map { item(AppSearchGroup.TOOLS, "t$it", "Chisel $it") }
        val section = groupAppSearchResults(many, "chisel").single()
        assertEquals(APP_SEARCH_GROUP_CAP, section.items.size)
        assertEquals(9, section.total)
    }

    private fun user(role: String) = UserDto(id = "u-$role", email = "$role@example.org", name = role, role = role)

    private val everyRole = listOf(
        "CROWDSOURCE_VOLUNTEER", "FIELD_CONTRIBUTOR", "RESEARCHER", "PROFESSOR", "ADMIN", "MASTER_ADMIN"
    )

    @Test
    fun `the screens a search offers are exactly the menu this role sees`() {
        everyRole.forEach { role ->
            listOf(true, false).forEach { adminMode ->
                val visible = visibleNavItems(user(role), adminMode)
                val screens = appSearchScreenItems(visible) {}
                assertEquals("$role/$adminMode", visible.map { it.label }, screens.map { it.title })
                assertTrue(screens.all { it.group == AppSearchGroup.SCREENS })
            }
        }
        val volunteer = appSearchScreenItems(visibleNavItems(user("CROWDSOURCE_VOLUNTEER"), false)) {}
        assertFalse("a volunteer is never offered admin screens", volunteer.any { it.title == "Manage users" })
    }
}
