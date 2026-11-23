package space.linuxct.glyphworks.pipeline.runtime

object PipelinePrefs {
    const val MIGRATION_VERSION = "pipelineMigrationVersion"
    const val ADVANCED_ENABLED = "pipelineAdvancedFeaturesEnabled"
    /** Play the ring animation when a rule takes the Matrix. */
    /** The intro animation a rule plays (a [RuleIntro.Style] name), by its trigger key. */
    fun ruleIntro(triggerKey: String) = "ruleIntro:$triggerKey"
    const val AMBIENT_ENABLED = "pipelineAmbientOverrideEnabled"
    const val AMBIENT_ID = "pipelineAmbientId"
    const val CONTROLLER_ID = "pipelineControllerId"
    const val CONTROLLER_ENABLED = "pipelineControllerEnabled"
    const val POCKET_PROTECTION = "pipelinePocketProtection"
    const val STARTUP = "pipelineStartingProject"
    const val STOPPED = "pipelineStopped"
    const val DIAGNOSTIC = "pipelineLastDiagnostic"
    const val LIBRARY_REVISION = "pipelineLibraryRevision"
    const val TRIGGERS = "pipelineGlobalTriggers"
}
