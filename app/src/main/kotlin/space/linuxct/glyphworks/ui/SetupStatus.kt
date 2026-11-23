package space.linuxct.glyphworks.ui

internal data class SetupStatus(
    val accessibility: Boolean,
    val alwaysOnToy: Boolean,
    /** False on the first run after install: Nothing OS has not bound the new toy yet. */
    val toyProbeArmed: Boolean,
    val notifications: Boolean,
    val microphone: Boolean,
    val location: Boolean,
    val exactAlarms: Boolean,
    val notificationAccess: Boolean = false,
    val notificationAccessNeeded: Boolean = false,
    val weatherEnabled: Boolean = false,
    val backgroundLocation: Boolean = false,
    /** What the active toys and rules actually need (all true when unknown). */
    val notificationsNeeded: Boolean = true,
    val microphoneNeeded: Boolean = true,
    val locationNeeded: Boolean = true,
    val exactAlarmsNeeded: Boolean = true,
) {
    /** Only what is really in use counts: a mic nobody needs is not "to do". */
    val needsAttention: Boolean
        get() = !accessibility ||
            toyNeedsAttention ||
            (notificationsNeeded && !notifications) ||
            (microphoneNeeded && !microphone) ||
            (locationNeeded && !location) ||
            (exactAlarmsNeeded && !exactAlarms) ||
            (notificationAccessNeeded && !notificationAccess) ||
            (weatherEnabled && !backgroundLocation)

    val toyNeedsAttention: Boolean get() = !alwaysOnToy && toyProbeArmed

    companion object {
        val COMPLETE = SetupStatus(
            accessibility = true,
            alwaysOnToy = true,
            toyProbeArmed = true,
            notifications = true,
            microphone = true,
            location = true,
            exactAlarms = true,
            notificationAccess = true,
            backgroundLocation = true,
        )
    }
}
