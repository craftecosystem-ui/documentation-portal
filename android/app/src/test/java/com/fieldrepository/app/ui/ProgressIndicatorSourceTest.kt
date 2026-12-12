package com.fieldrepository.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProgressIndicatorSourceTest {

    @Test
    fun noScreenCallsTheMaterialIndicatorsDirectly() {
        val root = sourceRoot()
        val direct = Regex("""androidx\.compose\.material3\.(Linear|Circular)ProgressIndicator\b|(?<![A-Za-z.`\[])(Linear|Circular)ProgressIndicator\(""")
        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "FieldProgress.kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    val code = line.trimStart()
                    if (code.startsWith("*") || code.startsWith("//") || code.startsWith("/*")) null
                    else if (direct.containsMatchIn(line)) "${file.relativeTo(root)}:${index + 1}" else null
                }
            }
            .toList()
        assertEquals(
            "Use FieldLinearProgressIndicator / FieldCircularProgressIndicator (ui/FieldProgress.kt) so the " +
                "tinted track and the 4dp round stroke apply:\n" + offenders.joinToString("\n"),
            emptyList<String>(),
            offenders
        )
    }

    private fun sourceRoot(): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (path in listOf("src/main/java", "app/src/main/java", "android/app/src/main/java")) {
                val candidate = File(dir, path)
                if (File(candidate, "com/fieldrepository/app/ui/FieldProgress.kt").isFile) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found from ${File(".").absolutePath}")
    }
}
