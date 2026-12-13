package space.linuxct.glyphworks.pipeline.simple

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import space.linuxct.glyphworks.pipeline.runtime.RuleIntro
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
    /** A built-in toy id ([SimpleShow.TOYS]), [SimpleShow.DESIGN] or [SimpleShow.OFF]. */
    val show: String = "clock",
    val designId: String = "",
    val designName: String = "",
    /** Also run the toy's own action (roll the die, flip the coin…), when it has one. */
    val withAction: Boolean = false,
    /** 0 means "while the state lasts"; only valid for state triggers. */
    val durationMs: Long = 0,
    val appPackage: String = "",
    val appLabel: String = "",
    val hour: Int = 8,
    val minute: Int = 0,
    val notAtNight: Boolean = false,
    /** Minutes after midnight; the quiet range may cross midnight. */
    val nightFrom: Int = 23 * 60,
    val nightTo: Int = 6 * 60,
    /** Double tap only counts while the phone lies face down. */
    val onlyFaceDown: Boolean = true,
    /**
     * Extra states that must also be true ("only if…"): face down, plugged in, music playing.
     * For a double tap, face down stays in [onlyFaceDown].
     */
    val alsoWhile: List<SimpleTrigger> = emptyList(),
    /** Kept for old saved rules; the list order now decides which rule wins. */
    val important: Boolean = false,
    val enabled: Boolean = true,
    /** The short animation played when the rule takes the Matrix. */
    val intro: RuleIntro.Style = RuleIntro.Style.RING,
    /** The sentence shown for the rule, also used as its project name. */
    val title: String = "",
) {
    val holdsWhileActive: Boolean get() = trigger.isState && durationMs <= 0
    val projectId: String get() = PROJECT_PREFIX + id
    val triggerKey: String get() = TRIGGER_PREFIX + id
    val action: String? get() = if (withAction) SimpleShow.ACTIONS[show] else null
    /** Every state that must hold besides the trigger itself, face down included. */
    val requiredStates: List<SimpleTrigger> get() = (alsoWhile + listOfNotNull(SimpleTrigger.FACE_DOWN.takeIf { trigger == SimpleTrigger.DOUBLE_TAP && onlyFaceDown }))
        .filter { it in SimpleTrigger.CONDITIONS && it != trigger }.distinct()

    /** Repairs combinations the editor can produce while the user is switching options. */
    fun normalized(): SimpleRule {
        var rule = this
        if (!trigger.isState && durationMs <= 0) rule = rule.copy(durationMs = DEFAULT_DURATION_MS)
        if (trigger == SimpleTrigger.ALWAYS) rule = rule.copy(durationMs = 0)
        if (trigger != SimpleTrigger.NOTIFICATION_APP) rule = rule.copy(appPackage = "", appLabel = "")
        if (show != SimpleShow.DESIGN) rule = rule.copy(designId = "", designName = "")
        if (show !in SimpleShow.ACTIONS) rule = rule.copy(withAction = false)
        // A double tap keeps face down in its own switch; the others keep only real extra states.
        if (trigger == SimpleTrigger.DOUBLE_TAP && SimpleTrigger.FACE_DOWN in alsoWhile) rule = rule.copy(onlyFaceDown = true)
        rule = rule.copy(alsoWhile = rule.alsoWhile.filter { it in SimpleTrigger.CONDITIONS && it != trigger && !(trigger == SimpleTrigger.DOUBLE_TAP && it == SimpleTrigger.FACE_DOWN) }.distinct().sortedBy { it.ordinal })
        return rule.copy(
            hour = hour.coerceIn(0, 23), minute = minute.coerceIn(0, 59),
            nightFrom = nightFrom.coerceIn(0, MINUTES_PER_DAY - 1), nightTo = nightTo.coerceIn(0, MINUTES_PER_DAY - 1),
        )
    }

    /** Usable only once every required detail is chosen. */
    val isComplete: Boolean get() = (trigger != SimpleTrigger.NOTIFICATION_APP || appPackage.isNotBlank()) &&
        (show != SimpleShow.DESIGN || designId.isNotBlank()) &&
        (show == SimpleShow.DESIGN || show == SimpleShow.OFF || show in SimpleShow.TOYS)

    companion object {
        const val PROJECT_PREFIX = "simple_"
        const val TRIGGER_PREFIX = "simple_"
        const val DEFAULT_DURATION_MS = 10_000L
        const val MINUTES_PER_DAY = 24 * 60
        val DURATIONS = listOf(5_000L, 10_000L, 30_000L, 60_000L)
        fun newId(): String = pipelineId().take(12)

        /** What a fresh install starts with. */
        /** In priority order: the first rule wins when several want the Matrix. */
        fun defaults(): List<SimpleRule> = listOf(
            // Weather needs location and its own switch: these start off, and switching one on asks.
            SimpleRule(id = "default_tap", trigger = SimpleTrigger.DOUBLE_TAP, show = "weather", durationMs = 10_000, enabled = false),
            SimpleRule(id = "default_morning", trigger = SimpleTrigger.DAILY, show = "weather", durationMs = 30_000, hour = 8, minute = 0, enabled = false),
            SimpleRule(id = "default_charging", trigger = SimpleTrigger.CHARGING, show = "battery", enabled = false),
            SimpleRule(id = "default_facedown", trigger = SimpleTrigger.FACE_DOWN, show = "clock"),
        )
    }
}

object SimpleShow {
    const val DESIGN = "design"
    const val OFF = "off"
    /** Information toys, then games and tools, in the order the editor lists them. */
    val INFO = listOf("clock", "weather", "battery", "notifications", "moon", "solar", "speed", "compass", "level", "visualizer", "eyes")
    val GAMES = listOf("dice", "coin", "bottle", "dino", "counter", "breathing", "timer")
    val TOYS = INFO + GAMES
    /** The engine command each game understands (see NativeCatalog). */
    val ACTIONS = mapOf("dice" to "roll", "coin" to "flip", "bottle" to "spin", "dino" to "restart", "counter" to "increment", "breathing" to "start", "timer" to "start")
}

@Serializable
enum class SimpleTrigger(val isState: Boolean, val input: String = "", val event: String = "") {
    FACE_DOWN(true, input = "orientation.faceDown"),
    SHAKE(false, event = "shake"),
    DOUBLE_TAP(false, event = "tap.double"),
    NOTIFICATION_ANY(false, event = "notification.posted"),
    NOTIFICATION_APP(false, event = "notification.posted"),
    DAILY(false, event = "calendar.daily"),
    // "Plugged in", not "charging": the battery stops charging at 100 % or under charge protection
    // while the phone is still on the charger.
    CHARGING(true, input = "battery.plugged"),
    MUSIC(true, input = "music.app"),
    /** Always wants the Matrix: what shows when no rule above it does (put it last). */
    ALWAYS(true);

    companion object {
        /** The states a rule can also require ("only if…"). */
        val CONDITIONS = listOf(FACE_DOWN, CHARGING, MUSIC)
    }
}

/** Pure translation from a rule to the engine's document format. */
object SimpleRuleCompiler {
    const val CREATED_WITH = "GlyphWorks simple rules"

    fun isGenerated(document: PipelineDocument): Boolean = document.createdWith == CREATED_WITH

    /**
     * [design] is the glyph.design JSON of [SimpleRule.designId], required when the rule shows a design.
     * [priority] comes from the rule's place in the list: higher wins when several rules want the Matrix.
     */
    fun compile(source: SimpleRule, name: String, now: String = "", design: JsonObject? = null, priority: Int = 10): PipelineDocument {
        val rule = source.normalized()
        require(rule.show != SimpleShow.DESIGN || design != null) { "The design for this rule is missing." }
        val scripts = listOfNotNull(script(rule, priority), keyScript(rule))
            // Stable ids: the same rule always compiles to the same document, so saving or moving
            // another rule doesn't make this one look changed (which restarted it).
            .mapIndexed { i, script -> withStableIds(script, "${rule.id}_s$i") }
        val program = Program(id = rule.projectId, name = name, scripts = scripts, description = name)
        return PipelineDocument(
            id = rule.projectId, name = name, author = "GlyphWorks", createdAt = now, modifiedAt = now,
            createdWith = CREATED_WITH, entryPoint = program.id, programs = listOf(program),
            designs = if (rule.show == SimpleShow.DESIGN && design != null) mapOf(rule.designId to design) else emptyMap(),
            panels = if (rule.show == SimpleShow.DESIGN && design != null) designPanels(design) else setOf(13, 25),
        )
    }

    /** The Matrix sizes a design has artwork for, so the project doesn't promise the others. */
    private fun designPanels(design: JsonObject): Set<Int> {
        val variants = design["variants"] as? JsonObject ?: return setOf(13)
        return PANEL_BY_CODENAME.filter { (codename, _) -> ((variants[codename] as? JsonObject)?.get("frames") as? kotlinx.serialization.json.JsonArray)?.isNotEmpty() == true }
            .values.toSet().ifEmpty { setOf(13) }
    }
    private val PANEL_BY_CODENAME = mapOf("bellsprout" to 13, "arbok" to 25)

    /** Priority for the rule at [index] (0 = top of the list) among [count] rules. */
    fun priorityAt(index: Int, count: Int): Int = (count - index).coerceAtLeast(1) * 10

    private fun script(rule: SimpleRule, priority: Int): Script {
        val show = showBlocks(rule, priority)
        val filters = buildList {
            if (rule.trigger == SimpleTrigger.NOTIFICATION_APP) add(op("equal", Expression.event("package"), Expression.str(rule.appPackage)))
            // Checked on the tap itself (the event carries the orientation of that exact sample).
            if (rule.trigger == SimpleTrigger.DOUBLE_TAP && rule.onlyFaceDown) add(Expression.event("faceDown"))
            // Other required states are read from the inputs (for a state trigger they join its condition).
            rule.requiredStates.filterNot { it == SimpleTrigger.FACE_DOWN && rule.trigger == SimpleTrigger.DOUBLE_TAP }.forEach { add(Expression.input(it.input)) }
            if (rule.notAtNight) add(op("not", quietHours(rule.nightFrom, rule.nightTo)))
        }
        if (rule.trigger.isState) {
            // The night filter is part of the watched condition so the rule also reacts when night starts or ends.
            val condition = and(listOf(if (rule.trigger == SimpleTrigger.ALWAYS) Expression.bool(true) else Expression.input(rule.trigger.input)) + filters)
            // Flipping and plugging in also start Nothing's own Glyph animation: wait for it to finish
            // before taking the Matrix. RESTART cancels the wait if the condition ends meanwhile.
            val wait = Block(op = "flow.wait", arguments = mapOf("duration" to Expression.ms(SETTLE_MS)))
            val settles = rule.trigger in SETTLE_TRIGGERS || rule.requiredStates.any { it in SETTLE_TRIGGERS }
            val settled = when {
                !settles -> show
                rule.holdsWhileActive -> listOf(wait) + show
                // A RISING trigger is not restarted when the condition ends: check it again after the wait.
                else -> listOf(wait, branch(condition, show))
            }
            return if (rule.holdsWhileActive) Script(
                name = "Simple rule", reentry = Reentry.RESTART,
                trigger = Trigger("tick", condition, TriggerEdge.CHANGE, initially = true),
                blocks = listOf(branch(condition, settled, listOf(Block(op = "display.release", arguments = mapOf("slot" to Expression.str(SLOT)))))),
            ) else Script(
                name = "Simple rule", reentry = Reentry.RESTART,
                trigger = Trigger("tick", condition, TriggerEdge.RISING),
                blocks = settled,
            )
        }
        val base = if (rule.trigger == SimpleTrigger.DAILY) Trigger("calendar.daily", calendar = CalendarTrigger(rule.hour, rule.minute)) else Trigger(rule.trigger.event)
        // The filters sit on the trigger, not in the script: an event that doesn't pass them (a tap
        // before the phone has lain down 5 s, another app's notification) must not restart the rule,
        // or the running one would be cut before its release and what it shows would stay on.
        val trigger = if (filters.isEmpty()) base else base.copy(condition = and(filters))
        return Script(name = "Simple rule", trigger = trigger, blocks = show, reentry = Reentry.RESTART)
    }

    private fun showBlocks(rule: SimpleRule, priority: Int): List<Block> {
        // The toy goes up with no duration of its own, so its action (roll, flip…) runs while it is
        // on the Matrix; a timed rule then waits and releases. (With the duration on the display
        // block, the action ran after the lease had already been released and did nothing.)
        val output = mapOf(
            "slot" to Expression.str(SLOT),
            "priority" to Expression.num(priority),
            "duration" to Expression.ms(0),
        )
        val display = when (rule.show) {
            SimpleShow.OFF -> listOf(Block(op = "display.off", arguments = output))
            SimpleShow.DESIGN -> listOf(Block(op = "display.animation", arguments = output + mapOf("asset" to Expression.str(rule.designId), "loop" to Expression.bool(true))))
            else -> listOfNotNull(
                Block(op = "display.toy", arguments = output + ("toy" to Expression.str(rule.show))),
                rule.action?.let { Block(op = "native.command", arguments = mapOf("slot" to Expression.str(SLOT), "command" to Expression.str(it))) },
            )
        }
        if (rule.holdsWhileActive || rule.durationMs <= 0) return display
        // "Only if…" states (face down…): the same conditions as their triggers, and the rule ends
        // the moment one of them stops — lifting the phone ends it even halfway through.
        val states = rule.requiredStates
        val wait = if (states.isNotEmpty()) Block(op = "flow.waitUntil", arguments = mapOf(
            "condition" to states.map { op("equal", Expression.input(it.input), Expression.bool(false)) }.reduce { a, b -> op("or", a, b) },
            "timeout" to Expression.ms(rule.durationMs),
        )) else Block(op = "flow.wait", arguments = mapOf("duration" to Expression.ms(rule.durationMs)))
        return display + listOf(
            wait,
            Block(op = "display.release", arguments = mapOf("slot" to Expression.str(SLOT))),
        )
    }

    /**
     * A press of the Essential Key while the rule shows a game runs the game's action again (roll
     * the die again…). The controller only routes keys to a rule while it holds the Matrix.
     */
    private fun keyScript(rule: SimpleRule): Script? {
        val action = SimpleShow.ACTIONS[rule.show] ?: return null
        return Script(name = "Key on the shown toy", trigger = Trigger("key.action"), blocks = listOf(
            Block(op = "native.command", arguments = mapOf("slot" to Expression.str(SLOT), "command" to Expression.str(action))),
            Block(op = "input.consume"),
        ))
    }

    private fun withStableIds(script: Script, prefix: String): Script {
        var n = 0
        fun stable(blocks: List<Block>): List<Block> = blocks.map { block ->
            val id = "${prefix}_b${n++}"
            block.copy(id = id, body = stable(block.body), otherwise = stable(block.otherwise))
        }
        return script.copy(id = prefix, blocks = stable(script.blocks))
    }

    /** True inside the quiet range; a range such as 23:00–06:00 wraps past midnight. */
    internal fun quietHours(from: Int, to: Int): Expression {
        val now = op("add", op("multiply", Expression.input("time.hour"), Expression.num(60)), Expression.input("time.minute"))
        val after = op("greaterEqual", now, Expression.num(from))
        val before = op("less", now, Expression.num(to))
        return if (from <= to) op("and", after, before) else op("or", after, before)
    }

    private const val SLOT = "main"
    /** How long a rule waits after the phone is flipped or plugged in. */
    const val SETTLE_MS = 5_000L
    private val SETTLE_TRIGGERS = setOf(SimpleTrigger.FACE_DOWN, SimpleTrigger.CHARGING)
    private fun op(name: String, vararg args: Expression) = Expression.operation(name, *args)
    private fun and(items: List<Expression>): Expression = items.reduce { acc, next -> op("and", acc, next) }
    private fun branch(condition: Expression, yes: List<Block>, no: List<Block> = emptyList()) =
        Block(op = "flow.if", arguments = mapOf("condition" to condition), body = yes, otherwise = no)
}
