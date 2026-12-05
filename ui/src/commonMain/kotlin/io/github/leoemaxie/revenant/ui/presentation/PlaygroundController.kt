package io.github.leoemaxie.revenant.ui.presentation

import io.github.leoemaxie.revenant.core.engine.RestorePlan
import io.github.leoemaxie.revenant.core.engine.RevenantEngine
import io.github.leoemaxie.revenant.core.model.Finding
import io.github.leoemaxie.revenant.core.model.FindingStatus
import io.github.leoemaxie.revenant.core.simulation.Scenario
import io.github.leoemaxie.revenant.core.simulation.SyncSimulator
import io.github.leoemaxie.revenant.core.store.RevisionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the playground shows. */
data class PlaygroundUiState(
    val scenario: Scenario,
    val completedSteps: Int,
    val narration: List<String>,
    val laptopFiles: Map<String, String>,
    val findings: List<Finding>,
    val nowMillis: Long,
) {
    val totalSteps: Int get() = scenario.steps.size
    val finished: Boolean get() = completedSteps >= totalSteps
    val nextNarration: String? get() = scenario.steps.getOrNull(completedSteps)?.narration
}

/**
 * Replays a [Scenario] on a simulated sync service while the real engine watches the laptop.
 *
 * Everything runs in memory, so the playground works on every platform, including the web build
 * where no local folder is available. The detection is not simulated: it is the same engine the
 * vault screen uses.
 */
class PlaygroundController(
    initial: Scenario = Scenario.STALE_TABLET,
) {
    private var simulator = SyncSimulator()
    private var engine = RevenantEngine(RevisionStore())
    private val mutableState = MutableStateFlow(stateFor(initial, completedSteps = 0, narration = emptyList()))

    /** The current playground state. */
    val state: StateFlow<PlaygroundUiState> = mutableState.asStateFlow()

    /** Starts [scenario] from the beginning. */
    fun select(scenario: Scenario) {
        simulator = SyncSimulator()
        engine = RevenantEngine(RevisionStore())
        mutableState.value = stateFor(scenario, completedSteps = 0, narration = emptyList())
    }

    /** Runs the next step of the scenario, then scans the laptop. */
    fun next() {
        val current = mutableState.value
        val step = current.scenario.steps.getOrNull(current.completedSteps) ?: return
        step.action(simulator)
        scanLaptop()
        mutableState.value = stateFor(current.scenario, current.completedSteps + 1, current.narration + step.narration)
    }

    /** Prepares the restore and merge options for a finding. */
    fun plan(findingId: String): RestorePlan? = engine.plan(findingId)

    /** Applies a fix by writing to the simulated laptop, exactly as the vault screen writes to disk. */
    fun apply(
        findingId: String,
        fix: Fix,
    ) {
        val plan = engine.plan(findingId) ?: return
        val text = if (fix == Fix.RESTORE) plan.restoreText else plan.mergedText ?: return
        val status = if (fix == Fix.RESTORE) FindingStatus.RESTORED else FindingStatus.MERGED
        engine.resolve(findingId, status, text)
        simulator.device(Scenario.WATCHED_DEVICE).write(plan.finding.path, text)
        scanLaptop()
        refresh()
    }

    /** Marks a finding as intentional. */
    fun dismiss(findingId: String) {
        engine.resolve(findingId, FindingStatus.DISMISSED, writtenText = null)
        refresh()
    }

    private fun scanLaptop() {
        engine.scan(simulator.device(Scenario.WATCHED_DEVICE).observe(), simulator.tick())
    }

    private fun refresh() {
        val current = mutableState.value
        mutableState.value = stateFor(current.scenario, current.completedSteps, current.narration)
    }

    private fun stateFor(
        scenario: Scenario,
        completedSteps: Int,
        narration: List<String>,
    ): PlaygroundUiState {
        val laptop = simulator.device(Scenario.WATCHED_DEVICE)
        val files =
            laptop.observe().associate { file -> file.path.value to file.bytes.decodeToString() }
        return PlaygroundUiState(
            scenario = scenario,
            completedSteps = completedSteps,
            narration = narration,
            laptopFiles = files,
            findings = engine.store.findings(),
            nowMillis = simulator.nowMillis,
        )
    }
}
