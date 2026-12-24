package com.fieldrepository.app.e2e

import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

internal class Portal(
    val app: String,
    val home: String,
    val loginButton: String,
    val recordsGroup: Regex?,
    val recordTiles: List<String>,
    val listAnchors: Set<String>,
    val cameraScreens: Set<String>,
    val emptyList: Regex,
    val workshopTile: String,
    val neverTap: Set<String>,
    val drawerFeatures: Map<String, String>,
    val writesOnOpen: Map<String, String>,
    val features: List<Feature>,
)

internal class Feature(val name: String, val walk: Probe.() -> Unit)

internal class Probe(private val portal: Portal) {
    private val app = portal.app
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val args = InstrumentationRegistry.getArguments()
    private val pass = args.getString("pass") ?: "phone"
    private val gapsExcused = args.getString("featureGaps") == "true"
    @Suppress("DEPRECATION")
    private val out = File(instrumentation.context.externalMediaDirs.first(), "e2e/$pass").apply {
        deleteRecursively()
        mkdirs()
    }
    private val report = File(out, "report.jsonl")
    private val dp = instrumentation.context.resources.displayMetrics.density
    private var step = 0
    private var crashes = crashCount()
    private var anrs = anrCount()
    val failures = mutableListOf<String>()
    private val shards = (args.getString("shards")?.toIntOrNull() ?: 1).coerceAtLeast(1)
    private val shard = (args.getString("shard")?.toIntOrNull() ?: 0).coerceIn(0, shards - 1)
    private var deathChecked = shards > 1
    private val ran = File(out, "units.jsonl")
    private val owners = mutableMapOf<String, Int>()
    private var labels = emptyList<String>()
    private var tiles: Map<String, Int>? = null

    fun run() {
        timed("sign-in") { phase("sign-in") { signIn() } }
        if (failures.isNotEmpty()) return
        timed("discovery") { phase("discovery") { discover() } }
        phase("drawer") { drawer() }
        phase("records") { records() }
        phase("process death") { if (!deathChecked) settingsDeath() }
        phase("at a glance") { glance() }
        portal.features.forEach { feature -> owned(featureUnit(feature.name)) { phase(feature.name) { feature.walk(this) } } }
        owned(BACK_OUT) { phase("back out") { backOut() } }
        runCatching { device.setOrientationNatural() }
    }

    private fun discover() {
        labels = drawerLabels()
        if (labels.isEmpty()) note("Menu", "FAIL", "the menu showed no destinations") else note("Menu", "PASS", labels.joinToString(" | "))
        tiles = glanceTiles()
        val plan = mutableListOf<Pair<String, Double>>()
        labels.forEach { plan += menuUnit(it) to if (it in portal.writesOnOpen) 0.0 else 1.0 }
        portal.recordTiles.forEachIndexed { index, tile ->
            plan += recordUnit(tile) to (if (tile == portal.workshopTile) 2.0 else 1.5) + (if (index == 0) 0.5 else 0.0)
        }
        tiles?.forEach { (label, count) -> plan += glanceUnit(label) to if (count == 0) 0.0 else 1.5 }
        portal.features.forEach { plan += featureUnit(it.name) to 2.0 }
        plan += BACK_OUT to 0.2
        assign(plan)
        deathChecked = !owns(portal.recordTiles.firstOrNull()?.let { recordUnit(it) } ?: BACK_OUT)
    }

    private fun assign(plan: List<Pair<String, Double>>) {
        val load = DoubleArray(shards)
        plan.withIndex()
            .sortedWith(compareByDescending<IndexedValue<Pair<String, Double>>> { it.value.second }.thenBy { it.index })
            .forEach { (_, unit) ->
                val target = load.indices.minByOrNull { load[it] } ?: 0
                owners[unit.first] = target
                load[target] += unit.second
            }
        File(out, "plan.jsonl").writeText(
            plan.joinToString("") { (unit, weight) -> "${JSONObject().put("unit", unit).put("weight", weight).put("owner", owners[unit])}\n" }
        )
    }

    private fun owns(unit: String) = if (owners.isEmpty()) shards == 1 else owners[unit] == shard

    private fun owned(unit: String, block: () -> Unit) {
        if (owns(unit)) timed(unit, block)
    }

    private fun timed(unit: String, block: () -> Unit) {
        val start = SystemClock.uptimeMillis()
        try {
            block()
        } finally {
            ran.appendText("${JSONObject().put("unit", unit).put("ms", SystemClock.uptimeMillis() - start)}\n")
        }
    }

    private fun menuUnit(label: String) = "menu: $label"

    private fun recordUnit(tile: String) = "records: $tile"

    private fun glanceUnit(label: String) = "at a glance: $label"

    private fun featureUnit(name: String) = "feature: $name"

    private fun phase(name: String, block: () -> Unit) {
        Log.i(TAG, "phase $name")
        try {
            block()
        } catch (failure: Throwable) {
            record(name, "FAIL", "the journey stopped: ${failure.javaClass.simpleName}: ${failure.message}", "", null)
            runCatching { device.setOrientationNatural() }
            runCatching { recover() }
        }
    }

    fun look(
        name: String,
        feature: String? = null,
        same: Snapshot? = null,
        marker: String? = null,
        signInScreen: Boolean = false,
        from: Snapshot? = null,
        gone: Set<String> = emptySet(),
    ): Snapshot {
        step++
        if (from != null) waitFor(15_000) { it.words != from.words }
        val seen = settle()
        val slug = "%03d-%s".format(step, name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(60))
        runCatching { device.takeScreenshot(File(out, "$slug.png"), 0.5f, 85) }
        File(out, "$slug.xml").writeBytes(seen.xml)
        val problems = mutableListOf<String>()
        val died = died()
        if (died != null) problems += died
        val front = device.currentPackageName
        if (front != app) {
            problems += "the app is not in front ($front)"
        } else {
            if (seen.texts.distinct().size < 2 && name.substringBefore(",") !in portal.cameraScreens) problems += "blank screen"
            seen.texts.firstOrNull { ERROR.containsMatchIn(it) && !NOTICE.containsMatchIn(it) }?.let { problems += "error state: ${it.take(160)}" }
            if (!signInScreen && onSignIn(seen)) problems += "the app is on the sign-in screen"
            if (same != null && seen.overlap(same) < 0.5) problems += "the screen changed (text overlap ${"%.2f".format(seen.overlap(same))})"
            if (marker != null && seen.words.none { it.contains(marker, ignoreCase = true) }) problems += "\"$marker\" is not on the screen"
            if (from != null && seen.words == from.words) problems += "the screen did not change after the tap"
            seen.texts.firstOrNull { it in gone }?.let { problems += "still on the previous screen (\"$it\" is showing)" }
        }
        val verdict = when {
            problems.isEmpty() -> "PASS"
            died == null && feature != null && gapsExcused -> "EXPECTED"
            else -> "FAIL"
        }
        record(name, verdict, problems.joinToString("; "), slug, feature)
        if (died != null) recover()
        return seen
    }

    fun note(name: String, verdict: String, why: String, feature: String? = null, shot: String = "") = record(name, verdict, why, shot, feature)

    fun capture(name: String): String {
        step++
        val seen = settle(10_000)
        val slug = "%03d-%s".format(step, name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(60))
        runCatching { device.takeScreenshot(File(out, "$slug.png"), 0.5f, 85) }
        File(out, "$slug.xml").writeBytes(seen.xml)
        return slug
    }

    fun press(node: Node, name: String, feature: String? = null, across: Float = 0.5f): Boolean {
        if (tap(node, across)) return true
        val verdict = if (feature != null && gapsExcused) "EXPECTED" else "FAIL"
        note(name, verdict, "could not tap \"${node.label.take(60)}\": it kept moving or lay under another control", feature, capture("$name, tap refused"))
        return false
    }

    private fun record(name: String, verdict: String, why: String, shot: String, feature: String?) {
        val line = JSONObject()
            .put("pass", pass)
            .put("step", step)
            .put("screen", name)
            .put("verdict", verdict)
            .put("why", why)
            .put("shot", shot)
            .put("feature", feature ?: "")
        report.appendText("$line\n")
        Log.i(TAG, "$verdict $name $why")
        if (verdict == "FAIL") failures += "$name: $why"
    }

    private fun signIn() {
        val account = sh("cat $ACCOUNT").lines().map { it.trim() }.filter { it.isNotEmpty() }
        sh("rm -f $ACCOUNT")
        check(account.size == 2) { "the account file was not on the device" }
        val email = String(Base64.decode(account[0], Base64.DEFAULT))
        val password = String(Base64.decode(account[1], Base64.DEFAULT))
        launch()
        val first = waitFor(90_000) { it.named(portal.loginButton).isNotEmpty() || atHome(it) || it.named(AGREE).isNotEmpty() || it.dialog }
        if (first != null && first.named(portal.loginButton).isNotEmpty() && onSignIn(first)) {
            look("Sign-in", signInScreen = true)
            check(type(0, email) && type(1, password)) { "the sign-in fields did not take the account" }
            if ("mInputShown=true" in sh("dumpsys input_method")) device.pressBack()
            val button = snap().named(portal.loginButton).maxByOrNull { it.bounds.top } ?: error("no ${portal.loginButton} button")
            check(tap(button)) { "the ${portal.loginButton} button did not hold still" }
            val after = waitFor(90_000) { !onSignIn(it) || it.says(ERROR) != null || it.says(SIGN_IN_REFUSED) != null }
            if (after == null || onSignIn(after)) {
                val why = after?.let { it.says(ERROR) ?: it.says(SIGN_IN_REFUSED) } ?: "no answer within 90 seconds"
                note("Sign-in", "FAIL", "the publishing account could not sign in: ${why.take(160)}")
                return
            }
        }
        for (attempt in 1..10) {
            val seen = settle(20_000)
            if (onSignIn(seen)) {
                val why = seen.says(ERROR) ?: seen.says(SIGN_IN_REFUSED) ?: "the sign-in screen stayed"
                note("Sign-in", "FAIL", "the publishing account could not sign in: ${why.take(160)}")
                return
            }
            if (seen.named(AGREE).isNotEmpty()) {
                consent(seen)
                continue
            }
            if (passDoor(seen)) continue
            if (atHome(seen)) {
                look("Dashboard")
                return
            }
            SystemClock.sleep(1_500)
        }
        look("Dashboard")
        error("the dashboard did not appear after sign-in")
    }

    private fun type(index: Int, value: String): Boolean {
        val fields = mutableListOf<AccessibilityNodeInfo>()
        fun walk(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (node.isEditable) fields += node
            for (child in 0 until node.childCount) walk(node.getChild(child))
        }
        walk(instrumentation.uiAutomation.rootInActiveWindow)
        val field = fields.sortedBy { Rect().also(it::getBoundsInScreen).top }.getOrNull(index) ?: return false
        val text = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, text)
    }

    private fun consent(seen: Snapshot) {
        look("Usage consent prompt")
        if (seen.named(DECLINE).isNotEmpty()) seen.nodes.firstOrNull { it.checkable && !it.checked }?.let { tap(it) }
        val agree = snap().named(AGREE).maxByOrNull { it.bounds.top } ?: return
        if (!press(agree, "Usage consent answered agree", "usage")) return
        val answered = waitFor(30_000) { it.named(AGREE).isEmpty() && it.named(DECLINE).isEmpty() }
        note("Usage consent answered agree", if (answered != null) "PASS" else "FAIL", if (answered != null) "" else "the prompt stayed after Agree and continue", "usage")
    }

    private fun drawer() {
        if (labels.isEmpty()) return
        for (label in labels) owned(menuUnit(label)) { destination(label) }
        portal.drawerFeatures.forEach { (label, feature) ->
            if (label !in labels) note(label, "HIDDEN", "not in the menu: the server has this feature switched off", feature)
        }
    }

    private fun destination(label: String) {
        val feature = portal.drawerFeatures[label]
        val writes = portal.writesOnOpen[label]
        if (writes != null) {
            note(label, "FAIL", "not opened: $writes", feature)
            return
        }
        if (!home()) return
        val before = snap()
        val refused = goDrawer(label)
        if (refused != null) {
            note(label, "FAIL", refused.first, feature, refused.second)
            return
        }
        val seen = look(label, feature, from = before)
        rotate(label, feature, seen)
        backHome(label)
    }

    private fun drawerLabels(): List<String> {
        if (!home()) return emptyList()
        val sheet = sheet(openDrawer() ?: return emptyList())
        toTop(sheet)
        val labels = linkedSetOf<String>()
        var quiet = 0
        var toggled = false
        while (quiet < 2 && labels.size < 80) {
            val before = labels.size
            val seen = snap()
            val toggle = seen.nodes.firstOrNull { it.checkable && it.key == ADMIN_VIEW && !it.checked }
            if (toggle != null && !toggled) {
                toggled = true
                if (!tap(toggle)) {
                    note("Admin view switched on", "FAIL", "the Admin view switch did not hold still", shot = capture("Admin view"))
                    continue
                }
                note("Admin view switched on", "PASS", "a local display setting")
                toTop(sheet)
                quiet = 0
                continue
            }
            seen.nodes
                .filter { it.clickable && !it.checkable && sheet.contains(it.bounds.centerX(), it.bounds.centerY()) }
                .map { it.key }
                .filter { it.isNotEmpty() && it !in portal.neverTap }
                .forEach { labels += it }
            quiet = if (labels.size == before) quiet + 1 else 0
            swipe(sheet, up = true)
        }
        device.pressBack()
        return labels.toList()
    }

    fun goDrawer(label: String): Pair<String, String>? {
        val opened = openDrawer() ?: return "the menu did not open" to capture("$label, menu")
        val sheet = sheet(opened)
        toTop(sheet)
        var seen = snap()
        for (attempt in 1..14) {
            val row = seen.nodes.firstOrNull { it.clickable && !it.checkable && it.key == label && sheet.contains(it.bounds.centerX(), it.bounds.centerY()) }
            val low = row != null && row.bounds.centerY() > sheet.top + sheet.height() * 0.7
            if (row != null && !low) return pick(label, row)
            swipe(sheet, up = true, reach = if (row != null) 0.3 else 0.55)
            val now = snap()
            if (now.words == seen.words) {
                if (row != null) return pick(label, row)
                break
            }
            seen = now
        }
        val shot = capture("$label, menu")
        device.pressBack()
        return "the row was not found in the menu" to shot
    }

    private fun pick(label: String, row: Node): Pair<String, String>? {
        if (!tap(row)) return "the menu row kept moving or lay under another control" to capture("$label, menu")
        if (waitFor(15_000) { seen -> !drawerOpen(seen) } != null) return null
        return "the menu stayed open after its row was tapped" to capture("$label, menu")
    }

    private fun toTop(area: Rect) {
        var before = snap().words
        repeat(10) {
            swipe(area, up = false)
            val now = snap().words
            if (now == before) return
            before = now
        }
    }

    private fun openDrawer(): Snapshot? {
        val seen = snap()
        if (drawerOpen(seen)) return seen
        val menu = seen.named(MENU).firstOrNull() ?: return null
        if (!tap(menu)) return null
        return waitFor(8_000) { drawerOpen(it) }
    }

    private fun drawerOpen(seen: Snapshot) = seen.named(LOGOUT).isNotEmpty()

    private fun sheet(seen: Snapshot): Rect {
        var node = seen.named(LOGOUT).firstOrNull()
        while (node != null) {
            val box = node.bounds
            if (box.height() > device.displayHeight * 0.6 && box.width() < device.displayWidth * 0.95) return box
            node = node.parent
        }
        return Rect(0, 0, (device.displayWidth * 0.7).toInt(), device.displayHeight)
    }

    private fun records() {
        for (tile in portal.recordTiles) owned(recordUnit(tile)) { openRecords(tile) }
    }

    private fun openRecords(tile: String) {
        if (!home()) return
        val update = tileUpdate(tile)
        if (update == null) {
            note("$tile list", "SKIPPED", "no $tile tile with Update on the dashboard")
            return
        }
        val dashboard = snap()
        if (!press(update, "$tile list")) {
            backHome("$tile list")
            return
        }
        val list = look("$tile list", from = dashboard)
        if (atHome(list)) {
            note("$tile record", "FAIL", "Update on the $tile tile did not open its list")
            return
        }
        if (list.says(portal.emptyList) != null) {
            note("$tile record", "SKIPPED", "the list is empty")
            backHome("$tile list")
            return
        }
        if (scrollToNode { it.text.trim() in portal.listAnchors } == null) {
            note("$tile record", "FAIL", "Update on the $tile tile opened a screen without its list of recent records", shot = capture("$tile list, no recent records"))
            backHome("$tile list")
            return
        }
        val rows = settle(10_000)
        val anchor = rows.nodes.filter { it.text.trim() in portal.listAnchors }.maxOfOrNull { it.bounds.bottom }
        val row = anchor?.let { firstCard(rows, it, texts = 1) }
        if (row == null) {
            note("$tile record", "FAIL", "dead end: the list shows records but none can be opened", shot = capture("$tile list, no record row"))
            backHome("$tile list")
            return
        }
        val title = row.title.substringBefore(" · ").substringBefore(", ").trim().take(24)
        if (!press(row, "$tile record", across = 0.3f)) {
            backHome("$tile list")
            return
        }
        val view = look("$tile record", marker = title, from = rows, gone = portal.listAnchors)
        if (!deathChecked && device.currentPackageName == app) {
            deathChecked = true
            processDeath("$tile record", view, title, portal.listAnchors)
        }
        if (tile == portal.workshopTile) workshopReport()
        device.pressBack()
        settle(15_000)
        if (scrollToNode { it.text.trim() in portal.listAnchors } == null) {
            note("$tile record back", "FAIL", "system back from the record did not return to the $tile list", shot = capture("$tile record, back"))
        }
        backHome("$tile list")
    }

    private fun tileUpdate(tile: String): Node? {
        val group = portal.recordsGroup
        for (attempt in 1..3) {
            val toggle = group?.let { pattern -> scrollToNode { pattern.containsMatchIn(it.desc) } }
            if (group != null && toggle != null && toggle.desc.startsWith("Show")) {
                tap(toggle)
                waitFor(10_000) { seen -> seen.nodes.any { group.containsMatchIn(it.desc) && it.desc.startsWith("Hide") } }
                settle(10_000)
            }
            val update = scrollTo(tile)?.let { nearest(snap(), it, UPDATE) }
            if (update != null || toggle == null) return update
            toTop(content())
        }
        return null
    }

    private fun workshopReport() {
        val button = scrollToNode { it.called(REPORT) && tappable(it) != null }?.let { tappable(it) }
        if (button == null) {
            note(REPORT, if (gapsExcused) "EXPECTED" else "FAIL", "the workshop has no $REPORT button", "report", capture("$REPORT, no button"))
            return
        }
        val before = snap()
        if (!press(button, REPORT, "report")) return
        look(REPORT, "report", from = before, marker = REPORT_MARKER)
        device.pressBack()
        settle(10_000)
    }

    private fun settingsDeath() {
        val seen = openFromDrawer(SETTINGS, null) ?: return
        deathChecked = true
        processDeath(SETTINGS, look(SETTINGS), seen.texts.firstOrNull { it.length > 3 } ?: SETTINGS, emptySet())
        backHome(SETTINGS)
    }

    private fun processDeath(name: String, before: Snapshot, marker: String, previous: Set<String>) {
        device.pressHome()
        SystemClock.sleep(2_000)
        var gone = false
        for (attempt in 1..10) {
            sh("am kill $app")
            SystemClock.sleep(800)
            if (sh("pidof $app").isBlank()) {
                gone = true
                break
            }
        }
        if (!gone) {
            note("$name after process death", "FAIL", "the app process survived am kill")
            launch()
            return
        }
        sh("am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n $app/.MainActivity")
        look("$name after process death", same = before, marker = marker, gone = previous)
    }

    private fun glanceTiles(): Map<String, Int>? {
        if (!home()) return null
        val found = linkedMapOf<String, Int>()
        repeat(8) {
            snap().nodes.forEach { node ->
                STAT.find(node.desc)?.let { found[it.groupValues[1]] = it.groupValues[2].replace(",", "").toIntOrNull() ?: 0 }
            }
            swipe(content(), up = true)
        }
        return found
    }

    private fun glance() {
        val found = tiles ?: return
        if (found.isEmpty()) {
            note("At a glance", "SKIPPED", "no At a glance tiles on the dashboard")
            return
        }
        for ((label, count) in found) owned(glanceUnit(label)) { glanceTile(label, count) }
    }

    private fun glanceTile(label: String, count: Int) {
        if (count == 0) {
            note("At a glance: $label", "SKIPPED", "the count is 0")
            return
        }
        if (!home()) return
        val tile = scrollToNode { STAT.find(it.desc)?.groupValues?.get(1) == label } ?: return
        val dashboard = snap()
        if (!press(tile, "At a glance: $label results")) {
            backHome("At a glance: $label")
            return
        }
        val shown = look("At a glance: $label results", from = dashboard)
        if (atHome(shown)) {
            note("At a glance: $label record", "FAIL", "the $label tile did not open a search")
            return
        }
        val row = scrollToNode { it.text.trim().endsWith(OPEN_ROW) }
        if (row == null) {
            note("At a glance: $label record", "FAIL", "dead end: the tile counts $count but the search opens no record", shot = capture("At a glance: $label, no record row"))
            backHome("At a glance: $label")
            return
        }
        val card = tappable(row) ?: row
        val title = card.title.removeSuffix(OPEN_ROW).trim().substringBefore(" · ").substringBefore(", ").take(24)
        val results = snap()
        if (!press(card, "At a glance: $label record", across = 0.3f)) {
            backHome("At a glance: $label")
            return
        }
        look("At a glance: $label record", from = results, marker = title.takeIf { it.length >= 3 })
        backHome("At a glance: $label record")
    }

    private fun backOut() {
        if (!home()) return
        device.pressBack()
        SystemClock.sleep(2_000)
        val died = died()
        note("System back from the dashboard", if (died == null) "PASS" else "FAIL", died ?: "")
        launch()
        home()
    }

    fun rotate(name: String, feature: String?, before: Snapshot) {
        runCatching { device.setOrientationLeft() }
        SystemClock.sleep(1_500)
        look("$name, rotated", feature, same = before)
        runCatching { device.setOrientationNatural() }
        SystemClock.sleep(1_000)
    }

    fun openFromDrawer(label: String, feature: String?): Snapshot? {
        if (!home()) return null
        goDrawer(label)?.let { (why, shot) ->
            val hidden = feature != null && why == "the row was not found in the menu"
            note(label, if (hidden) "HIDDEN" else "FAIL", if (hidden) "not in the menu" else why, feature, shot)
            return null
        }
        return settle()
    }

    fun openFirst(name: String, feature: String?, below: Int, empty: Regex? = null): Snapshot? {
        val seen = settle()
        val row = firstCard(seen, below)
        if (row == null) {
            val verdict = when {
                empty != null && seen.says(empty) != null -> "SKIPPED"
                feature != null && gapsExcused -> "EXPECTED"
                else -> "FAIL"
            }
            note(name, verdict, if (verdict == "SKIPPED") "the list is empty" else "dead end: nothing in the list can be opened", feature)
            return null
        }
        val title = row.title.substringBefore(" · ").substringBefore(", ").trim().take(24)
        if (!press(row, name, feature, 0.3f)) return null
        return look(name, feature, from = seen, marker = title.takeIf { it.length >= 3 })
    }

    fun openNamed(name: String, feature: String?, target: String, levels: Int = 1, marker: String? = null): Snapshot? {
        for (level in 0..levels) {
            scrollToNode { it.called(target) && tappable(it) != null }?.let { found ->
                val button = tappable(found) ?: found
                val before = snap()
                if (!press(button, name, feature)) return null
                return look(name, feature, from = before, marker = marker)
            }
            if (level == levels) break
            val seen = settle()
            val row = firstCard(seen, (device.displayHeight * 0.07).toInt())
            if (row == null) {
                if (level == 0) {
                    note(name, "SKIPPED", "the list has nothing to open", feature)
                    return null
                }
                break
            }
            if (!press(row, name, feature, 0.3f)) return null
            if (waitFor(15_000) { it.words != seen.words } == null) {
                note(name, "FAIL", "tapping \"${row.title.take(60)}\" did not open it", feature, capture("$name, row did not open"))
                return null
            }
            settle()
        }
        note(name, if (feature != null && gapsExcused) "EXPECTED" else "FAIL", "\"$target\" could not be reached", feature, capture("$name, not reached"))
        return null
    }

    private fun tappable(node: Node): Node? =
        generateSequence(node) { it.parent }
            .firstOrNull { it.clickable }
            ?.takeIf { !it.checkable && it.bounds.height() < device.displayHeight * 0.4 }

    fun anchorBottom(name: String): Int =
        snap().nodes.filter { it.called(name) }.minOfOrNull { it.bounds.bottom } ?: (device.displayHeight * 0.12).toInt()

    fun backHome(name: String) {
        for (press in 1..6) {
            val seen = settle(12_000)
            if (passDoor(seen)) continue
            if (atHome(seen) || scrolledHome(seen)) return
            if (device.currentPackageName != app) {
                note("$name, back", "FAIL", "system back left the app before reaching the dashboard")
                recover()
                return
            }
            device.pressBack()
        }
        note("$name, back", "FAIL", "system back did not reach the dashboard")
        recover()
    }

    fun home(): Boolean {
        for (attempt in 1..8) {
            if (device.currentPackageName != app) launch()
            val seen = settle(15_000)
            if (passDoor(seen)) continue
            if (atHome(seen) || scrolledHome(seen)) return true
            device.pressBack()
        }
        val reached = atHome(settle(15_000))
        if (!reached) note("Dashboard", "FAIL", "the dashboard could not be reached")
        return reached
    }

    private fun scrolledHome(seen: Snapshot): Boolean {
        if (seen.named(MENU).isEmpty() || drawerOpen(seen) || seen.dialog || seen.named(BACK).isNotEmpty()) return false
        toTop(content())
        return atHome(snap())
    }

    private fun atHome(seen: Snapshot) = !seen.dialog && !drawerOpen(seen) && seen.named(portal.home).isNotEmpty()

    private fun onSignIn(seen: Snapshot) =
        seen.named(portal.loginButton).isNotEmpty() && seen.nodes.count { it.cls.endsWith("EditText") } >= 2

    private fun passDoor(seen: Snapshot): Boolean {
        if (seen.named(AGREE).isNotEmpty()) {
            consent(seen)
            return true
        }
        val doors = if (seen.dialog) DOORS else SAFE_DOORS
        for (label in doors) {
            seen.named(label).maxByOrNull { it.bounds.top }?.let {
                if (tap(it)) return true
            }
        }
        return false
    }

    private fun recover() {
        launch()
        home()
    }

    private fun launch() {
        sh("am start -W -n $app/.MainActivity")
        SystemClock.sleep(1_500)
    }

    fun scrollTo(name: String): Node? = scrollToNode { it.called(name) }

    private fun scrollToNode(match: (Node) -> Boolean): Node? {
        val area = content()
        val comfortable = area.top + (area.height() * 0.6).toInt()
        var seen = snap()
        repeat(12) {
            val found = seen.nodes.firstOrNull { match(it) && area.contains(it.bounds.centerX(), it.bounds.centerY()) }
            if (found != null && found.bounds.centerY() <= comfortable) return found
            swipe(area, up = true, reach = if (found != null) 0.3 else 0.55)
            val now = snap()
            if (now.words == seen.words) return now.nodes.firstOrNull { match(it) && area.contains(it.bounds.centerX(), it.bounds.centerY()) }
            seen = now
        }
        return null
    }

    private fun nearest(seen: Snapshot, label: Node, button: String): Node? {
        val anchor = label.bounds
        return seen.named(button)
            .filter { it.bounds.top >= anchor.top - (8 * dp).toInt() }
            .minByOrNull {
                val dy = (it.bounds.centerY() - anchor.centerY()).toLong()
                val dx = (it.bounds.centerX() - anchor.centerX()).toLong()
                dy * dy * 4 + dx * dx
            }
    }

    private fun firstCard(seen: Snapshot, below: Int, texts: Int = 2): Node? {
        val floor = content().bottom
        return seen.nodes
            .filter { it.clickable && !it.checkable && it.tree().none { node -> node.cls.endsWith("EditText") } }
            .filter { it.bounds.top >= below && it.bounds.bottom <= floor + (8 * dp).toInt() }
            .filter { it.bounds.width() >= device.displayWidth * 0.4 && it.bounds.height() >= 40 * dp }
            .filter { it.tree().count { node -> node.text.isNotBlank() } >= texts }
            .filter { val title = it.title; title.isNotEmpty() && !DENY.containsMatchIn(title) && it.key !in portal.neverTap }
            .minByOrNull { it.bounds.top }
    }

    private fun content(): Rect {
        val seen = snap()
        val island = seen.named(MENU).minOfOrNull { it.bounds.top } ?: device.displayHeight
        return Rect(0, (device.displayHeight * 0.07).toInt(), device.displayWidth, island)
    }

    fun tap(node: Node, across: Float = 0.5f): Boolean {
        val target = steady(node)
        if (target == null) {
            Log.w(TAG, "not tapping ${node.label}: it did not hold still")
            return false
        }
        val x = target.bounds.left + (target.bounds.width() * across).toInt()
        val y = target.bounds.centerY()
        val seen = snap()
        val mine = locate(seen, target)
        if (mine == null) {
            Log.w(TAG, "not tapping ${target.label}: it left the screen")
            return false
        }
        val acting = generateSequence(mine) { it.parent }.firstOrNull { it.clickable || it.checkable } ?: mine
        val window = generateSequence(mine) { it.parent }.last()
        val above = generateSequence(acting) { it.parent }.toSet()
        val drawnAfter = seen.nodes.dropWhile { it !== acting }.drop(1)
        val rival = drawnAfter.firstOrNull { other ->
            (other.clickable || other.checkable) && other.bounds.contains(x, y) && other !in above &&
                other.bounds != acting.bounds && generateSequence(other) { it.parent }.last() === window
        }
        if (rival != null) {
            Log.w(TAG, "not tapping ${target.label}: the point lies on ${rival.label.ifEmpty { rival.cls }}")
            return false
        }
        Log.i(TAG, "tap \"${target.label.take(60)}\" at $x,$y")
        device.click(x, y)
        device.waitForIdle(1_000)
        SystemClock.sleep(400)
        return true
    }

    private fun steady(node: Node): Node? {
        repeat(6) {
            val first = locate(snap(), node)
            SystemClock.sleep(400)
            val second = locate(snap(), node)
            if (first != null && second != null && first.bounds == second.bounds) return second
        }
        return null
    }

    private fun locate(seen: Snapshot, node: Node): Node? =
        seen.nodes
            .filter { it.text == node.text && it.desc == node.desc && it.cls == node.cls && it.checkable == node.checkable && it.label == node.label }
            .minByOrNull { Math.abs(it.bounds.centerY() - node.bounds.centerY()) + Math.abs(it.bounds.centerX() - node.bounds.centerX()) }

    private fun swipe(area: Rect, up: Boolean, reach: Double = 0.55) {
        val x = area.centerX()
        val low = area.top + (area.height() * 0.8).toInt()
        val high = area.top + (area.height() * (0.8 - reach)).toInt()
        if (up) device.swipe(x, low, x, high, 60) else device.swipe(x, high, x, low, 60)
        device.waitForIdle(500)
        var before = layout(snap())
        repeat(8) {
            SystemClock.sleep(350)
            val now = layout(snap())
            if (now == before) return
            before = now
        }
    }

    private fun layout(seen: Snapshot): List<String> = seen.nodes.map { "${it.text}|${it.desc}|${it.bounds.top}" }

    fun settle(limitMs: Long = 30_000): Snapshot {
        val end = SystemClock.uptimeMillis() + limitMs
        var previous: List<String>? = null
        var steady = 0
        while (true) {
            device.waitForIdle(500)
            val now = snap()
            val busy = now.texts.any { LOADING.containsMatchIn(it) } ||
                now.nodes.any { it.cls.endsWith("ProgressBar") && it.bounds.width() <= it.bounds.height() * 1.3 }
            steady = if (!busy && now.words == previous) steady + 1 else 0
            if (steady >= 2) return now
            if (SystemClock.uptimeMillis() > end) return now
            previous = if (busy) null else now.words
            SystemClock.sleep(if (busy) 1_000 else 600)
        }
    }

    private fun waitFor(limitMs: Long, test: (Snapshot) -> Boolean): Snapshot? {
        val end = SystemClock.uptimeMillis() + limitMs
        while (SystemClock.uptimeMillis() < end) {
            val seen = snap()
            if (test(seen)) return seen
            SystemClock.sleep(700)
        }
        return null
    }

    private fun snap(): Snapshot {
        repeat(3) {
            val bytes = ByteArrayOutputStream()
            val dumped = runCatching { device.dumpWindowHierarchy(bytes) }.isSuccess
            if (dumped) return Snapshot(bytes.toByteArray(), app)
            SystemClock.sleep(300)
        }
        return Snapshot(ByteArray(0), app)
    }

    private fun died(): String? {
        val nowCrashes = crashCount()
        val nowAnrs = anrCount()
        val why = when {
            nowCrashes > crashes -> "FATAL EXCEPTION in the app"
            nowAnrs > anrs -> "ANR in the app"
            else -> null
        }
        crashes = nowCrashes
        anrs = nowAnrs
        return why
    }

    private fun crashCount() = sh("logcat -d -b crash").lineSequence().count { "Process: $app," in it || ">>> $app <<<" in it }

    private fun anrCount() = sh("logcat -d -b events -s am_anr").lineSequence().count { ",$app," in it }

    private fun sh(command: String): String = runCatching { device.executeShellCommand(command) }.getOrDefault("")

    private companion object {
        const val TAG = "E2E"
        const val ACCOUNT = "/data/local/tmp/e2e-account"
        const val BACK_OUT = "back out"
        const val AGREE = "Agree and continue"
        const val DECLINE = "Decline and continue"
        const val MENU = "Open menu"
        const val LOGOUT = "Logout"
        const val BACK = "Back"
        const val SETTINGS = "Settings"
        const val ADMIN_VIEW = "Admin view"
        const val UPDATE = "Update"
        const val OPEN_ROW = "Open ›"
        const val REPORT = "Field-visit report"
        const val REPORT_MARKER = "Who was interviewed"
        val SAFE_DOORS = listOf("Skip", "Not now", "Later", "Keep draft", "Leave", "Got it")
        val DOORS = SAFE_DOORS + listOf("Close", "Cancel")
        val STAT = Regex("""^(.+): ([\d,]+)\. Opens a search of the .+$""")
        val LOADING = Regex("""(?i)^(loading|fetching|searching|signing in|opening|preparing|checking|recording your answer)\b""")
        val NOTICE = Regex("""^Filled with your latest""")
        val SIGN_IN_REFUSED = Regex("""(?i)(incorrect|invalid|wrong|not recognised|locked|too many)""")
        val ERROR = Regex(
            """(?i)(couldn'?t (load|open|respond|be found)|could not (load|open|be loaded|be found)|unable to load|""" +
                """something went wrong|sign-in expired|don'?t have permission|can'?t open this|server is busy|""" +
                """server couldn'?t respond|failed to load|you'?re offline)"""
        )
        val DENY = Regex(
            """(?i)^(new|create|add|save|submit|delete|remove|upload|record|send|approve|reject|share|export|download|""" +
                """import|generate|make|ask|start|join|invite|push|log ?out|sign out|withdraw|mark|turn|decline|revise|""" +
                """merge|publish|discard|update|edit|set up|scan|take|capture|request|assign|restore|archive|finish|""" +
                """retry|sync|clear|reset|change|enable|disable|accept|confirm|apply|copy|move|link|unlink|pin|follow|""" +
                """close|cancel|back|show|hide|filter|sort|refresh)\b"""
        )
    }
}
