@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package xyz.forcequit.rdiocast.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import xyz.forcequit.rdiocast.BackgroundPermissions
import xyz.forcequit.rdiocast.audio.TapTone
import xyz.forcequit.rdiocast.ui.LocalTapSounds
import xyz.forcequit.rdiocast.ui.theme.RdioPalette

private const val TAG = "Permissions"

/** The two things a person can refuse. Everything else is granted on install. */
data class PermissionStatus(val notifications: Boolean, val background: Boolean) {
    val allAllowed get() = notifications && background
}

private fun readPermissionStatus(context: Context) = PermissionStatus(
    notifications = NotificationManagerCompat.from(context).areNotificationsEnabled(),
    background = BackgroundPermissions.canRunInBackground(context),
)

/**
 * Android sends no event when a permission changes, but its prompts and settings
 * pages all pause the app, so reading again on resume catches every change.
 */
@Composable
fun rememberPermissionStatus(): PermissionStatus {
    val context = LocalContext.current
    var status by remember { mutableStateOf(readPermissionStatus(context)) }
    LifecycleResumeEffect(context) {
        status = readPermissionStatus(context)
        onPauseOrDispose { }
    }
    return status
}

/** Opens the permissions window. Has a yellow dot when something is off. */
@Composable
fun PermissionsButton(allAllowed: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val sounds = LocalTapSounds.current
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(RdioPalette.Surface, shape)
            .border(1.dp, if (allAllowed) RdioPalette.BorderSubtle else RdioPalette.Yellow.copy(alpha = 0.55f), shape)
            .semantics { if (!allAllowed) stateDescription = "Something is not allowed" }
            .clickable(role = Role.Button) {
                sounds?.play(TapTone.Up)
                onClick()
            }
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (!allAllowed) Box(Modifier.size(7.dp).background(RdioPalette.Yellow, CircleShape))
        Text(
            "PERMISSIONS",
            color = RdioPalette.TextMain,
            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
        )
    }
}

@Composable
fun PermissionsSheet(status: PermissionStatus, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val askForNotifications = rememberNotificationRequest()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RdioPalette.BgElevated,
        contentColor = RdioPalette.TextMain,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        ) {
            Text(
                "Permissions",
                modifier = Modifier.semantics { heading() },
                style = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = RdioPalette.TextMain),
            )
            Spacer(Modifier.height(4.dp))
            Text("Rdiocast works without these, but some features won't.", style = BodyStyle)
            Spacer(Modifier.height(14.dp))
            PermissionCard(
                name = "Notifications",
                reason = "Shows the current call with playback controls in your notifications and on the lock screen.",
                allowed = status.notifications,
                onAllow = askForNotifications,
            )
            Spacer(Modifier.height(12.dp))
            PermissionCard(
                name = "Run in background",
                reason = "Keeps the live feed connected with the screen off or while you use another app.",
                allowed = status.background,
                onAllow = {
                    if (!BackgroundPermissions.requestBatteryOptimizationExemption(context)) openAppSettings(context)
                },
            )
            Spacer(Modifier.height(6.dp))
            TextButton(
                onClick = { openAppSettings(context) },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text("Open Android app settings", color = RdioPalette.Accent)
            }
        }
    }
}

private val BodyStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, color = RdioPalette.TextMuted)

@Composable
private fun PermissionCard(name: String, reason: String, allowed: Boolean, onAllow: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .background(RdioPalette.Surface, shape)
            .border(1.dp, if (allowed) RdioPalette.BorderSubtle else RdioPalette.Yellow.copy(alpha = 0.45f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                name,
                modifier = Modifier.weight(1f),
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = RdioPalette.TextMain),
            )
            Spacer(Modifier.size(8.dp))
            if (allowed) StatusPill("ALLOWED", RdioPalette.Green) else StatusPill("NOT ALLOWED", RdioPalette.Yellow)
        }
        Spacer(Modifier.height(4.dp))
        Text(reason, style = BodyStyle)
        if (!allowed) {
            Spacer(Modifier.height(10.dp))
            ConsoleButton(
                label = "ALLOW",
                onClick = onAllow,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Allow $name" },
                tone = TapTone.Up,
                accent = true,
                minHeight = 44.dp,
            )
        }
    }
}

@Composable
private fun StatusPill(label: String, color: Color) {
    val shape = RoundedCornerShape(999.dp)
    Text(
        label,
        modifier = Modifier
            .background(color.copy(alpha = 0.15f), shape)
            .border(1.dp, color.copy(alpha = 0.5f), shape)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp, color = color),
    )
}

/**
 * Shows Android's notification prompt, or the app's notification settings where
 * there is no prompt to show: before Android 13, and once a person has denied it
 * for good.
 */
@Composable
private fun rememberNotificationRequest(): () -> Unit {
    val context = LocalContext.current
    // Android never says "denied for good". It answers no without a prompt, and
    // wants no explanation shown either before or after.
    var couldExplain by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val blocked = !granted && !couldExplain && !canExplainNotifications(context)
        val offInSettings = granted && !NotificationManagerCompat.from(context).areNotificationsEnabled()
        if (blocked || offInSettings) openNotificationSettings(context)
    }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            couldExplain = canExplainNotifications(context)
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openNotificationSettings(context)
        }
    }
}

private fun canExplainNotifications(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
    val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>()
        .firstOrNull() ?: return false
    return ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    if (!open(context, intent)) openAppSettings(context)
}

private fun openAppSettings(context: Context) {
    open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
}

private fun open(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (t: Throwable) {
    Log.w(TAG, "could not open ${intent.action}: ${t.message}")
    false
}
