package com.fieldrepository.app.questionnaire.portal

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BackupStoresTest {

    @Test
    fun `every store holding personal data is kept out of cloud backup and device transfer`() {
        val res = resDir()
        val extraction = File(res, "xml/data_extraction_rules.xml").readText()
        val cloud = extraction.substringAfter("<cloud-backup>").substringBefore("</cloud-backup>")
        val transfer = extraction.substringAfter("<device-transfer>").substringBefore("</device-transfer>")
        val legacy = File(res, "xml/backup_rules.xml").readText()
        val stores = listOf(
            "drafts/", "drafts-media/", "field-captures/", "outbox/", "transcripts/",
            "questionnaire-consent-queue.json", "questionnaire-forms-outbox.json", "questionnaire-recordings/",
            "questionnaire-start-drafts/", "workshop-setup-drafts/",
        )
        for ((name, rules) in listOf("cloud-backup" to cloud, "device-transfer" to transfer, "full-backup-content" to legacy)) {
            for (store in stores) {
                assertTrue("$name does not exclude $store", rules.contains("""<exclude domain="file" path="$store" />"""))
            }
        }
    }

    private fun resDir(): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            for (path in listOf("src/main/res", "app/src/main/res", "android/app/src/main/res")) {
                val candidate = File(dir, path)
                if (File(candidate, "xml/data_extraction_rules.xml").isFile) return candidate
            }
            dir = dir.parentFile
        }
        error("res/xml not found from ${File(".").absolutePath}")
    }
}
