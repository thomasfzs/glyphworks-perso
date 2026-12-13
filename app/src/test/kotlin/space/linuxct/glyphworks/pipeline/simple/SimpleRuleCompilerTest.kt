package space.linuxct.glyphworks.pipeline.simple

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.pipeline.*

class SimpleRuleCompilerTest {
    private class Host : PipelineHost {
        var elapsed = 0L
        var wallOverride: Long? = null
        override val size = 13
        override val clock = object : PipelineClock {
            override fun elapsedMillis() = elapsed
            // Mid-afternoon UTC on 2026-09-21, so "not at night" rules are allowed.
            override fun wallMillis() = (wallOverride ?: 1_790_000_000_000L) + elapsed
        }
        override val random = object : PipelineRandom { override fun nextInt(bound: Int) = 0; override fun nextDouble() = 0.5 }
        val input = mutableMapOf<String, Value>()
        val shown = mutableListOf<String>()
        val errors = mutableListOf<Diagnostic>()
        override fun inputs() = input.toMap()
        override fun output(frame: IntArray) {}
        override fun diagnostic(diagnostic: Diagnostic) { errors += diagnostic }
        override fun createNative(type: String, context: NativeContext) = object : NativeBehavior {
            override fun start() { shown += type; context.emitFrame(IntArray(169) { 1 }) }
            override fun suspend() {}
            override fun resume() {}
            override fun close() {}
            override fun event(event: PipelineEvent) {}
            override fun command(name: String, arguments: Map<String, Value>) {}
        }
        override fun readState(programId: String, variableId: String): Value? = null
        override fun writeState(programId: String, variableId: String, value: Value) {}
        override fun demand(capabilities: Set<String>) {}
        fun step(runtime: PipelineRuntime, ms: Long) { repeat((ms / 25).toInt()) { elapsed += 25; runtime.advance() } }
    }

    private val design = kotlinx.serialization.json.Json.parseToJsonElement(
        """{"format":"glyph.design","formatVersion":1,"id":"heart","name":"Heart","createdAt":"2026-11-13T12:00:00Z","modifiedAt":"2026-11-13T12:00:00Z","kind":"dynamic","loop":true,"levels":[0,2048,4095],"variants":{"bellsprout":{"frames":[{"durationMs":200,"cells":"${"0".repeat(84)}2${"0".repeat(84)}"},{"durationMs":200,"cells":"${"1".repeat(169)}"}]}}}"""
    ) as kotlinx.serialization.json.JsonObject

    private fun every(): List<SimpleRule> = SimpleTrigger.entries.flatMap { trigger ->
        (SimpleShow.TOYS + SimpleShow.OFF + SimpleShow.DESIGN).flatMap { show ->
            val durations = if (trigger.isState) listOf(0L, 10_000L) else listOf(10_000L)
            durations.flatMap { duration -> listOf(false, true).map { flag ->
                SimpleRule(id = "r${trigger.ordinal}_${show}_$duration$flag", trigger = trigger, show = show, durationMs = duration,
                    designId = "heart", designName = "Heart", withAction = flag, onlyFaceDown = flag,
                    appPackage = "com.whatsapp", appLabel = "WhatsApp", notAtNight = flag, nightFrom = if (flag) 22 * 60 + 30 else 23 * 60, important = flag)
            } }
        }
    }

    @Test fun `every combination compiles to a valid document that survives storage`() {
        for (rule in every()) {
            val document = SimpleRuleCompiler.compile(rule, "Rule", design = if (rule.show == SimpleShow.DESIGN) design else null)
            assertEquals(rule.toString(), emptyList<Diagnostic>(), PipelineCodec.validate(document))
            val decoded = PipelineCodec.decode(PipelineCodec.encode(document))
            assertTrue("$rule: $decoded", decoded is PipelineCodec.Result.Ok)
            assertTrue(SimpleRuleCompiler.isGenerated(document))
            assertTrue(Regex("[A-Za-z0-9_-]{1,64}").matches(document.id))
        }
    }

    @Test fun `default rules are complete and valid`() {
        for (rule in SimpleRule.defaults()) {
            assertTrue(rule.toString(), rule.isComplete)
            assertEquals(emptyList<Diagnostic>(), PipelineCodec.validate(SimpleRuleCompiler.compile(rule, "Rule")))
        }
    }

    @Test fun `music only if face down needs both, and stops when either ends`() {
        val host = Host()
        val rule = SimpleRule(id = "m", trigger = SimpleTrigger.MUSIC, show = "visualizer", alsoWhile = listOf(SimpleTrigger.FACE_DOWN))
        assertEquals(listOf(SimpleTrigger.FACE_DOWN), rule.normalized().requiredStates)
        val runtime = PipelineRuntime(SimpleRuleCompiler.compile(rule, "Rule"), host)
        host.input["music.app"] = boolean(true); host.input["orientation.faceDown"] = boolean(false)
        runtime.start(); host.step(runtime, 6_000)
        assertFalse("music alone is not enough", runtime.hasDisplay())
        host.input["orientation.faceDown"] = boolean(true); host.step(runtime, SimpleRuleCompiler.SETTLE_MS + 200)
        assertTrue(runtime.hasDisplay())
        host.input["music.app"] = boolean(false); host.step(runtime, 50)
        assertFalse("music stopped", runtime.hasDisplay())
        assertTrue(host.errors.toString(), host.errors.isEmpty())
        runtime.close()
    }

    @Test fun `a timed rule with an extra state ends when that state ends`() {
        val host = Host()
        val rule = SimpleRule(id = "s", trigger = SimpleTrigger.SHAKE, show = "dice", durationMs = 10_000, alsoWhile = listOf(SimpleTrigger.CHARGING))
        val runtime = PipelineRuntime(SimpleRuleCompiler.compile(rule, "Rule"), host)
        host.input["battery.plugged"] = boolean(false)
        runtime.start(); host.step(runtime, 50)
        runtime.dispatch(PipelineEvent("shake")); host.step(runtime, 50)
        assertFalse("not charging", runtime.hasDisplay())
        host.input["battery.plugged"] = boolean(true)
        runtime.dispatch(PipelineEvent("shake")); host.step(runtime, 50)
        assertTrue(runtime.hasDisplay())
        host.input["battery.plugged"] = boolean(false); host.step(runtime, 50)
        assertFalse("unplugged: off at once", runtime.hasDisplay())
        runtime.close()
    }

    @Test fun `always shows its toy straight away and keeps it`() {
        val host = Host()
        val runtime = PipelineRuntime(SimpleRuleCompiler.compile(SimpleRule(id = "a", trigger = SimpleTrigger.ALWAYS, show = "clock", durationMs = 10_000), "Rule"), host)
        runtime.start(); host.step(runtime, 100)
        assertTrue(runtime.hasDisplay()); assertEquals(listOf("clock"), host.shown)
        host.step(runtime, 60_000)
        assertTrue("never times out", runtime.hasDisplay())
        assertTrue(host.errors.toString(), host.errors.isEmpty())
        runtime.close()
    }

    @Test fun `face down shows the clock only while face down`() {
        val host = Host()
        val runtime = PipelineRuntime(SimpleRuleCompiler.compile(SimpleRule(id = "a", trigger = SimpleTrigger.FACE_DOWN, show = "clock"), "Rule"), host)
        host.input["orientation.faceDown"] = boolean(false)
        runtime.start(); host.step(runtime, 100)
        assertFalse(runtime.hasDisplay())
        // Flipped back before Nothing's own animation ends: nothing is shown.
        host.input["orientation.faceDown"] = boolean(true); host.step(runtime, 2_000)
        assertFalse("waits for the system animation", runtime.hasDisplay())
        host.input["orientation.faceDown"] = boolean(false); host.step(runtime, 4_000)
        assertFalse(runtime.hasDisplay())
        host.input["orientation.faceDown"] = boolean(true); host.step(runtime, 100)
        assertFalse(runtime.hasDisplay())
        host.step(runtime, SimpleRuleCompiler.SETTLE_MS)
        assertTrue(runtime.hasDisplay()); assertEquals(listOf("clock"), host.shown)
        host.input["orientation.faceDown"] = boolean(false); host.step(runtime, 100)
        assertFalse(runtime.hasDisplay())
        assertTrue(host.errors.toString(), host.errors.isEmpty())
        runtime.close()
    }

    @Test fun `app notification rule ignores other apps and expires after its duration`() {
        val rule = SimpleRule(id = "b", trigger = SimpleTrigger.NOTIFICATION_APP, show = "notifications", durationMs = 5_000, appPackage = "com.whatsapp", appLabel = "WhatsApp", important = true)
        val host = Host()
        val runtime = PipelineRuntime(SimpleRuleCompiler.compile(rule, "Rule", priority = SimpleRuleCompiler.priorityAt(0, 3)), host)
        runtime.start(); host.step(runtime, 50)
        runtime.dispatch(PipelineEvent("notification.posted", mapOf("package" to text("com.google.android.gm"))))
        host.step(runtime, 50)
        assertFalse(runtime.hasDisplay())
        runtime.dispatch(PipelineEvent("notification.posted", mapOf("package" to text("com.whatsapp"))))
        host.step(runtime, 50)
        assertTrue(runtime.hasDisplay()); assertEquals(SimpleRuleCompiler.priorityAt(0, 3), runtime.presentationPriority())
        host.step(runtime, 6_000)
        assertFalse(runtime.hasDisplay())
        assertTrue(host.errors.toString(), host.errors.isEmpty())
        runtime.close()
    }

    @Test fun `a face down only tap rule goes off the moment the phone is lifted`() {
        val host = Host()
        val tap = PipelineRuntime(SimpleRuleCompiler.compile(SimpleRule(id = "t", trigger = SimpleTrigger.DOUBLE_TAP, show = "eyes", durationMs = 10_000, onlyFaceDown = true), "Tap"), host)
        host.input["orientation.faceDown"] = boolean(true)
        tap.start(); host.step(tap, 50)
        tap.dispatch(PipelineEvent("tap.double", mapOf("faceDown" to boolean(true)))); host.step(tap, 50)
        assertTrue(tap.hasDisplay())
        host.step(tap, 2_000)
        assertTrue("still face down: still shown", tap.hasDisplay())
        host.input["orientation.faceDown"] = boolean(false); host.step(tap, 50)
        assertFalse("lifted: off at once", tap.hasDisplay())
        assertTrue(host.errors.toString(), host.errors.isEmpty())
        tap.close()
    }

    @Test fun `a tap that doesn't count leaves the running rule to end on time`() {
        // Measured: eyes on, then a tap judged "not face down long enough" restarted the rule,
        // which stopped before its release, and the eyes stayed on for good.
        val host = Host()
        val tap = PipelineRuntime(SimpleRuleCompiler.compile(SimpleRule(id = "t", trigger = SimpleTrigger.DOUBLE_TAP, show = "eyes", durationMs = 10_000, onlyFaceDown = true), "Tap"), host)
        host.input["orientation.faceDown"] = boolean(true)
        tap.start(); host.step(tap, 50)
        tap.dispatch(PipelineEvent("tap.double", mapOf("faceDown" to boolean(true)))); host.step(tap, 3_000)
        tap.dispatch(PipelineEvent("tap.double", mapOf("faceDown" to boolean(false)))); host.step(tap, 50)
        assertTrue("still shown until its 10 s are up", tap.hasDisplay())
        host.step(tap, 8_000)
        assertFalse("off after 10 s", tap.hasDisplay())
        assertTrue(host.errors.toString(), host.errors.isEmpty())
        tap.close()
    }

    @Test fun `double tap only counts face down and shows over the face down clock`() {
        val host = Host()
        val defaults = SimpleRule.defaults()
        val faceDownIndex = defaults.indexOfFirst { it.trigger == SimpleTrigger.FACE_DOWN }
        val tapIndex = defaults.indexOfFirst { it.trigger == SimpleTrigger.DOUBLE_TAP }
        assertTrue("the tap rule is above face down by default", tapIndex < faceDownIndex)
        val faceDown = PipelineRuntime(SimpleRuleCompiler.compile(defaults[faceDownIndex], "Clock", priority = SimpleRuleCompiler.priorityAt(faceDownIndex, defaults.size)), host)
        val tap = PipelineRuntime(SimpleRuleCompiler.compile(defaults[tapIndex], "Tap", priority = SimpleRuleCompiler.priorityAt(tapIndex, defaults.size)), host)
        host.input["orientation.faceDown"] = boolean(false)
        faceDown.start(); tap.start(); host.step(faceDown, 50); host.step(tap, 50)
        tap.dispatch(PipelineEvent("tap.double", mapOf("faceDown" to boolean(false)))); host.step(tap, 50)
        assertFalse("not face down", tap.hasDisplay())
        host.input["orientation.faceDown"] = boolean(true); host.step(faceDown, 100 + SimpleRuleCompiler.SETTLE_MS); host.step(tap, 100)
        tap.dispatch(PipelineEvent("tap.double", mapOf("faceDown" to boolean(true)))); host.step(tap, 50)
        assertTrue(tap.hasDisplay()); assertTrue(faceDown.hasDisplay())
        assertTrue((tap.presentationPriority() ?: 0) > (faceDown.presentationPriority() ?: 0))
        host.step(tap, 11_000)
        assertFalse(tap.hasDisplay()); assertTrue(faceDown.hasDisplay())
        assertTrue(host.errors.toString(), host.errors.isEmpty())
        faceDown.close(); tap.close()
    }

    @Test fun `a game rule also runs the game's action`() {
        val rule = SimpleRule(id = "g", trigger = SimpleTrigger.SHAKE, show = "dice", withAction = true)
        val scripts = SimpleRuleCompiler.compile(rule, "Dice").programs.single().scripts
        val blocks = scripts.first().blocks
        // The action runs while the toy is up; then the rule waits and releases.
        assertEquals(listOf("display.toy", "native.command", "flow.wait", "display.release"), blocks.map { it.op })
        assertEquals("roll", blocks[1].arguments["command"]?.value?.text())
        // A key press while the dice are shown rolls them again.
        assertEquals("key.action", scripts[1].trigger.event)
        assertEquals(listOf("native.command", "input.consume"), scripts[1].blocks.map { it.op })
    }

    @Test fun `compiling the same rule twice gives the same document`() {
        val rule = SimpleRule(id = "s", trigger = SimpleTrigger.FACE_DOWN, show = "clock")
        assertEquals(SimpleRuleCompiler.compile(rule, "R", now = "x"), SimpleRuleCompiler.compile(rule, "R", now = "x"))
    }

    @Test fun `quiet hours wrap past midnight`() {
        fun quiet(from: Int, to: Int, hour: Int, minute: Int): Boolean {
            val host = Host()
            val doc = PipelineDocument(entryPoint = "p", programs = listOf(Program(id = "p", name = "p", variables = listOf(Variable("q", "q", ValueType.BOOLEAN, boolean(false))),
                scripts = listOf(Script(blocks = listOf(Block(op = "variable.set", arguments = mapOf("variable" to Expression.str("q"), "value" to SimpleRuleCompiler.quietHours(from, to)))))))))
            val runtime = PipelineRuntime(doc, host)
            host.wallOverride = java.time.ZonedDateTime.of(2026, 11, 13, hour, minute, 0, 0, java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            runtime.start(); val q = runtime.values()["q"]?.boolean() ?: false; runtime.close(); return q
        }
        assertTrue(quiet(22 * 60 + 30, 6 * 60, 23, 10))
        assertTrue(quiet(22 * 60 + 30, 6 * 60, 3, 0))
        assertFalse(quiet(22 * 60 + 30, 6 * 60, 12, 0))
        assertFalse(quiet(22 * 60 + 30, 6 * 60, 22, 29))
        assertTrue(quiet(13 * 60, 14 * 60, 13, 30))
        assertFalse(quiet(13 * 60, 14 * 60, 14, 0))
    }

    @Test fun `normalizing fixes durations and drops stale app choices`() {
        val rule = SimpleRule(id = "c", trigger = SimpleTrigger.SHAKE, durationMs = 0, appPackage = "x", appLabel = "X", withAction = true).normalized()
        assertFalse("the clock has no action", rule.withAction)
        assertEquals(SimpleRule.DEFAULT_DURATION_MS, rule.durationMs)
        assertEquals("", rule.appPackage)
        assertFalse(SimpleRule(id = "d", trigger = SimpleTrigger.NOTIFICATION_APP).isComplete)
    }
}
