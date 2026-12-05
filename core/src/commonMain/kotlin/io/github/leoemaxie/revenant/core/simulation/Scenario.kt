package io.github.leoemaxie.revenant.core.simulation

import io.github.leoemaxie.revenant.core.model.FindingKind
import io.github.leoemaxie.revenant.core.model.VaultPath

/** One narrated action in a [Scenario]. */
class ScenarioStep(
    val narration: String,
    val action: (SyncSimulator) -> Unit,
)

/**
 * Reproducible overwrite stories. Revenant watches the [WATCHED_DEVICE] in every scenario, and each
 * story ends with the silent loss described by [expectedKind].
 */
enum class Scenario(
    val title: String,
    val summary: String,
    val expectedKind: FindingKind,
) {
    STALE_TABLET(
        title = "The stale tablet",
        summary = "A tablet that was offline re-uploads its old copy and the laptop's new work vanishes.",
        expectedKind = FindingKind.RESURRECTED,
    ),
    CONCURRENT_EDIT(
        title = "Two edits, one survivor",
        summary = "The laptop and the phone both edit the same list. The last upload wins.",
        expectedKind = FindingKind.LOST_UPDATE,
    ),
    CRASHED_SAVE(
        title = "The crashed save",
        summary = "A phone app crashes while saving, uploads an empty file, and the journal is wiped.",
        expectedKind = FindingKind.EMPTIED,
    ),
    ;

    /** The narrated steps of this scenario, in order. */
    val steps: List<ScenarioStep> get() = stepsFor(this)

    companion object {
        const val WATCHED_DEVICE: String = "Laptop"
    }
}

private fun stepsFor(scenario: Scenario): List<ScenarioStep> =
    when (scenario) {
        Scenario.STALE_TABLET -> staleTablet()
        Scenario.CONCURRENT_EDIT -> concurrentEdit()
        Scenario.CRASHED_SAVE -> crashedSave()
    }

private fun staleTablet(): List<ScenarioStep> {
    val path = VaultPath.of("talks/kotlinconf-outline.md")
    return listOf(
        ScenarioStep("On the laptop you draft a talk outline. Both devices sync.") { sim ->
            sim.device(Scenario.WATCHED_DEVICE).write(
                path,
                "# Talk outline\n\n1. Why notes go missing\n2. How sync really works\n",
            )
            sim.device(Scenario.WATCHED_DEVICE).upload()
            sim.device("Tablet").download()
        },
        ScenarioStep("The tablet goes into a drawer, offline, still holding that first draft.") { sim ->
            sim.tick()
        },
        ScenarioStep("On the laptop you spend an evening adding the demo and closing sections.") { sim ->
            val laptop = sim.device(Scenario.WATCHED_DEVICE)
            laptop.write(
                path,
                "# Talk outline\n\n1. Why notes go missing\n2. How sync really works\n" +
                    "3. Live demo: catching the overwrite\n4. Restoring with a three way merge\n5. Questions\n",
            )
            laptop.upload()
        },
        ScenarioStep("A week later the tablet comes online and re-uploads its stale copy.") { sim ->
            sim.device("Tablet").upload()
        },
        ScenarioStep("The laptop syncs. The old draft replaces your evening's work without a warning.") { sim ->
            sim.device(Scenario.WATCHED_DEVICE).download()
        },
    )
}

private fun concurrentEdit(): List<ScenarioStep> {
    val path = VaultPath.of("home/groceries.md")
    return listOf(
        ScenarioStep("A shared grocery list is synced to the laptop and the phone.") { sim ->
            sim.device(Scenario.WATCHED_DEVICE).write(path, "# Groceries\n\n- rice\n- tomatoes\n")
            sim.device(Scenario.WATCHED_DEVICE).upload()
            sim.device("Phone").download()
        },
        ScenarioStep("On the laptop you add the items for Sunday's cooking and sync.") { sim ->
            val laptop = sim.device(Scenario.WATCHED_DEVICE)
            laptop.write(path, "# Groceries\n\n- rice\n- tomatoes\n- palm oil\n- crayfish\n- scotch bonnet\n")
            laptop.upload()
        },
        ScenarioStep("On the phone, which has not synced yet, someone adds bread and uploads.") { sim ->
            val phone = sim.device("Phone")
            phone.write(path, "# Groceries\n\n- rice\n- tomatoes\n- bread\n")
            phone.upload()
        },
        ScenarioStep("The laptop syncs. Your three items are gone and only the phone's edit remains.") { sim ->
            sim.device(Scenario.WATCHED_DEVICE).download()
        },
    )
}

private fun crashedSave(): List<ScenarioStep> {
    val path = VaultPath.of("journal/2026-11.md")
    return listOf(
        ScenarioStep("Your November journal is synced to the laptop and the phone.") { sim ->
            sim.device(Scenario.WATCHED_DEVICE).write(
                path,
                "# November\n\nMonday: submitted the proposal.\nTuesday: first prototype runs.\n",
            )
            sim.device(Scenario.WATCHED_DEVICE).upload()
            sim.device("Phone").download()
        },
        ScenarioStep("The phone's editor crashes while saving and leaves an empty file, which it uploads.") { sim ->
            val phone = sim.device("Phone")
            phone.write(path, "")
            phone.upload()
        },
        ScenarioStep("The laptop syncs and the journal is now blank.") { sim ->
            sim.device(Scenario.WATCHED_DEVICE).download()
        },
    )
}
