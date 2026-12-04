// SPDX-FileCopyrightText: 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

package com.music.aurelis.streamintelligence.learning

import com.music.aurelis.streamintelligence.integration.*
import com.music.aurelis.streamintelligence.validation.*
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class LearningIntegrationTest {
    private val context = LearningContext(NetworkContext.WIFI, RequestContext.FOREGROUND)
    private val arm = EligibleArm(ProviderArm.NEWPIPE, "0.26.3")
    private fun row(ms: Int) = Experience(arm.arm, context, arm.version, true, true, ms, recordedAtMs = ms.toLong())

    @Test fun persistsBoundedMemoryAndResetsOnlyAsi() {
        val dir = Files.createTempDirectory("asi-test").toFile()
        try {
            val central = dir.resolve("central.keep").apply { writeText("unchanged") }
            val store = ExperienceStore(dir, 2)
            store.append(row(100));store.append(row(200));store.append(row(300))
            val loaded = ExperienceStore(dir, 2)
            assertEquals(listOf(row(200), row(300)), loaded.snapshot())
            assertFalse(loaded.clear(false))
            assertEquals(2, loaded.snapshot().size)
            assertTrue(loaded.clear(true))
            assertEquals(emptyList(), ExperienceStore(dir).snapshot())
            assertEquals("unchanged", central.readText())
        } finally { dir.deleteRecursively() }
    }

    @Test fun rejectsNonAttributableOrContradictoryExperience() {
        assertFailsWith<IllegalArgumentException> {
            Experience(arm.arm, context, arm.version, false, false, 100, FailureCode.E017)
        }
        assertFailsWith<IllegalArgumentException> {
            Experience(arm.arm, context, arm.version, false, true, 100)
        }
    }

    @Test fun expiredTimeoutsNoLongerPenalizeTheProvider() {
        val sample = Experience(arm.arm, context, arm.version, false, false, 100, FailureCode.E007,
            recordedAtMs = 1_000)
        assertEquals(1, ContextualBandit.statistics(listOf(sample), context, arm, nowMs = 2_000).attempts)
        assertEquals(0, ContextualBandit.statistics(listOf(sample), context, arm, nowMs = 1_000_000).attempts)
    }

    @Test fun banditRanksOnlyEligibleAndIgnoresOldVersionsAndOtherContexts() {
        val other = EligibleArm(ProviderArm.INNERTUBEX,"0.7.0")
        val rows = List(8) { row(200) } + List(8) {
            Experience(other.arm, context, other.version, false, false, 2000, FailureCode.E007)
        } + row(200).copy(version="old")
        assertEquals(arm, ContextualBandit.rank(rows, context, listOf(other,arm)).first().candidate)
        assertEquals(8, ContextualBandit.statistics(rows,context,arm).attempts)
        assertEquals(listOf(other),ContextualBandit.rank(rows,context,listOf(other)).map { it.candidate })
        assertEquals(0,ContextualBandit.statistics(rows,context.copy(network=NetworkContext.MOBILE),arm).attempts)
    }

    @Test fun feedbackRecordsOnlyOnceAndExcludesCancellation() = runTest {
        val dir=Files.createTempDirectory("asi-feedback").toFile()
        try {
            val store=ExperienceStore(dir)
            val feedback=LearningFeedback(store)
            val a=feedback.begin(arm,context)
            val snapshot=ValidationSnapshot(ValidationState.FINISHED,Evidence.entries.toSet(),null,10_000)
            assertTrue(feedback.complete(a,snapshot,300))
            assertFalse(feedback.complete(a,snapshot,300))
            assertFalse(feedback.complete(feedback.begin(arm,context),
                ValidationSnapshot(ValidationState.CANCELLED,emptySet(),FailureCode.E018,0),300))
            assertEquals(1,store.snapshot().size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun bridgeDisabledAndStaleEventsNeverChangeStrategy() {
        val bridge=FusionCoreBridge();val mix=AutoMixBridge(bridge)
        bridge.configure(true,false);bridge.begin(1)
        assertFalse(bridge.publish(StreamStatus(1,StreamAvailability.VALIDATED_READY)))
        assertEquals(PlaybackStrategy.CONVENTIONAL,mix.strategy(1))
        bridge.configure(true,true);bridge.begin(2)
        assertFalse(bridge.publish(StreamStatus(1,StreamAvailability.VALIDATED_READY)))
        assertTrue(bridge.publish(StreamStatus(2,StreamAvailability.VALIDATED_READY)))
        assertEquals(PlaybackStrategy.PREPARED_TRANSITION,mix.strategy(2))
        bridge.configure(false,true)
        assertEquals(PlaybackStrategy.CONVENTIONAL,mix.strategy(2))
    }

    @Test fun resourceLimitsAndIdempotentRelease() {
        val governor=ResourceGovernor()
        val normal=ResourceSnapshot(1024,0,false,false,4)
        val first=assertNotNull(governor.acquire(WorkKind.NEURAL_INFERENCE,PerformanceProfile.BALANCED,normal))
        assertNull(governor.acquire(WorkKind.NEURAL_INFERENCE,PerformanceProfile.BALANCED,normal))
        val second=assertNotNull(governor.acquire(WorkKind.FOREGROUND_RESOLVE,PerformanceProfile.BALANCED,normal))
        assertNull(governor.acquire(WorkKind.PRELOAD,PerformanceProfile.BALANCED,normal))
        first.close();first.close();second.close()
        assertNull(governor.acquire(WorkKind.PRELOAD,PerformanceProfile.MAXIMUM,normal.copy(playbackAtRisk=true)))
        assertNotNull(governor.acquire(WorkKind.FOREGROUND_RESOLVE,PerformanceProfile.MAXIMUM,normal)).close()
    }

    @Test fun preloadRequiresAllGates() {
        val auto=AutoPlayBridge(FusionCoreBridge())
        assertFalse(auto.preloadAllowed(false,true,true))
        assertFalse(auto.preloadAllowed(true,false,true))
        assertFalse(auto.preloadAllowed(true,true,false))
        assertTrue(auto.preloadAllowed(true,true,true))
    }
}
