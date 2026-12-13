package com.fieldrepository.app.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fieldrepository.app.baselineprofile.Journeys.reachHome
import com.fieldrepository.app.baselineprofile.Journeys.walk
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Before
    fun signIn() = Journeys.signIn()

    @Test
    fun startup() = rule.collect(
        packageName = TARGET,
        maxIterations = 10,
        includeInStartupProfile = true,
    ) {
        pressHome()
        startActivityAndWait()
        reachHome()
    }

    @Test
    fun journeys() = rule.collect(
        packageName = TARGET,
        maxIterations = 6,
    ) {
        pressHome()
        startActivityAndWait()
        reachHome()
        walk()
    }
}
