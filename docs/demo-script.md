# Demo video script

Target length: about 3 minutes. Two parts: the Playground story, then the same loss on a real
folder. Narration is plain and short. Screen actions are in the left column, voiceover on the right.

## Before recording

- Build once with `./gradlew :apps:desktop:run` so the first launch is not on camera.
- Window at 1180 x 780. Record at 1080p, system font size normal.
- Make an empty folder `~/demo-notes` and a second terminal in it. Large terminal font.
- The stale copy lives outside the vault, as `../outline-stale.md`.
- Rehearse the terminal commands. Scans run every four seconds, so pause after each command.
- Not tested against real sync tools. Say "simulated" when describing the Playground, and use the
  words "a sync tool copies an old file over" for the real folder part. Do not claim a specific
  product caused it.

## Part 1. The problem (0:00 to 0:25)

| Screen | Voiceover |
| --- | --- |
| Black, then a note file in a text editor with a long outline. | "You keep notes as plain files and sync them across devices." |
| Cut: the same file, now shorter, an older draft. No error anywhere. | "One day a device that was offline comes back, and its old copy wins. Your evening of work is gone. Nothing told you." |
| Revenant window opens on **My notes**. | "Revenant watches a folder and tells you when this happens." |

## Part 2. The Playground (0:25 to 1:15)

| Screen | Voiceover |
| --- | --- |
| Click **Playground** in the sidebar. Hover over the three stories. | "The Playground replays three simulated sync accidents. No files are touched." |
| Pick **The stale tablet**. Click through steps. Pause on "Next: The tablet goes into a drawer". | "A laptop and a tablet share a talk outline. The tablet goes offline holding the first draft." |
| Next step: laptop adds sections 3 to 5. Show the file panel `talks/kotlinconf-outline.md` growing. | "On the laptop you add the demo and closing sections." |
| Next step: tablet uploads, laptop downloads. A finding appears in the list. | "The tablet comes back and re-uploads its stale copy. The laptop syncs. The new work is replaced." |
| Select the finding. Show **Evidence**, then **What was lost (3 lines)**. | "Revenant flags it as resurrected. The evidence is plain: the new content is identical to an older version. Here are the exact lines lost." |
| Quick cuts: **Replay**, then **Two edits, one survivor**, then **The crashed save**, each ending on a finding. | "It also catches two edits where the last upload wins, and a crashed save that leaves an empty file." |

## Part 3. A real folder (1:15 to 2:30)

| Screen | Voiceover |
| --- | --- |
| Click **My notes**, then **Choose folder**. Pick `~/demo-notes`. | "Now a real folder. I choose where my notes live." |
| Terminal: `printf '# Talk outline\n\n1. Why notes go missing\n2. How sync really works\n' > outline.md` | "I write a first draft." |
| Copy it aside: `cp outline.md ../outline-stale.md`. Revenant status line shows notes checked. | "Revenant scans every four seconds and keeps a local history of each file." |
| Terminal: append three lines to `outline.md` with `>>`. Wait for the next scan. | "I keep working and add three sections." |
| Terminal: `cp ../outline-stale.md outline.md`. Wait for the scan. A finding appears. | "Now a sync tool copies the old file back. No error, no prompt." |
| Open the finding. Show **Evidence** and **What was lost**. Let it sit for two seconds. | "Revenant noticed within one scan. The new text matches an older revision, and here are the three lines I lost." |
| Click **Merge both**. Show **Merged result** ("Both versions combine cleanly."). Click it through. | "I can merge the lost lines back with the current file, or **Restore** the overwritten version outright." |
| Terminal: `cat outline.md`. All five lines present. Revenant shows no new finding. | "The file is whole again, and Revenant does not flag its own restore." |
| Optional: empty a second file with `: > journal.md`. Show the **Emptied** finding, high severity. | "An emptied note is flagged the same way." |
| Show **It was me** on a deliberate change. | "If I made the change on purpose, I dismiss it." |

## Part 4. Why you can trust it (2:30 to 3:00)

| Screen | Voiceover |
| --- | --- |
| Sidebar footer: "Local only. Nothing leaves this device." | "Everything stays on your device." |
| Open `docs/detection.md` in a browser or editor, scroll the signal table. | "Detection is fixed rules, no model. Every finding can be explained line by line." |
| Run `./gradlew sharedCodeReport` or show the project layout in the README. | "One Kotlin Multiplatform codebase powers the desktop and Android apps." |
| End card: Revenant icon, repository URL, MIT license. | "Revenant is open source. It is not a backup, but it tells you when your sync tool has quietly lost your work." |

## Fallbacks

- If a scan is slow, click **Scan now** instead of waiting.
- If the real folder part fails on camera, cut to the Playground. It needs no folder.
- If the finding shows Medium instead of High, that is fine. Do not retake for severity.

## Things the video must not claim

- That Revenant works with any named sync service. It has only been tested against simulated
  last writer wins sync.
- That the web Playground exists. The web target is disabled.
- That iOS is supported.
- That the Compose screens are fully hand tested. Do a full dry run first and fix any copy that
  differs from the button labels above.
