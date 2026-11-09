package space.linuxct.glyphworks.pipeline.simple

import kotlinx.serialization.Serializable
import space.linuxct.pipeline.*

/**
 * A "simple rule" is one sentence: when something happens, show something, for some time.
 * Each rule compiles to an ordinary [PipelineDocument] that the existing engine runs as a
 * Standard trigger project; nothing in the engine knows simple rules exist.
 */
@Serializable
data class SimpleRule(
    val id: String,
    val trigger: SimpleTrigger = SimpleTrigger.FACE_DOWN,
    val display: SimpleDisplay = SimpleDisplay.CLOCK,
    /** 0 means "while the state lasts"; only valid for state triggers. */
    val durationMs: Long = 0,
    val appPackage: String = "",
    val appLabel: String = "",
    val hour: Int = 8,
    val minute: Int = 0,
    val notAtNight: Boolean = false,
    val important: Boolean = false,
    val enabled: Boolean = true,
) {
    val holdsWhileActive: Boolean get() = trigger.isState && durationMs <= 0
    val projectId: String get() = PROJECT_PREFIX + id
    val triggerKey: String get() = TRIGGER_PREFIX + id

    /** Repairs combinations the editor can produce while the user is switching options. */
    fun normalized(): SimpleRule {
        var rule = this
        if (!trigger.isState && durationMs <= 0) rule = rule.copy(durationMs = DEFAULT_DURATION_MS)
        if (trigger != SimpleTrigger.NOTIFICATION_APP) rule = rule.copy(appPackage = "", appLabel = "")
        return rule.copy(hour = hour.coerceIn(0, 23), minute = minute.coerceIn(0, 59))
    }

    /** Usable only once every required detail is chosen. */
    val isComplete: Boolean get() = trigger != SimpleTrigger.NOTIFICATION_APP || appPackage.isNotBlank()

    companion object {
        const val PROJECT_PREFIX = "simple_"
        const val TRIGGER_PREFIX = "simple_"
        const val DEFAULT_DURATION_MS = 10_000L
        val DURATIONS = listOf(5_000L, 10_000L, 30_000L, 60_000L)
        fun newId(): String = pipelineId().take(12)
    }
}

@Serializable
enum class SimpleTrigger(val isState: Boolean, val input: String = "", val event: String = "") {
    FACE_DOWN(true, input = "orientation.faceDown"),
    SHAKE(false, event = "shake"),
    NOTIFICATION_ANY(false, event = "notification.posted"),
    NOTIFICATION_APP(false, event = "notification.posted"),
    DAILY(false, event = "calendar.daily"),
    CHARGING(true, input = "battery.charging"),
    MUSIC(true, input = "music.playing"),
}

@Serializable
enum class SimpleDisplay(val toy: String?) {
    CLOCK("clock"),
    WEATHER("weather"),
    BATTERY("battery"),
    NOTIFICATIONS("notifications"),
    CUSTOM("custom"),
    OFF(null),
}

/** Pure translation from a rule to the engine's document format. */
object SimpleRuleCompiler {
    const val CREATED_WITH = "GlyphWorks simple rules"

    fun isGenerated(document: PipelineDocument): Boolean = document.createdWith == CREATED_WITH

    fun compile(source: SimpleRule, name: String, now: String = ""): PipelineDocument {
        val rule = source.normalized()
        val program = Program(id = rule.projectId, name = name, scripts = listOf(script(rule)), description = name)
        return PipelineDocument(
            id = rule.projectId, name = name, author = "GlyphWorks", createdAt = now, modifiedAt = now,
            createdWith = CREATED_WITH, entryPoint = program.id, programs = listOf(program),
        )
    }

    /** Higher wins when several rules want the Matrix at once; short alerts beat lasting states. */
    fun priority(rule: SimpleRule): Int = when {
        rule.holdsWhileActive && rule.important -> 20
        rule.holdsWhileActive -> 0
        rule.important -> 30
        else -> 10
    }

    private fun script(rule: SimpleRule): Script {
        val show = showBlock(rule)
        val filters = buildList {
            if (rule.trigger == SimpleTrigger.NOTIFICATION_APP) add(op("equal", Expression.event("package"), Expression.str(rule.appPackage)))
            if (rule.notAtNight) add(op("not", night()))
        }
        if (rule.trigger.isState) {
            // The night filter is part of the watched condition so the rule also reacts when night starts or ends.
            val condition = and(listOf(Expression.input(rule.trigger.input)) + filters)
            return if (rule.holdsWhileActive) Script(
                name = "Simple rule", reentry = Reentry.RESTART,
                trigger = Trigger("tick", condition, TriggerEdge.CHANGE, initially = true),
                blocks = listOf(branch(condition, listOf(show), listOf(Block(op = "display.release", arguments = mapOf("slot" to Expression.str(SLOT)))))),
            ) else Script(
                name = "Simple rule", reentry = Reentry.RESTART,
                trigger = Trigger("tick", condition, TriggerEdge.RISING),
                blocks = listOf(show),
            )
        }
        val trigger = if (rule.trigger == SimpleTrigger.DAILY) Trigger("calendar.daily", calendar = CalendarTrigger(rule.hour, rule.minute)) else Trigger(rule.trigger.event)
        val blocks = if (filters.isEmpty()) listOf(show) else listOf(branch(and(filters), listOf(show)))
        return Script(name = "Simple rule", trigger = trigger, blocks = blocks, reentry = Reentry.RESTART)
    }

    private fun showBlock(rule: SimpleRule): Block {
        val output = mapOf(
            "slot" to Expression.str(SLOT),
            "priority" to Expression.num(priority(rule)),
            "duration" to Expression.ms(if (rule.holdsWhileActive) 0 else rule.durationMs),
        )
        val toy = rule.display.toy ?: return Block(op = "display.off", arguments = output)
        return Block(op = "display.toy", arguments = output + ("toy" to Expression.str(toy)))
    }

    private const val SLOT = "main"
    private fun night() = op("or", op("greaterEqual", Expression.input("time.hour"), Expression.num(23)), op("less", Expression.input("time.hour"), Expression.num(6)))
    private fun op(name: String, vararg args: Expression) = Expression.operation(name, *args)
    private fun and(items: List<Expression>): Expression = items.reduce { acc, next -> op("and", acc, next) }
    private fun branch(condition: Expression, yes: List<Block>, no: List<Block> = emptyList()) =
        Block(op = "flow.if", arguments = mapOf("condition" to condition), body = yes, otherwise = no)
}
