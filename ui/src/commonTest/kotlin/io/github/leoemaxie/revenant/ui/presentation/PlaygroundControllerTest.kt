package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.core.engine.Fix
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.simulation.Scenario
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaygroundControllerTest {
    private fun PlaygroundController.runToEnd() {
        while (!state.value.finished) next()
    }

    @Test
    fun runningAScenarioEndsWithItsFinding() {
        val controller = PlaygroundController(Scenario.CONCURRENT_EDIT)
        assertEquals(
            Scenario.CONCURRENT_EDIT.steps
                .first()
                .narration,
            controller.state.value.nextNarration,
        )

        controller.runToEnd()

        val state = controller.state.value
        assertEquals(state.totalSteps, state.narration.size)
        assertNull(state.nextNarration)
        assertEquals(Scenario.CONCURRENT_EDIT.expectedKind, state.findings.single().kind)
    }

    @Test
    fun mergingWritesBothEditsToTheLaptopWithoutANewFinding() {
        val controller = PlaygroundController(Scenario.CONCURRENT_EDIT)
        controller.runToEnd()
        val finding =
            controller.state.value.findings
                .single()

        controller.apply(finding.id, Fix.MERGE)

        val state = controller.state.value
        assertEquals(FindingStatus.MERGED, state.findings.single().status)
        val list = assertNotNull(state.laptopFiles["home/groceries.md"])
        assertTrue("- crayfish" in list && "- bread" in list)
    }

    @Test
    fun selectingAScenarioStartsAfresh() {
        val controller = PlaygroundController(Scenario.CRASHED_SAVE)
        controller.runToEnd()

        controller.select(Scenario.STALE_TABLET)

        val state = controller.state.value
        assertEquals(0, state.completedSteps)
        assertTrue(state.findings.isEmpty() && state.laptopFiles.isEmpty())
    }

    @Test
    fun dismissingMarksTheFindingWithoutTouchingFiles() {
        val controller = PlaygroundController(Scenario.CRASHED_SAVE)
        controller.runToEnd()
        val before = controller.state.value.laptopFiles

        controller.dismiss(
            controller.state.value.findings
                .single()
                .id,
        )

        assertEquals(
            FindingStatus.DISMISSED,
            controller.state.value.findings
                .single()
                .status,
        )
        assertEquals(before, controller.state.value.laptopFiles)
    }

    @Test
    fun undoReopensADismissedFinding() {
        val controller = PlaygroundController(Scenario.CRASHED_SAVE)
        controller.runToEnd()
        val id =
            controller.state.value.findings
                .single()
                .id

        controller.dismiss(id)
        controller.undo(id)

        assertEquals(
            FindingStatus.OPEN,
            controller.state.value.findings
                .single()
                .status,
        )
    }
}
