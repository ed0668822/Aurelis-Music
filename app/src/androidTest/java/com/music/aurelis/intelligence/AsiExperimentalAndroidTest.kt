// SPDX-License-Identifier: LGPL-3.0-or-later
package com.music.aurelis.intelligence

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.music.aurelis.streamintelligence.android.AsiExperimentalModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AsiExperimentalAndroidTest {
    @Test fun bundledExperimentalModelPassesLocalInference() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(AsiExperimentalModel.Result.PASSED, AsiExperimentalModel.selfTest(context, throwOnFailure = true))
    }
}
