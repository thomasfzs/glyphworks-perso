package space.linuxct.glyphworks.ui.pipeline.simple

import android.content.res.Resources
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.pipeline.simple.SimpleRule
import space.linuxct.glyphworks.pipeline.simple.SimpleShow
import space.linuxct.glyphworks.pipeline.simple.SimpleTrigger

/** Every sentence fragment a rule needs, so the list, the editor and the project name agree. */
internal object SimpleRuleWording {
    fun triggerChip(trigger: SimpleTrigger) = when (trigger) {
        SimpleTrigger.FACE_DOWN -> R.string.simple_rules_trigger_face_down
        SimpleTrigger.SHAKE -> R.string.simple_rules_trigger_shake
        SimpleTrigger.DOUBLE_TAP -> R.string.simple_rules_trigger_double_tap
        SimpleTrigger.NOTIFICATION_ANY -> R.string.simple_rules_trigger_notification_any
        SimpleTrigger.NOTIFICATION_APP -> R.string.simple_rules_trigger_notification_app
        SimpleTrigger.DAILY -> R.string.simple_rules_trigger_daily
        SimpleTrigger.CHARGING -> R.string.simple_rules_trigger_charging
        SimpleTrigger.MUSIC -> R.string.simple_rules_trigger_music
        SimpleTrigger.ALWAYS -> R.string.v7_trigger_always
    }

    val triggerGroups = listOf(
        R.string.v7_group_base to listOf(SimpleTrigger.ALWAYS),
        R.string.simple_rules_group_phone to listOf(SimpleTrigger.FACE_DOWN, SimpleTrigger.SHAKE, SimpleTrigger.DOUBLE_TAP),
        R.string.simple_rules_group_notifications to listOf(SimpleTrigger.NOTIFICATION_ANY, SimpleTrigger.NOTIFICATION_APP),
        R.string.simple_rules_group_time to listOf(SimpleTrigger.DAILY),
        R.string.simple_rules_group_power to listOf(SimpleTrigger.CHARGING, SimpleTrigger.MUSIC),
    )

    fun tile(res: Resources, show: String): String = when (show) {
        SimpleShow.OFF -> res.getString(R.string.simple_rules_display_off_tile)
        else -> TILES[show]?.let(res::getString) ?: show
    }

    fun showLabel(res: Resources, rule: SimpleRule): String = when (rule.show) {
        SimpleShow.DESIGN -> rule.designName.ifBlank { res.getString(R.string.simple_rules_design_missing) }
        else -> tile(res, rule.show)
    }

    fun clock(hour: Int, minute: Int) = "%02d:%02d".format(hour, minute)
    fun clock(minutes: Int) = clock(minutes / 60, minutes % 60)

    fun duration(res: Resources, ms: Long): String =
        if (ms >= 60_000) res.getString(R.string.simple_rules_minutes, (ms / 60_000).toInt()) else res.getString(R.string.simple_rules_seconds, (ms / 1000).toInt())

    fun hold(res: Resources, trigger: SimpleTrigger): String? = when (trigger) {
        SimpleTrigger.FACE_DOWN -> res.getString(R.string.simple_rules_hold_face_down)
        SimpleTrigger.CHARGING -> res.getString(R.string.simple_rules_hold_charging)
        SimpleTrigger.MUSIC -> res.getString(R.string.simple_rules_hold_music)
        SimpleTrigger.ALWAYS -> res.getString(R.string.v7_hold_always)
        else -> null
    }

    fun quietRange(res: Resources, rule: SimpleRule) = res.getString(R.string.simple_rules_night_range, clock(rule.nightFrom), clock(rule.nightTo))

    fun action(res: Resources, show: String): String? = ACTS[show]?.let(res::getString)

    private fun triggerPhrase(res: Resources, rule: SimpleRule): String = when (rule.trigger) {
        SimpleTrigger.FACE_DOWN -> res.getString(R.string.simple_rules_phrase_face_down)
        SimpleTrigger.SHAKE -> res.getString(R.string.simple_rules_phrase_shake)
        SimpleTrigger.DOUBLE_TAP -> res.getString(if (rule.onlyFaceDown) R.string.simple_rules_phrase_double_tap_face_down else R.string.simple_rules_phrase_double_tap)
        SimpleTrigger.NOTIFICATION_ANY -> res.getString(R.string.simple_rules_phrase_notification_any)
        SimpleTrigger.NOTIFICATION_APP -> if (rule.appLabel.isBlank()) res.getString(R.string.simple_rules_phrase_notification_app_unset) else res.getString(R.string.simple_rules_phrase_notification_app, rule.appLabel)
        SimpleTrigger.DAILY -> res.getString(R.string.simple_rules_phrase_daily, clock(rule.hour, rule.minute))
        SimpleTrigger.CHARGING -> res.getString(R.string.simple_rules_phrase_charging)
        SimpleTrigger.MUSIC -> res.getString(R.string.simple_rules_phrase_music)
        SimpleTrigger.ALWAYS -> ""
    }

    private fun showPhrase(res: Resources, rule: SimpleRule): String {
        val base = when (rule.show) {
            SimpleShow.OFF -> res.getString(R.string.simple_rules_action_off)
            SimpleShow.DESIGN -> res.getString(R.string.simple_rules_action_design, showLabel(res, rule))
            else -> SHOWS[rule.show]?.let(res::getString) ?: rule.show
        }
        val act = if (rule.withAction) action(res, rule.show) else null
        return if (act != null) "$base ${res.getString(R.string.simple_rules_and)} $act" else base
    }

    private fun forPhrase(res: Resources, rule: SimpleRule): String =
        if (rule.holdsWhileActive) hold(res, rule.trigger).orEmpty() else res.getString(R.string.simple_rules_for_duration, duration(res, rule.normalized().durationMs))

    /** The sentence shown on top of the editor; also used as the generated project's name. */
    fun sentence(res: Resources, rule: SimpleRule): String =
        if (rule.trigger == SimpleTrigger.ALWAYS) {
            val base = res.getString(R.string.v7_sentence_always, showPhrase(res, rule))
            if (rule.notAtNight) base.removeSuffix(".") + ", " + res.getString(R.string.v7_sentence_except, quietRange(res, rule)) + "." else base
        } else if (rule.notAtNight) res.getString(R.string.simple_rules_sentence_quiet, triggerPhrase(res, rule), showPhrase(res, rule), forPhrase(res, rule), quietRange(res, rule))
        else res.getString(R.string.simple_rules_sentence, triggerPhrase(res, rule), showPhrase(res, rule), forPhrase(res, rule))

    fun whenLabel(res: Resources, rule: SimpleRule): String {
        val base = res.getString(triggerChip(rule.trigger)).removeSuffix("…")
        return when (rule.trigger) {
            SimpleTrigger.NOTIFICATION_APP -> rule.appLabel.ifBlank { base }
            SimpleTrigger.DAILY -> "$base ${clock(rule.hour, rule.minute)}"
            else -> base
        }
    }

    fun whatLabel(res: Resources, rule: SimpleRule, includeShow: Boolean = true): String {
        val time = if (rule.holdsWhileActive) hold(res, rule.trigger).orEmpty() else duration(res, rule.normalized().durationMs)
        val night = if (rule.notAtNight) " · " + res.getString(R.string.simple_rules_not_range, quietRange(res, rule)) else ""
        val intro = if (rule.intro == space.linuxct.glyphworks.pipeline.runtime.RuleIntro.Style.NONE) "" else " · " + res.getString(introLabel(rule.intro))
        return (if (includeShow) showLabel(res, rule) + " · " else "") + time + intro + night
    }

    private val TILES = mapOf("clock" to R.string.simple_rules_tile_clock, "weather" to R.string.simple_rules_tile_weather, "battery" to R.string.simple_rules_tile_battery, "notifications" to R.string.simple_rules_tile_notifications, "moon" to R.string.simple_rules_tile_moon, "solar" to R.string.simple_rules_tile_solar, "speed" to R.string.simple_rules_tile_speed, "compass" to R.string.simple_rules_tile_compass, "level" to R.string.simple_rules_tile_level, "visualizer" to R.string.simple_rules_tile_visualizer, "eyes" to R.string.simple_rules_tile_eyes, "ambient" to R.string.simple_rules_tile_ambient, "dice" to R.string.simple_rules_tile_dice, "coin" to R.string.simple_rules_tile_coin, "bottle" to R.string.simple_rules_tile_bottle, "dino" to R.string.simple_rules_tile_dino, "counter" to R.string.simple_rules_tile_counter, "breathing" to R.string.simple_rules_tile_breathing, "timer" to R.string.simple_rules_tile_timer)
    private val SHOWS = mapOf("clock" to R.string.simple_rules_show_clock, "weather" to R.string.simple_rules_show_weather, "battery" to R.string.simple_rules_show_battery, "notifications" to R.string.simple_rules_show_notifications, "moon" to R.string.simple_rules_show_moon, "solar" to R.string.simple_rules_show_solar, "speed" to R.string.simple_rules_show_speed, "compass" to R.string.simple_rules_show_compass, "level" to R.string.simple_rules_show_level, "visualizer" to R.string.simple_rules_show_visualizer, "eyes" to R.string.simple_rules_show_eyes, "ambient" to R.string.simple_rules_show_ambient, "dice" to R.string.simple_rules_show_dice, "coin" to R.string.simple_rules_show_coin, "bottle" to R.string.simple_rules_show_bottle, "dino" to R.string.simple_rules_show_dino, "counter" to R.string.simple_rules_show_counter, "breathing" to R.string.simple_rules_show_breathing, "timer" to R.string.simple_rules_show_timer)
    private val ACTS = mapOf("dice" to R.string.simple_rules_act_dice, "coin" to R.string.simple_rules_act_coin, "bottle" to R.string.simple_rules_act_bottle, "dino" to R.string.simple_rules_act_dino, "counter" to R.string.simple_rules_act_counter, "breathing" to R.string.simple_rules_act_breathing, "timer" to R.string.simple_rules_act_timer)
}
