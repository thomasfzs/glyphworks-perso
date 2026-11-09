package space.linuxct.glyphworks.pipeline.simple

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.pipeline.*

class SimpleRuleCompilerTest {
    private class Host : PipelineHost {
        var elapsed = 0L
        override val size = 13
        override val clock = object : PipelineClock {
            override fun elapsedMillis() = elapsed
            // Mid-afternoon UTC on 2026-09-21, so "not at night" rules are allowed.
            override fun wallMillis() = 1_790_000_000_000L + elapsed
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

    private fun every(): List<SimpleRule> = SimpleTrigger.entries.flatMap { trigger ->
        SimpleDisplay.entries.flatMap { display ->
            val durations = if (trigger.isState) listOf(0L, 10_000L) else listOf(10_000L)
            durations.flatMap { duration -> listOf(false, true).map { flag ->
                SimpleRule(id = "r${trigger.ordinal}${display.ordinal}$duration$flag", trigger = trigger, display = display, durationMs = duration,
                    appPackage = "com.whatsapp", appLabel = "WhatsApp", notAtNight = flag, important = flag)
            } }
        }
    }

    @Test fun `every combination compiles to a valid document that survives storage`() {
        for (rule in every()) {
            val document = SimpleRuleCompiler.compile(rule, "Rule")
            assertEquals(rule.toString(), emptyList<Diagnostic>(), PipelineCodec.validate(document))
            val decoded = PipelineCodec.decode(PipelineCodec.encode(document))
            assertTrue("$rule: $decoded", decoded is PipelineCodec.Result.Ok)
            assertTrue(SimpleRuleCompiler.isGenerated(document))
            assertTrue(Regex("[A-Za-z0-9_-]{1,64}").matches(document.id))
        }
    }

    @Test fun `face down shows the clock only while face down`() {
        val host = Host()
        val runtime = PipelineRuntime(SimpleRuleCompiler.compile(SimpleRule(id = "a", trigger = SimpleTrigger.FACE_DOWN, display = SimpleDisplay.CLOCK), "Rule"), host)
        host.input["orientation.faceDown"] = boolean(false)
        runtime.start(); host.step(runtime, 100)
        assertFalse(runtime.hasDisplay())
        host.input["orientation.faceDown"] = boolean(true); host.step(runtime, 100)
        assertTrue(runtime.hasDisplay()); assertEquals(listOf("clock"), host.shown)
        host.input["orientation.faceDown"] = boolean(false); host.step(runtime, 100)
        assertFalse(runtime.hasDisplay())
        assertTrue(host.errors.toString(), host.errors.isEmpty())
        runtime.close()
    }

    @Test fun `app notification rule ignores other apps and expires after its duration`() {
        val rule = SimpleRule(id = "b", trigger = SimpleTrigger.NOTIFICATION_APP, display = SimpleDisplay.NOTIFICATIONS, durationMs = 5_000, appPackage = "com.whatsapp", appLabel = "WhatsApp", important = true)
        val host = Host()
        val runtime = PipelineRuntime(SimpleRuleCompiler.compile(rule, "Rule"), host)
        runtime.start(); host.step(runtime, 50)
        runtime.dispatch(PipelineEvent("notification.posted", mapOf("package" to text("com.google.android.gm"))))
        host.step(runtime, 50)
        assertFalse(runtime.hasDisplay())
        runtime.dispatch(PipelineEvent("notification.posted", mapOf("package" to text("com.whatsapp"))))
        host.step(runtime, 50)
        assertTrue(runtime.hasDisplay()); assertEquals(30, runtime.presentationPriority())
        host.step(runtime, 6_000)
        assertFalse(runtime.hasDisplay())
        assertTrue(host.errors.toString(), host.errors.isEmpty())
        runtime.close()
    }

    @Test fun `normalizing fixes durations and drops stale app choices`() {
        val rule = SimpleRule(id = "c", trigger = SimpleTrigger.SHAKE, durationMs = 0, appPackage = "x", appLabel = "X").normalized()
        assertEquals(SimpleRule.DEFAULT_DURATION_MS, rule.durationMs)
        assertEquals("", rule.appPackage)
        assertFalse(SimpleRule(id = "d", trigger = SimpleTrigger.NOTIFICATION_APP).isComplete)
    }
}
