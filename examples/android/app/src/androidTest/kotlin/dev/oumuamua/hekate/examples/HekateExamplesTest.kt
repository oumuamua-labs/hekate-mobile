// SPDX-FileCopyrightText: 2026 Andrei Kochergin <andrei@oumuamua.dev>
// SPDX-FileCopyrightText: 2026 Oumuamua Labs <info@oumuamua.dev>
// SPDX-License-Identifier: MIT OR Apache-2.0

package dev.oumuamua.hekate.examples

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HekateExamplesTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val app = instrumentation.targetContext.packageName

    @Before
    fun launch() {
        val context = instrumentation.targetContext

        val intent = context.packageManager.getLaunchIntentForPackage(app)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

        assertNotNull("the app has no launch intent", intent)
        context.startActivity(intent)

        view("run")
    }

    @Test
    fun rsaSignatureMadeOnDeviceProvesAndVerifies() {
        runAndExpectThreeVerifiedProofs(codeRate = "1/2", reportName = "rsa")
    }

    @Test
    fun mlDsaSignatureMadeOnDeviceProvesAndVerifies() {
        view("statement_mldsa").click()

        val run = view("run")

        assumeTrue(view("status").text.orEmpty(), run.isEnabled)

        runAndExpectThreeVerifiedProofs(codeRate = "1/2", reportName = "ml-dsa")
    }

    @Test
    fun keccakPreimageProvesAndVerifies() {
        view("statement_keccak").click()

        runAndExpectThreeVerifiedProofs(codeRate = "1/2", reportName = "keccak")
    }

    @Test
    fun sha256PreimageOfChosenSizeAndRateProvesAndVerifies() {
        view("statement_sha256").click()
        choose("input_size", "256 B")
        choose("code_rate", "1/8")

        runAndExpectThreeVerifiedProofs(codeRate = "1/8", reportName = "sha256")

        assertTrue(
            "the report does not name the chosen size",
            view("report").text.contains("Input: 256 B"),
        )
    }

    @Test
    fun cancelStopsRunningProof() {
        view("run").click()
        view("cancel").click()

        assertNotNull(
            "the run did not report Cancelled",
            device.wait(Until.findObject(By.res(app, "status").text("Cancelled")), 30_000),
        )
    }

    private fun runAndExpectThreeVerifiedProofs(codeRate: String, reportName: String) {
        view("run").click()

        val verified = device.wait(
            Until.hasObject(By.res(app, "status").text("3 of 3 proofs verified")),
            180_000,
        )

        assertTrue("no verdict within 180 seconds, status: ${view("status").text}", verified)

        val report = view("report").text

        assertTrue(
            "the report does not name code rate $codeRate",
            report.contains("Code rate: $codeRate"),
        )

        keep(report, reportName)
    }

    private fun choose(spinner: String, item: String) {
        view(spinner).click()

        val option = device.wait(Until.findObject(By.text(item)), 10_000)

        assertNotNull("the $spinner list has no $item", option)
        option.click()
    }

    private fun keep(report: String, name: String) {
        val directory = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
            ?: return

        File(directory, "$name.txt").writeText(report)
    }

    private fun view(id: String): UiObject2 {
        val found = device.wait(Until.findObject(By.res(app, id)), 10_000)

        assertNotNull("no view $id", found)

        return found
    }
}