package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.rikkahub.legal.rag.CaseMemoryRules
import me.rerere.rikkahub.legal.rag.LegalCaseMemory
import me.rerere.rikkahub.legal.rag.LegalIndex

internal fun legalCaseMemoryTool(index: LegalIndex): Tool {
    val memory = LegalCaseMemory(index)
    return Tool(
        name = "legal_case_memory",
        description = "Persistent, private case notebook, available across chats without a Linux workspace. " +
            "List to find existing matters, read to see section revisions or retrieve one section, " +
            "and save to checkpoint actual case-review progress before replying. Match the exact matter " +
            "within its project. Notes are work product, not evidence; reopen source records for verification.",
        parameters = {
            InputSchema.Obj(properties = buildJsonObject {
                fun param(key: String, type: String, description: String) = putJsonObject(key) {
                    put("type", type); put("description", description)
                }
                param("action", "string", "list, read, or save")
                param("project_id", "string", "Exact project id from legal_project_list or list. Required for read/save.")
                param("matter", "string", "Stable unambiguous docket/case key, e.g. ok-cleveland:cf-2024-123. Required for read/save. List optionally filters by exact key.")
                param("section", "string", "overview, chronology, evidence, issues, or next_steps. Read without a section for the notebook outline.")
                param("title", "string", "Matter caption or descriptive title (required for save; initial title is retained)")
                param("body", "string", "Replacement section of working notes, max 6,000 characters. Cite propositions, separate party claims from inspected evidence, and log conflicts/gaps.")
                param("expected_revision", "integer", "Required for save. 0 for a new section; otherwise use the revision returned by read.")
                param("offset", "integer", "Optional list offset; list returns up to 25 matters at a time.")
                putJsonObject("sources") {
                    put("type", "array"); put("description", "Up to 24 indexed sources actually read, with pinpoints. Required on save except for next_steps.")
                    putJsonObject("items") {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("doc_id") { put("type", "integer") }
                            putJsonObject("locator") { put("type", "string"); put("description", "Actual page, section, or other pinpoint inspected") }
                        }
                        putJsonArray("required") { add("doc_id"); add("locator") }
                    }
                }
            }, required = listOf("action"))
        },
        execute = { input ->
            withContext(Dispatchers.IO) {
                fun error(code: String, reason: String) = fmTextPart(fmErrEnvelope(code, reason))
                val o = input as? JsonObject ?: return@withContext error("invalid_input", "Expected an object.")
                fun str(key: String) = (o[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
                val project = str("project_id")
                val rawMatter = str("matter")
                val matter = CaseMemoryRules.matterKey(rawMatter)
                if (rawMatter != null && matter == null) return@withContext error("invalid_matter", "Use a stable matter key with letters, digits, periods, underscores, colons or hyphens.")
                val section = str("section")
                if (section != null && section !in CaseMemoryRules.sections) return@withContext error("invalid_section", "Unknown notebook section.")
                when (str("action")) {
                    "list" -> {
                        val offset = ((o["offset"] as? JsonPrimitive)?.intOrNull ?: 0).coerceIn(0, Int.MAX_VALUE - 25)
                        val rows = memory.list(project, matter, 26, offset)
                        fmTextPart(buildJsonObject {
                            putJsonArray("matters") {
                                rows.take(25).forEach { n -> add(buildJsonObject {
                                    put("project_id", n.projectId); put("matter", n.matter)
                                    put("title", n.title); put("updated_at_ms", n.updatedAt)
                                }) }
                            }
                            if (rows.size > 25) put("next_offset", offset + 25)
                        }.toString())
                    }
                    "read" -> {
                        if (project == null || matter == null) return@withContext error("missing_scope", "Provide exact project_id and matter.")
                        val notes = memory.read(project, matter, section)
                        fmTextPart(buildJsonObject {
                            put("project_id", project); put("matter", matter)
                            put("status", if (notes.isEmpty()) "no_saved_section" else "working_notes")
                            putJsonArray("sections") {
                                notes.forEach { n -> add(buildJsonObject {
                                    put("section", n.section); put("title", n.title); put("revision", n.revision)
                                    put("updated_at_ms", n.updatedAt)
                                    if (section != null) {
                                        put("body", n.body)
                                        putJsonArray("sources") {
                                            n.sources.forEach { s -> add(buildJsonObject {
                                                val doc = index.getDocument(s.docId)?.takeIf { it.projectId == project && it.charCount > 0 }
                                                put("doc_id", s.docId); put("locator", s.locator)
                                                put("available", doc != null)
                                                doc?.let { put("document", it.title); put("type", it.docType) }
                                            }) }
                                        }
                                    }
                                }) }
                            }
                        }.toString())
                    }
                    "save" -> {
                        if (project == null || matter == null || section == null) return@withContext error("missing_scope", "Provide exact project_id, matter and section.")
                        val title = str("title")?.takeIf { it.length <= 160 }
                        val body = str("body")?.takeIf { it.length <= CaseMemoryRules.MAX_BODY }
                        val revision = (o["expected_revision"] as? JsonPrimitive)?.intOrNull
                        if (title == null || body == null || revision == null || revision < 0) {
                            return@withContext error("invalid_note", "Supply title (up to 160 chars), body (up to 6,000 chars), and a nonnegative expected_revision.")
                        }
                        val raw = o["sources"] ?: JsonArray(emptyList())
                        if (raw !is JsonArray || raw.size > CaseMemoryRules.MAX_SOURCES) return@withContext error("invalid_sources", "Supply up to 24 source objects.")
                        val sources = raw.map { source ->
                            val row = source as? JsonObject
                            val id = (row?.get("doc_id") as? JsonPrimitive)?.longOrNull
                            val locator = (row?.get("locator") as? JsonPrimitive)?.contentOrNull?.trim()
                            if (id == null || id <= 0 || locator.isNullOrEmpty() || locator.length > 250) {
                                return@withContext error("invalid_source", "Every source needs a document id and a pinpoint up to 250 characters.")
                            }
                            LegalCaseMemory.Source(id, locator)
                        }.distinct()
                        if (CaseMemoryRules.requiresSources(section) && sources.isEmpty()) {
                            return@withContext error("missing_sources", "Read indexed case sources before saving factual sections. Open tasks may go in next_steps.")
                        }
                        val next = try {
                            memory.save(project, matter, title, section, body, sources, revision)
                        } catch (e: IllegalArgumentException) {
                            return@withContext error("scope_or_source_unavailable", e.message.orEmpty())
                        } ?: return@withContext error("revision_conflict", "Read the latest section and merge the new findings before retrying.")
                        fmTextPart(buildJsonObject {
                            put("saved", true); put("project_id", project); put("matter", matter)
                            put("section", section); put("revision", next)
                        }.toString())
                    }
                    else -> error("invalid_action", "Use list, read, or save.")
                }
            }
        },
    )
}
