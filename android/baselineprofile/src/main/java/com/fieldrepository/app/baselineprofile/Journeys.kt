package com.fieldrepository.app.baselineprofile

import android.util.Log
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File

internal const val TARGET = "com.fieldrepository.app"
private const val APP_NAME = "Field Repository"
private const val RECORDS_HEADER = "Update existing artisan"
private const val TAG = "BaselineJourney"
private val HOME = By.text("What would you like to do?")

internal object Journeys {
    private val permissions = listOf(
        "POST_NOTIFICATIONS",
        "RECORD_AUDIO",
        "CAMERA",
        "ACCESS_FINE_LOCATION",
        "ACCESS_COARSE_LOCATION",
        "ACCESS_LOCAL_NETWORK",
    )

    fun signIn() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val token = InstrumentationRegistry.getArguments().getString("perfToken")?.trim().orEmpty()
        check(token.isNotEmpty()) { "Pass the CI user's token as the perfToken instrumentation argument." }
        permissions.forEach { device.executeShellCommand("pm grant $TARGET android.permission.$it") }
        device.executeShellCommand("am start -W -n $TARGET/.MainActivity")
        device.waitForIdle(2_000)
        val reply = device.executeShellCommand(
            "am broadcast --include-stopped-packages -n $TARGET/.perf.PerfSignInReceiver --es token $token"
        )
        if ("result=1" !in reply) {
            val state = device.executeShellCommand("dumpsys package $TARGET").lineSequence()
                .filter { "PerfSignInReceiver" in it || "stopped=" in it }
                .map { it.trim() }
                .take(10)
                .toList()
            error("The sign-in receiver did not take the token: ${reply.trim()}. Package state: $state")
        }
        device.executeShellCommand("am force-stop $TARGET")
    }

    fun MacrobenchmarkScope.reachHome() {
        repeat(6) {
            if (device.sees(HOME, 5_000)) return
            passDoors(device)
        }
        if (device.sees(HOME, 20_000)) return
        val dump = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "no-home.xml")
        runCatching { device.dumpWindowHierarchy(dump) }
        val seen = runCatching { device.findObjects(By.clazz("android.widget.TextView")).mapNotNull { it.text }.take(30) }.getOrDefault(emptyList())
        error("Home never appeared. On screen: $seen")
    }

    fun MacrobenchmarkScope.walk() {
        step("scroll home") { scrollHome(device) }
        step("search") { search(device) }
        step("records") { records(device) }
        step("sessions") { sessions(device) }
        step("explorer") { explorer(device) }
    }

    private fun MacrobenchmarkScope.step(name: String, block: () -> Boolean) {
        val reached = runCatching { block() }.getOrElse { Log.w(TAG, "$name: ${it.message}"); false }
        Log.i(TAG, "$name: ${if (reached) "reached" else "not reached"}")
        backToHome(this)
    }

    private fun passDoors(device: UiDevice) {
        device.find(By.text("Agree and continue"))?.let { agree ->
            device.find(By.checkable(true))?.takeIf { !it.isChecked }?.click()
            device.waitForIdle(500)
            agree.click()
            device.waitForIdle(2_000)
            return
        }
        for (label in listOf("Skip", "Not now", "Later", "Close", "Got it", "Done")) {
            device.find(By.text(label))?.let { it.click(); device.waitForIdle(800); return }
        }
    }

    private fun backToHome(scope: MacrobenchmarkScope) {
        val device = scope.device
        repeat(5) {
            if (device.find(HOME) != null) return
            device.pressBack()
            device.waitForIdle(600)
        }
        if (device.find(HOME) == null) {
            scope.startActivityAndWait()
            device.sees(HOME, 15_000)
        }
    }

    private fun scrollHome(device: UiDevice): Boolean {
        repeat(3) { swipe(device, up = true) }
        repeat(3) { swipe(device, up = false) }
        return device.find(HOME) != null
    }

    private fun search(device: UiDevice): Boolean {
        val bar = device.find(By.desc("$APP_NAME. Search")) ?: return false
        bar.click()
        device.sees(By.desc("Search $APP_NAME"), 5_000)
        device.executeShellCommand("input text Meera")
        return device.sees(By.textStartsWith("Meera "), 10_000)
    }

    private fun records(device: UiDevice): Boolean {
        if (scrollTo(device, By.text("Artisan")) == null) {
            device.find(By.text("Records"))?.click()
            device.waitForIdle(800)
        }
        val update = nearest(device, "Artisan", "Update") ?: return false
        update.click()
        val opened = device.sees(By.text(RECORDS_HEADER), 15_000) ||
            device.sees(By.text("Update existing artisan"), 5_000)
        if (!opened) return false
        device.find(By.descStartsWith("Select artisan"))?.click()
        device.waitForIdle(1_500)
        repeat(3) { swipe(device, up = true) }
        return true
    }

    private fun sessions(device: UiDevice): Boolean {
        val start = scrollTo(device, By.text("New interview")) ?: run {
            device.find(By.text("Records"))?.click()
            device.waitForIdle(800)
            scrollTo(device, By.text("New interview"))
        } ?: return false
        start.click()
        val opened = device.sees(By.text("Sessions"), 15_000)
        if (opened) repeat(2) { swipe(device, up = true) }
        return opened
    }

    private fun explorer(device: UiDevice): Boolean {
        val browse = device.find(By.desc("Browse")) ?: return false
        browse.click()
        val data = device.wait(Until.findObject(By.text("Data")), 10_000) ?: return false
        data.click()
        val opened = device.sees(By.text("View data"), 15_000)
        if (opened) repeat(2) { swipe(device, up = true) }
        return opened
    }

    private fun scrollTo(device: UiDevice, selector: BySelector): UiObject2? {
        repeat(8) {
            device.find(selector)?.let { return it }
            swipe(device, up = true)
        }
        return device.find(selector)
    }

    private fun nearest(device: UiDevice, label: String, button: String): UiObject2? {
        val tile = scrollTo(device, By.text(label)) ?: return null
        val tileBounds = tile.visibleBounds
        return runCatching { device.findObjects(By.text(button)) }.getOrDefault(emptyList())
            .filter { it.visibleBounds.top >= tileBounds.top - 8 }
            .minByOrNull {
                val bounds = it.visibleBounds
                val dy = (bounds.centerY() - tileBounds.centerY()).toLong()
                val dx = (bounds.centerX() - tileBounds.centerX()).toLong()
                dy * dy * 4 + dx * dx
            }
    }

    private fun swipe(device: UiDevice, up: Boolean) {
        val x = device.displayWidth / 2
        val low = (device.displayHeight * 0.75).toInt()
        val high = (device.displayHeight * 0.35).toInt()
        if (up) device.swipe(x, low, x, high, 20) else device.swipe(x, high, x, low, 20)
        device.waitForIdle(400)
    }

    private fun UiDevice.find(selector: BySelector): UiObject2? = runCatching { findObject(selector) }.getOrNull()

    private fun UiDevice.sees(selector: BySelector, timeoutMs: Long): Boolean =
        runCatching { wait(Until.hasObject(selector), timeoutMs) == true }.getOrDefault(false)
}
