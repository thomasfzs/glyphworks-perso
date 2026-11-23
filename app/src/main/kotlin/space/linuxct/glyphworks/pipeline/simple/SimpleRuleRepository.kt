package space.linuxct.glyphworks.pipeline.simple

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.Prefs
import space.linuxct.glyphworks.pipeline.runtime.PipelineController
import space.linuxct.glyphworks.pipeline.store.PipelineStore
import java.time.Instant

/**
 * Rules are the source of truth; each saved rule is applied as its own pipeline project and
 * registered as a Standard trigger project, exactly like a hand-made "toy rule".
 *
 * The list order is the priority: the first rule wins when several want the Matrix at once.
 * A toy and its rules are one thing for the user: an enabled rule marks its toy as active, and
 * switching a toy off in the Toys tab switches its rules off ([disableForToy]).
 */
class SimpleRuleRepository(
    private val prefs: Prefs,
    private val store: PipelineStore,
    private val controller: PipelineController,
    /** The glyph.design JSON for a stored design id, or null when it no longer exists. */
    private val designJson: (String) -> JsonObject?,
) {
    enum class Reason { INCOMPLETE, DESIGN_MISSING, NOT_FOUND, BUILD_FAILED, CONFLICT, TOO_MANY, SWITCH_FAILED }

    sealed interface Result {
        data object Saved : Result
        /** [reason] is shown translated by the UI; [detail] is technical (e.g. a validator message). */
        data class Failed(val reason: Reason, val detail: String = "") : Result
    }

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val serializer = ListSerializer(SimpleRule.serializer())

    @Synchronized
    fun list(): List<SimpleRule> = prefs.getString(KEY, "").takeIf(String::isNotBlank)
        ?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }
        .orEmpty()

    /** First run: install the starter rules once, so face-down shows the time out of the box. */
    @Synchronized
    fun ensureDefaults(name: (SimpleRule) -> String) {
        if (!prefs.getBoolean(DEFAULTS_KEY, false)) {
            prefs.putBoolean(DEFAULTS_KEY, true)
            if (!prefs.contains(KEY)) {
                write(SimpleRule.defaults().map { it.copy(title = name(it)) })
                controller.batch { applyAll() }
                return
            }
        }
        // One-time upgrade: rules saved before the list order decided priority get recompiled.
        if (!prefs.getBoolean(ORDERED_KEY, false)) {
            prefs.putBoolean(ORDERED_KEY, true)
            write(list().map { if (it.title.isBlank()) it.copy(title = name(it)) else it })
            controller.batch { applyAll() }
        }
    }

    /** New rules go to the top: what you just made is usually what you want to see first. */
    @Synchronized
    fun save(source: SimpleRule, name: String): Result {
        val rule = source.normalized().copy(title = name)
        if (!rule.isComplete) return Result.Failed(Reason.INCOMPLETE)
        if (rule.show == SimpleShow.DESIGN && designJson(rule.designId) == null) return Result.Failed(Reason.DESIGN_MISSING)
        val rules = list()
        val next = if (rules.any { it.id == rule.id }) rules.map { if (it.id == rule.id) rule else it } else listOf(rule) + rules
        write(next)
        return controller.batch {
            val result = applyAll()
            if (result is Result.Saved && rule.enabled) activate(rule, markToy = true) else result
        }
    }

    @Synchronized
    fun setEnabled(id: String, enabled: Boolean): Result {
        if (list().none { it.id == id }) return Result.Failed(Reason.NOT_FOUND)
        pausedByToy(pausedByToy() - id)
        write(list().map { if (it.id == id) it.copy(enabled = enabled) else it })
        return controller.batch { activate(list().first { it.id == id }, markToy = enabled) }
    }

    /** Moves a rule up (negative) or down (positive) in the priority list. */
    @Synchronized
    fun move(id: String, delta: Int): Result {
        val rules = list().toMutableList()
        val from = rules.indexOfFirst { it.id == id }
        if (from < 0) return Result.Failed(Reason.NOT_FOUND)
        val to = (from + delta).coerceIn(0, rules.lastIndex)
        if (to == from) return Result.Saved
        rules.add(to, rules.removeAt(from))
        write(rules)
        return controller.batch { applyAll() }
    }

    @Synchronized
    fun delete(id: String) {
        val rule = list().find { it.id == id } ?: return
        controller.batch {
            runCatching { controller.setTrigger(rule.triggerKey, null) }
            controller.deleteProject(rule.projectId)
            // The rule's own state (counters, timers…) goes with it.
            prefs.keysStartingWith("pipelineState:${rule.projectId}").forEach(prefs::remove)
            write(list().filterNot { it.id == id })
            applyAll()
        }
    }

    /**
     * The toy was switched off in the Toys tab: its rules go off too, and are remembered so that
     * switching the toy back on brings them back (see [enableForToy]).
     */
    @Synchronized
    fun disableForToy(toyId: String) {
        val affected = list().filter { it.show == toyId && it.enabled }
        if (affected.isEmpty()) return
        pausedByToy(pausedByToy() + affected.map { it.id })
        write(list().map { if (it.show == toyId) it.copy(enabled = false) else it })
        controller.batch { affected.forEach { rule -> runCatching { controller.setTrigger(rule.triggerKey, null) } } }
    }

    /** The toy was switched back on: the rules its switch-off paused come back. */
    @Synchronized
    fun enableForToy(toyId: String) {
        val paused = pausedByToy()
        val back = list().filter { it.show == toyId && !it.enabled && it.id in paused }
        if (back.isEmpty()) return
        pausedByToy(paused - back.map { it.id }.toSet())
        write(list().map { if (it in back) it.copy(enabled = true) else it })
        controller.batch { back.forEach { activate(it.copy(enabled = true)) } }
    }

    private fun pausedByToy(): Set<String> = prefs.getString(PAUSED_KEY, "").split(',').filter(String::isNotBlank).toSet()
    private fun pausedByToy(ids: Set<String>) = prefs.putString(PAUSED_KEY, ids.joinToString(","))

    /** A design was saved: the rules showing it carry a copy of it, so they are rebuilt. */
    @Synchronized
    fun designChanged(designId: String) {
        if (usingDesign(designId).isNotEmpty()) controller.batch { applyAll() }
    }

    /** A design was renamed: the rules showing it use the new name too. */
    @Synchronized
    fun designRenamed(designId: String, name: String) {
        val rules = list()
        if (rules.none { it.show == SimpleShow.DESIGN && it.designId == designId }) return
        write(rules.map { if (it.show == SimpleShow.DESIGN && it.designId == designId) it.copy(designName = name) else it })
    }

    /** Rules that use a design, so the design can't be deleted from under them. */
    fun usingDesign(designId: String): List<SimpleRule> = list().filter { it.show == SimpleShow.DESIGN && it.designId == designId }

    /** Re-registers every rule, e.g. after the trigger list was cleared. */
    @Synchronized
    fun syncAll() { controller.batch { list().forEach(::activate) } }

    /** Recompiles every rule with the priority of its place in the list. */
    private fun applyAll(): Result {
        val rules = list()
        var result: Result = Result.Saved
        rules.forEachIndexed { index, rule ->
            val outcome = apply(rule, SimpleRuleCompiler.priorityAt(index, rules.size))
            if (outcome is Result.Failed && result is Result.Saved) result = outcome
        }
        return result
    }

    private fun apply(rule: SimpleRule, priority: Int): Result {
        val design = if (rule.show == SimpleShow.DESIGN) designJson(rule.designId) ?: return Result.Failed(Reason.DESIGN_MISSING) else null
        val document = runCatching { SimpleRuleCompiler.compile(rule, rule.title.ifBlank { rule.id }, Instant.now().toString(), design, priority) }
            .getOrElse { return Result.Failed(Reason.BUILD_FAILED, it.message.orEmpty()) }
        val existing = store.loadApplied(rule.projectId)?.document
        if (existing == null || existing.copy(modifiedAt = "", createdAt = "") != document.copy(modifiedAt = "", createdAt = "")) {
            when (val saved = store.apply(document)) {
                is PipelineStore.SaveResult.Saved -> controller.onProjectApplied(rule.projectId)
                is PipelineStore.SaveResult.Invalid -> return Result.Failed(Reason.BUILD_FAILED, saved.diagnostics.joinToString("\n") { it.message })
                is PipelineStore.SaveResult.Conflict -> return Result.Failed(Reason.CONFLICT)
                is PipelineStore.SaveResult.Failed -> return Result.Failed(Reason.BUILD_FAILED, saved.message)
            }
        }
        return activate(rule)
    }

    /**
     * Registers (or unregisters) the rule. [markToy]: the user just switched this rule on, so its
     * toy becomes active too — only then, not on every recompile, so a toy switched off in the
     * Toys tab isn't silently turned back on.
     */
    private fun activate(rule: SimpleRule, markToy: Boolean = false): Result = runCatching {
        controller.setTrigger(rule.triggerKey, if (rule.enabled) rule.projectId else null)
        if (markToy && rule.enabled && rule.show in SimpleShow.TOYS) prefs.putBoolean(PrefKeys.screenEnabled(rule.show), true)
        Result.Saved
    }.getOrElse { if (it.message == PipelineController.TOO_MANY_RULES) Result.Failed(Reason.TOO_MANY) else Result.Failed(Reason.SWITCH_FAILED, it.message.orEmpty()) }

    private fun write(rules: List<SimpleRule>) {
        prefs.putString(KEY, json.encodeToString(serializer, rules))
        logSnapshot(rules)
    }

    /** Diagnostics: the whole rule list, in priority order, each time it changes. */
    private fun logSnapshot(rules: List<SimpleRule>) {
        val text = rules.mapIndexed { i, r ->
            val what = if (r.show == SimpleShow.DESIGN) "design:${r.designName.ifBlank { r.designId }}" else r.show
            val extra = buildList {
                if (r.durationMs > 0) add("${r.durationMs / 1000}s")
                if (r.trigger == SimpleTrigger.DOUBLE_TAP && r.onlyFaceDown) add("faceDownOnly")
                if (r.trigger == SimpleTrigger.DAILY) add("%02d:%02d".format(r.hour, r.minute))
            }.joinToString(",")
            "${i + 1}:${if (r.enabled) "ON" else "off"}:${r.trigger}->$what${if (extra.isNotEmpty()) "($extra)" else ""}:id=${r.id}"
        }.joinToString(" | ")
        space.linuxct.glyphworks.core.DebugLog.i("RuleList", text)
    }

    companion object {
        const val KEY = "simpleRules"
        private const val DEFAULTS_KEY = "simpleRulesDefaultsInstalled"
        private const val ORDERED_KEY = "simpleRulesOrdered"
        private const val PAUSED_KEY = "simpleRulesPausedByToy"
    }
}
