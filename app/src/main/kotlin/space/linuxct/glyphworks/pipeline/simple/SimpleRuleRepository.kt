package space.linuxct.glyphworks.pipeline.simple

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import space.linuxct.glyphworks.core.Prefs
import space.linuxct.glyphworks.pipeline.runtime.PipelineController
import space.linuxct.glyphworks.pipeline.runtime.PipelinePrefs
import space.linuxct.glyphworks.pipeline.runtime.RuleIntro
import space.linuxct.glyphworks.pipeline.store.PipelineStore
import java.time.Instant

/**
 * Rules are the source of truth; each saved rule is applied as its own pipeline project and
 * registered as a Standard trigger project, exactly like a hand-made "toy rule".
 *
 * The list order is the priority: the first rule wins when several want the Matrix at once.
 * Rules are the only thing that decides what the Matrix shows: there is no toy switch that could
 * contradict them.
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
        }
        // Every start: rebuild from the rules, so a newer version of the app also updates rules
        // saved by an older one. Only documents that actually changed are stored again.
        controller.batch { applyAll() }
    }

    /**
     * New rules go to the top: what you just made is usually what you want to see first. An
     * "Always" rule goes to the bottom instead, or it would hide every rule under it.
     */
    @Synchronized
    fun save(source: SimpleRule, name: String): Result {
        val rule = source.normalized().copy(title = name)
        if (!rule.isComplete) return Result.Failed(Reason.INCOMPLETE)
        if (rule.show == SimpleShow.DESIGN && designJson(rule.designId) == null) return Result.Failed(Reason.DESIGN_MISSING)
        val rules = list()
        val next = when {
            rules.any { it.id == rule.id } -> rules.map { if (it.id == rule.id) rule else it }
            rule.trigger == SimpleTrigger.ALWAYS -> rules + rule
            else -> listOf(rule) + rules
        }
        write(next)
        return controller.batch {
            val result = applyAll()
            if (result is Result.Saved) activate(rule) else result
        }
    }

    @Synchronized
    fun setEnabled(id: String, enabled: Boolean): Result {
        if (list().none { it.id == id }) return Result.Failed(Reason.NOT_FOUND)
        write(list().map { if (it.id == id) it.copy(enabled = enabled) else it })
        return controller.batch { activate(list().first { it.id == id }) }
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
            prefs.remove(PipelinePrefs.ruleIntro(rule.triggerKey))
            controller.deleteProject(rule.projectId)
            // The rule's own state (counters, timers…) goes with it.
            prefs.keysStartingWith("pipelineState:${rule.projectId}").forEach(prefs::remove)
            write(list().filterNot { it.id == id })
            applyAll()
        }
    }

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

    /** Registers (or unregisters) the rule, with the intro it plays when it takes the Matrix. */
    private fun activate(rule: SimpleRule): Result = runCatching {
        prefs.putString(PipelinePrefs.ruleIntro(rule.triggerKey), rule.intro.name)
        controller.setTrigger(rule.triggerKey, if (rule.enabled) rule.projectId else null)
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
                add("intro=${r.intro.name.lowercase()}")
            }.joinToString(",")
            "${i + 1}:${if (r.enabled) "ON" else "off"}:${r.trigger}->$what${if (extra.isNotEmpty()) "($extra)" else ""}:id=${r.id}"
        }.joinToString(" | ")
        space.linuxct.glyphworks.core.DebugLog.i("RuleList", text)
    }

    companion object {
        const val KEY = "simpleRules"
        private const val DEFAULTS_KEY = "simpleRulesDefaultsInstalled"
        private const val ORDERED_KEY = "simpleRulesOrdered"
    }
}
