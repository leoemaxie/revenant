package io.github.leoemaxie.revenant.cli

import io.github.leoemaxie.revenant.core.engine.ScanReport
import io.github.leoemaxie.revenant.core.engine.TimelineEntry
import io.github.leoemaxie.revenant.core.model.Finding

/**
 * A small JSON writer. Revenant writes JSON and never reads it, so a library would add weight for
 * no gain. Field names are stable and documented in `apps/cli/README.md`.
 */
internal sealed interface Json {
    fun write(out: StringBuilder)

    data class Str(
        val value: String?,
    ) : Json {
        override fun write(out: StringBuilder) {
            if (value == null) {
                out.append("null")
                return
            }
            out.append('"')
            for (char in value) {
                when {
                    char == '"' -> out.append("\\\"")
                    char == '\\' -> out.append("\\\\")
                    char == '\n' -> out.append("\\n")
                    char == '\r' -> out.append("\\r")
                    char == '\t' -> out.append("\\t")
                    char < ' ' -> out.append("\\u").append(char.code.toString(HEX).padStart(UNICODE_DIGITS, '0'))
                    else -> out.append(char)
                }
            }
            out.append('"')
        }
    }

    data class Num(
        val value: Long,
    ) : Json {
        override fun write(out: StringBuilder) {
            out.append(value)
        }
    }

    data class Bool(
        val value: Boolean,
    ) : Json {
        override fun write(out: StringBuilder) {
            out.append(value)
        }
    }

    data object Null : Json {
        override fun write(out: StringBuilder) {
            out.append("null")
        }
    }

    data class Arr(
        val items: List<Json>,
    ) : Json {
        override fun write(out: StringBuilder) {
            out.append('[')
            items.forEachIndexed { index, item ->
                if (index > 0) out.append(',')
                item.write(out)
            }
            out.append(']')
        }
    }

    data class Obj(
        val fields: List<Pair<String, Json>>,
    ) : Json {
        override fun write(out: StringBuilder) {
            out.append('{')
            fields.forEachIndexed { index, (name, value) ->
                if (index > 0) out.append(',')
                Str(name).write(out)
                out.append(':')
                value.write(out)
            }
            out.append('}')
        }
    }

    companion object {
        private const val HEX = 16
        private const val UNICODE_DIGITS = 4

        fun obj(vararg fields: Pair<String, Json>): Obj = Obj(fields.toList())

        fun str(value: String?): Json = Str(value)

        fun num(value: Long): Json = Num(value)

        fun num(value: Int): Json = Num(value.toLong())

        fun strings(values: Collection<String>): Json = Arr(values.map { Str(it) })

        fun render(value: Json): String = StringBuilder().also { value.write(it) }.toString()
    }
}

/** The JSON shapes the CLI prints. Every top level object carries `schemaVersion`. */
internal object CliJson {
    const val SCHEMA_VERSION: Int = 1

    fun finding(finding: Finding): Json =
        Json.obj(
            "id" to Json.str(finding.id),
            "path" to Json.str(finding.path.value),
            "kind" to Json.str(finding.kind.name),
            "title" to Json.str(finding.kind.title),
            "severity" to Json.str(finding.severity.name),
            "status" to Json.str(finding.status.name),
            "detectedAt" to Json.num(finding.detectedAtMillis),
            "relatedPath" to Json.str(finding.relatedPath?.value),
            "resolution" to
                (
                    finding.resolution?.let {
                        Json.obj(
                            "reason" to Json.str(it.reason.name),
                            "note" to Json.str(it.note),
                            "at" to Json.num(it.atMillis),
                        )
                    } ?: Json.Null
                ),
            "signals" to
                Json.Arr(
                    finding.signals.map {
                        Json.obj("type" to Json.str(it::class.simpleName), "description" to Json.str(it.description))
                    },
                ),
            "lostLines" to Json.strings(finding.lostLines),
        )

    fun scan(
        folder: String,
        report: ScanReport,
        open: List<Finding>,
    ): String =
        Json.render(
            Json.obj(
                "schemaVersion" to Json.num(SCHEMA_VERSION),
                "command" to Json.str("scan"),
                "folder" to Json.str(folder),
                "scannedAt" to Json.num(report.scannedAtMillis),
                "tracked" to Json.num(report.tracked),
                "baselined" to Json.strings(report.baselined.map { it.value }),
                "changed" to Json.strings(report.changed.map { it.value }),
                "renamed" to Json.Obj(report.renamed.map { (from, to) -> from.value to Json.str(to.value) }),
                "newFindings" to Json.Arr(report.newFindings.map(::finding)),
                "openFindings" to Json.num(open.size),
            ),
        )

    fun findings(
        folder: String,
        findings: List<Finding>,
    ): String =
        Json.render(
            Json.obj(
                "schemaVersion" to Json.num(SCHEMA_VERSION),
                "command" to Json.str("findings"),
                "folder" to Json.str(folder),
                "findings" to Json.Arr(findings.map(::finding)),
            ),
        )

    fun history(
        folder: String,
        path: String,
        entries: List<TimelineEntry>,
    ): String =
        Json.render(
            Json.obj(
                "schemaVersion" to Json.num(SCHEMA_VERSION),
                "command" to Json.str("history"),
                "folder" to Json.str(folder),
                "path" to Json.str(path),
                "versions" to
                    Json.Arr(
                        entries.map { entry ->
                            Json.obj(
                                "id" to Json.str(entry.revision.id),
                                "observedAt" to Json.num(entry.revision.observedAtMillis),
                                "modifiedAt" to Json.num(entry.revision.modifiedAtMillis),
                                "hash" to Json.str(entry.revision.hash.hex),
                                "addedLines" to Json.num(entry.addedLines),
                                "removedLines" to Json.num(entry.removedLines),
                                "findingIds" to Json.strings(entry.findingIds),
                            )
                        },
                    ),
            ),
        )
}
