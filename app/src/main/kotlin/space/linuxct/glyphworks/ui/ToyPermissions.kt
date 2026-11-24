package space.linuxct.glyphworks.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.WeatherPrefs
import space.linuxct.glyphworks.notifications.NotificationAccess
import space.linuxct.glyphworks.pipeline.simple.SimpleRule
import space.linuxct.glyphworks.pipeline.simple.SimpleTrigger
import space.linuxct.glyphworks.ui.theme.dialogSurface

/** What a toy needs from Android before it can show anything useful. */
internal enum class ToyNeed(val body: Int) {
    MICROPHONE(R.string.v7_perm_mic),
    LOCATION(R.string.v7_perm_location),
    WEATHER(R.string.v7_perm_weather),
    NOTIFICATION_ACCESS(R.string.v7_perm_notification_access),
    POST_NOTIFICATIONS(R.string.v7_perm_post_notifications),
}

internal fun toyNeed(id: String): ToyNeed? = when (id) {
    "visualizer" -> ToyNeed.MICROPHONE
    "compass", "solar" -> ToyNeed.LOCATION
    "weather" -> ToyNeed.WEATHER
    "notifications" -> ToyNeed.NOTIFICATION_ACCESS
    "timer" -> ToyNeed.POST_NOTIFICATIONS
    else -> null
}

private fun Context.has(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

internal fun ToyNeed.isMet(context: Context): Boolean = when (this) {
    ToyNeed.MICROPHONE -> context.has(Manifest.permission.RECORD_AUDIO)
    ToyNeed.LOCATION -> context.has(Manifest.permission.ACCESS_COARSE_LOCATION)
    ToyNeed.WEATHER -> context.has(Manifest.permission.ACCESS_COARSE_LOCATION) && Core.prefs.getBoolean(WeatherPrefs.ENABLED, false)
    ToyNeed.NOTIFICATION_ACCESS -> NotificationAccess.isGranted(context)
    ToyNeed.POST_NOTIFICATIONS -> context.has(Manifest.permission.POST_NOTIFICATIONS)
}

/** What a rule needs: its trigger's (music and notifications read the notification list), then its toy's. */
internal fun ruleNeeds(rule: SimpleRule): List<ToyNeed> = listOfNotNull(
    ToyNeed.NOTIFICATION_ACCESS.takeIf { rule.trigger in NOTIFICATION_TRIGGERS || SimpleTrigger.MUSIC in rule.requiredStates },
    toyNeed(rule.show),
).distinct()

private val NOTIFICATION_TRIGGERS = setOf(SimpleTrigger.MUSIC, SimpleTrigger.NOTIFICATION_ANY, SimpleTrigger.NOTIFICATION_APP)

/**
 * Returns a function to call when a toy is switched on: if the toy needs a permission the app
 * doesn't have yet, it asks for it right there. The toy stays on either way.
 */
@Composable
internal fun rememberToyPermissionPrompt(onChanged: () -> Unit = {}): (String) -> Unit {
    val ask = rememberNeedsPrompt(onChanged)
    return { id -> ask(listOfNotNull(toyNeed(id))) }
}

/** Same, for a rule being switched on or saved: asks, one after the other, for what is missing. */
@Composable
internal fun rememberRulePermissionPrompt(onChanged: () -> Unit = {}): (SimpleRule) -> Unit {
    val ask = rememberNeedsPrompt(onChanged)
    return { rule -> ask(ruleNeeds(rule)) }
}

@Composable
private fun rememberNeedsPrompt(onChanged: () -> Unit): (List<ToyNeed>) -> Unit {
    val context = LocalContext.current
    var queue by remember { mutableStateOf<List<ToyNeed>>(emptyList()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onChanged() }

    queue.firstOrNull()?.let { need ->
        AlertDialog(
            containerColor = dialogSurface(),
            onDismissRequest = { queue = queue.drop(1) },
            title = { Text(stringResource(R.string.v7_perm_title)) },
            text = { Text(stringResource(need.body)) },
            confirmButton = {
                TextButton(onClick = {
                    queue = queue.drop(1)
                    when (need) {
                        ToyNeed.MICROPHONE -> launcher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                        ToyNeed.LOCATION -> launcher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION))
                        ToyNeed.WEATHER -> {
                            Core.prefs.putBoolean(WeatherPrefs.ENABLED, true)
                            if (!context.has(Manifest.permission.ACCESS_COARSE_LOCATION)) launcher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION))
                            onChanged()
                        }
                        ToyNeed.NOTIFICATION_ACCESS -> runCatching { context.startActivity(NotificationAccess.settingsIntent(context)) }
                        ToyNeed.POST_NOTIFICATIONS -> launcher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                    }
                }) { Text(stringResource(R.string.v7_perm_allow)) }
            },
            dismissButton = { TextButton(onClick = { queue = queue.drop(1) }) { Text(stringResource(R.string.v7_perm_later)) } },
        )
    }
    return { needs -> queue = (queue + needs.filterNot { it.isMet(context) }).distinct() }
}
