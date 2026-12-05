package io.github.leoemaxie.revenant.core.simulation

import io.github.leoemaxie.revenant.core.engine.RevenantEngine
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.Severity
import io.github.leoemaxie.revenant.core.store.RevisionStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * End to end checks: each scenario runs through the simulated sync service while the engine watches
 * the laptop, exactly as the playground does.
 */
class ScenarioTest {
    private class Run(
        val findingsPerStep: List<List<Finding>>,
        val engine: RevenantEngine,
        val simulator: SyncSimulator,
    )

    private fun run(scenario: Scenario): Run {
        val simulator = SyncSimulator()
        val engine = RevenantEngine(RevisionStore())
        val findings =
            scenario.steps.map { step ->
                step.action(simulator)
                val laptop = simulator.device(Scenario.WATCHED_DEVICE)
                engine.scan(laptop.observe(), simulator.tick()).newFindings
            }
        return Run(findings, engine, simulator)
    }

    @Test
    fun everyScenarioEndsWithExactlyTheExpectedFinding() {
        Scenario.entries.forEach { scenario ->
            val result = run(scenario)
            val earlier = result.findingsPerStep.dropLast(1).flatten()
            val last = result.findingsPerStep.last()

            assertTrue(earlier.isEmpty(), "${scenario.name} raised a finding too early: $earlier")
            assertEquals(1, last.size, "${scenario.name} should end with one finding")
            assertEquals(scenario.expectedKind, last.single().kind, scenario.name)
            assertEquals(Severity.HIGH, last.single().severity, scenario.name)
        }
    }

    @Test
    fun staleTabletCanBeRestoredExactly() {
        val result = run(Scenario.STALE_TABLET)
        val finding = result.findingsPerStep.last().single()
        val plan = assertNotNull(result.engine.plan(finding.id))

        assertTrue("3. Live demo: catching the overwrite" in plan.restoreText)
        assertEquals(plan.restoreText, plan.mergedText)
        assertEquals(0, plan.mergeConflicts)
    }

    @Test
    fun concurrentEditMergeKeepsBothDevicesWork() {
        val result = run(Scenario.CONCURRENT_EDIT)
        val finding = result.findingsPerStep.last().single()
        val plan = assertNotNull(result.engine.plan(finding.id))

        assertEquals(
            "# Groceries\n\n- rice\n- tomatoes\n- palm oil\n- crayfish\n- scotch bonnet\n- bread\n",
            plan.mergedText,
        )
        assertEquals(0, plan.mergeConflicts)
    }
}
