package space.linuxct.glyphworks.pipeline.simple

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import space.linuxct.glyphworks.core.Prefs
import space.linuxct.glyphworks.pipeline.runtime.PipelineController
import space.linuxct.glyphworks.pipeline.store.PipelineStore
import java.time.Instant

/**
 * Rules are the source of truth; each saved rule is applied as its own pipeline project and
 * registered as a Standard trigger project, exactly like a hand-made "toy rule".
 * Editing a generated project in the block editor works, but the next simple edit replaces it.
 */
class SimpleRuleRepository(
    private val prefs: Prefs,
    private val store: PipelineStore,
    private val controller: PipelineController,
) {
    sealed interface Result {
        data object Saved : Result
        data class Failed(val message: String) : Result
    }

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val serializer = ListSerializer(SimpleRule.serializer())

    @Synchronized
    fun list(): List<SimpleRule> = prefs.getString(KEY, "").takeIf(String::isNotBlank)
        ?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }
        .orEmpty()

    @Synchronized
    fun save(source: SimpleRule, name: String): Result {
        val rule = source.normalized()
        if (!rule.isComplete) return Result.Failed("Choose an app first.")
        val document = SimpleRuleCompiler.compile(rule, name, Instant.now().toString())
        when (val saved = store.apply(document)) {
            is PipelineStore.SaveResult.Saved -> Unit
            is PipelineStore.SaveResult.Invalid -> return Result.Failed(saved.diagnostics.joinToString("\n") { it.message })
            is PipelineStore.SaveResult.Conflict -> return Result.Failed("The rule changed elsewhere. Try again.")
            is PipelineStore.SaveResult.Failed -> return Result.Failed(saved.message)
        }
        val rules = list()
        write(if (rules.any { it.id == rule.id }) rules.map { if (it.id == rule.id) rule else it } else rules + rule)
        controller.onProjectApplied(rule.projectId)
        return activate(rule)
    }

    @Synchronized
    fun setEnabled(id: String, enabled: Boolean): Result {
        val rule = list().find { it.id == id }?.copy(enabled = enabled) ?: return Result.Failed("Rule not found.")
        write(list().map { if (it.id == id) rule else it })
        return activate(rule)
    }

    @Synchronized
    fun delete(id: String) {
        val rule = list().find { it.id == id } ?: return
        if (controller.advancedFeaturesEnabled) runCatching { controller.setTrigger(rule.triggerKey, null) }
        controller.deleteProject(rule.projectId)
        write(list().filterNot { it.id == id })
    }

    /** Re-registers every rule, e.g. after Advanced features were switched on. */
    @Synchronized
    fun syncAll() { list().forEach(::activate) }

    private fun activate(rule: SimpleRule): Result {
        if (!controller.advancedFeaturesEnabled) return Result.Saved
        return runCatching {
            controller.setTrigger(rule.triggerKey, if (rule.enabled) rule.projectId else null)
            Result.Saved
        }.getOrElse { Result.Failed(it.message ?: "The rule could not be switched on.") }
    }

    private fun write(rules: List<SimpleRule>) = prefs.putString(KEY, json.encodeToString(serializer, rules))

    companion object {
        const val KEY = "simpleRules"
    }
}
