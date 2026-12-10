package moe.shizuku.manager.ui.screen

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeveloperMode
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import moe.shizuku.manager.R
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.start.hasPermission
import moe.shizuku.manager.start.hasWriteSecureSettings
import moe.shizuku.manager.start.isPermissionPermanentlyDenied
import moe.shizuku.manager.start.localNetworkPermission
import moe.shizuku.manager.start.openAppSettings
import moe.shizuku.manager.ui.component.DetailTopBar
import moe.shizuku.manager.ui.component.PillButton
import moe.shizuku.manager.ui.component.PillButtonQuiet
import moe.shizuku.manager.ui.component.ScrollToTopButton
import moe.shizuku.manager.ui.component.SegmentedCard
import moe.shizuku.manager.utils.DebugSwitchState
import moe.shizuku.manager.utils.EnvironmentUtils
import moe.shizuku.manager.utils.SettingsHelper
import moe.shizuku.manager.utils.SettingsPage
import moe.shizuku.manager.utils.ShizukuStateMachine
import rikka.compatibility.DeviceCompatibility

internal enum class HealthStatus {
    OK,
    NEEDS_ATTENTION,
    UNKNOWN,
}

internal fun healthStatusForSwitch(
    state: DebugSwitchState,
    required: Boolean,
    intentionallyOff: Boolean = false,
): HealthStatus =
    when (state) {
        DebugSwitchState.ON -> HealthStatus.OK
        DebugSwitchState.UNKNOWN -> HealthStatus.UNKNOWN
        DebugSwitchState.OFF ->
            if (intentionallyOff || !required) HealthStatus.OK else HealthStatus.NEEDS_ATTENTION
    }

private data class HealthSnapshot(
    val running: Boolean,
    val method: ShizukuSettings.StartMethod,
    val developerOptions: DebugSwitchState,
    val developerOptionsIntentionallyOff: Boolean,
    val usbDebugging: DebugSwitchState,
    val wirelessDebugging: DebugSwitchState,
    val writeSecureSettings: Boolean,
    val batteryUnrestricted: Boolean,
    val backgroundRestricted: Boolean,
    val notificationsAllowed: Boolean,
    val exactAlarmsAllowed: Boolean?,
    val localNetworkPermission: String?,
    val localNetworkGranted: Boolean,
    val miui: Boolean,
)

private data class HealthItem(
    val icon: ImageVector,
    @param:StringRes val title: Int,
    @param:StringRes val summary: Int,
    val status: HealthStatus,
    @param:StringRes val actionLabel: Int? = null,
    val onAction: (() -> Unit)? = null,
)

private fun readHealthSnapshot(context: Context): HealthSnapshot {
    val localPermission = localNetworkPermission()
    val notificationManager = context.getSystemService(NotificationManager::class.java)
    return HealthSnapshot(
        running = ShizukuStateMachine.isRunning(),
        method = ShizukuSettings.getStartMethod(),
        developerOptions = EnvironmentUtils.developerOptionsState(),
        developerOptionsIntentionallyOff = ShizukuSettings.getAdbWithoutDeveloperOptions(),
        usbDebugging = EnvironmentUtils.usbDebuggingState(),
        wirelessDebugging = EnvironmentUtils.wirelessDebuggingState(),
        writeSecureSettings = context.hasWriteSecureSettings(),
        batteryUnrestricted = SettingsHelper.isIgnoringBatteryOptimizations(context),
        backgroundRestricted =
            context.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted == true,
        notificationsAllowed =
            context.notificationsAllowed() && notificationManager?.areNotificationsEnabled() != false,
        exactAlarmsAllowed =
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                null
            } else {
                context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms()
            },
        localNetworkPermission = localPermission,
        localNetworkGranted = localPermission == null || context.hasPermission(localPermission),
        miui = runCatching { DeviceCompatibility.isMiui() }.getOrDefault(false),
    )
}

/**
 * One place to see whether this phone is set up for kirizuku to start and recover. Only states Android exposes are
 * reported as fact; vendor-only switches are shown as unknown with the page where they can be checked by hand.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthCheckScreen(onBack: () -> Unit, onOpenPermissions: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    var stuckPermissions by remember { mutableStateOf(emptySet<String>()) }
    var askedPermission by remember { mutableStateOf<String?>(null) }

    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val asked = askedPermission
            askedPermission = null
            if (!granted && asked != null && context.isPermissionPermanentlyDenied(asked)) {
                stuckPermissions = stuckPermissions + asked
                context.openAppSettings()
            }
            refresh++
        }

    fun askFor(permission: String) {
        if (permission in stuckPermissions) {
            context.openAppSettings()
        } else {
            askedPermission = permission
            permissionLauncher.launch(permission)
        }
    }

    DisposableEffect(Unit) {
        val listener: (ShizukuStateMachine.State) -> Unit = { refresh++ }
        ShizukuStateMachine.addListener(listener)
        onDispose { ShizukuStateMachine.removeListener(listener) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        ShizukuStateMachine.update()
        refresh++
    }

    val snapshot = remember(refresh) { readHealthSnapshot(context) }
    val items =
        healthItems(
            context = context,
            snapshot = snapshot,
            onOpenPermissions = onOpenPermissions,
            onAskPermission = ::askFor,
            onRefresh = { refresh++ },
        )

    Column(modifier = Modifier.fillMaxSize()) {
        DetailTopBar(stringResource(R.string.settings_health_check), onBack)

        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val listState = rememberLazyListState()
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                item { HealthSummary(items = items, onRefresh = { refresh++ }) }
                items(items, key = { it.title }) { item -> HealthRow(item) }
            }

            ScrollToTopButton(
                listState = listState,
                bottomPadding = 16.dp,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

@Composable
private fun HealthSummary(items: List<HealthItem>, onRefresh: () -> Unit) {
    SegmentedCard {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.MonitorHeart,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text =
                        stringResource(
                            R.string.health_check_summary_counts,
                            items.count { it.status == HealthStatus.OK },
                            items.count { it.status == HealthStatus.NEEDS_ATTENTION },
                            items.count { it.status == HealthStatus.UNKNOWN },
                        ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = stringResource(R.string.health_check_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PillButtonQuiet(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.health_check_refresh))
            }
        }
    }
}

@Composable
private fun HealthRow(item: HealthItem) {
    SegmentedCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier =
                        Modifier.size(40.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = stringResource(item.title),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                HealthStatusPill(item.status)
            }
            Text(
                text = stringResource(item.summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (item.actionLabel != null && item.onAction != null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    PillButton(onClick = item.onAction) { Text(stringResource(item.actionLabel)) }
                }
            }
        }
    }
}

@Composable
private fun HealthStatusPill(status: HealthStatus) {
    val (label, container, content) =
        when (status) {
            HealthStatus.OK ->
                Triple(
                    R.string.health_check_status_ok,
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.onPrimaryContainer,
                )
            HealthStatus.NEEDS_ATTENTION ->
                Triple(
                    R.string.health_check_status_needs_attention,
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.onErrorContainer,
                )
            HealthStatus.UNKNOWN ->
                Triple(
                    R.string.health_check_status_unknown,
                    MaterialTheme.colorScheme.surfaceContainerHighest,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                )
        }
    Surface(shape = CircleShape, color = container, contentColor = content) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector =
                    if (status == HealthStatus.OK) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(text = stringResource(label), style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun healthItems(
    context: Context,
    snapshot: HealthSnapshot,
    onOpenPermissions: () -> Unit,
    onAskPermission: (String) -> Unit,
    onRefresh: () -> Unit,
): List<HealthItem> {
    val wirelessRequired = snapshot.method != ShizukuSettings.StartMethod.USB
    val usbRequired = snapshot.method == ShizukuSettings.StartMethod.USB
    val items = mutableListOf<HealthItem>()

    items +=
        HealthItem(
            icon = Icons.Outlined.PowerSettingsNew,
            title = R.string.service,
            summary =
                if (snapshot.running) R.string.health_check_service_running
                else R.string.health_check_service_stopped,
            status = if (snapshot.running) HealthStatus.OK else HealthStatus.NEEDS_ATTENTION,
        )

    items +=
        HealthItem(
            icon = Icons.Outlined.DeveloperMode,
            title = R.string.developer_options,
            summary =
                when {
                    snapshot.developerOptions == DebugSwitchState.ON -> R.string.health_check_developer_on
                    snapshot.developerOptions == DebugSwitchState.UNKNOWN -> R.string.health_check_switch_unknown
                    snapshot.developerOptionsIntentionallyOff ->
                        R.string.health_check_developer_intentionally_off
                    else -> R.string.health_check_developer_off
                },
            status =
                healthStatusForSwitch(
                    snapshot.developerOptions,
                    required = true,
                    intentionallyOff = snapshot.developerOptionsIntentionallyOff,
                ),
            actionLabel = R.string.health_check_open_developer_options,
            onAction = { SettingsPage.Developer.HighlightWirelessDebugging.launch(context) },
        )

    items +=
        HealthItem(
            icon = Icons.Outlined.Wifi,
            title = R.string.wireless_debugging,
            summary =
                when {
                    snapshot.wirelessDebugging == DebugSwitchState.ON -> R.string.health_check_wireless_on
                    snapshot.wirelessDebugging == DebugSwitchState.UNKNOWN ->
                        R.string.health_check_switch_unknown
                    wirelessRequired -> R.string.health_check_wireless_off_required
                    else -> R.string.health_check_wireless_off_not_required
                },
            status = healthStatusForSwitch(snapshot.wirelessDebugging, wirelessRequired),
            actionLabel = R.string.health_check_open_developer_options,
            onAction = { SettingsHelper.launchOrHighlightWirelessDebugging(context) },
        )

    items +=
        HealthItem(
            icon = Icons.Outlined.Usb,
            title = R.string.usb_debugging,
            summary =
                when {
                    snapshot.usbDebugging == DebugSwitchState.ON -> R.string.health_check_usb_on
                    snapshot.usbDebugging == DebugSwitchState.UNKNOWN -> R.string.health_check_switch_unknown
                    usbRequired -> R.string.health_check_usb_off_required
                    else -> R.string.health_check_usb_off_not_required
                },
            status = healthStatusForSwitch(snapshot.usbDebugging, usbRequired),
            actionLabel = R.string.health_check_open_developer_options,
            onAction = { SettingsPage.Developer.HighlightWirelessDebugging.launch(context) },
        )

    items +=
        HealthItem(
            icon = Icons.Outlined.AdminPanelSettings,
            title = R.string.diagnostics_write_secure,
            summary =
                if (snapshot.writeSecureSettings) R.string.health_check_write_secure_granted
                else R.string.health_check_write_secure_missing,
            status = if (snapshot.writeSecureSettings) HealthStatus.OK else HealthStatus.NEEDS_ATTENTION,
            actionLabel = R.string.health_check_open_permissions,
            onAction = onOpenPermissions,
        )

    items +=
        HealthItem(
            icon = Icons.Rounded.BatterySaver,
            title = R.string.battery_optimization,
            summary =
                if (snapshot.batteryUnrestricted) R.string.health_check_battery_unrestricted
                else R.string.health_check_battery_optimized,
            status = if (snapshot.batteryUnrestricted) HealthStatus.OK else HealthStatus.NEEDS_ATTENTION,
            actionLabel = R.string.snackbar_action_fix,
            onAction = {
                SettingsHelper.requestIgnoreBatteryOptimizationsPrivileged(context) { onRefresh() }
            },
        )

    items +=
        HealthItem(
            icon = Icons.Outlined.Visibility,
            title = R.string.health_check_background_title,
            summary =
                if (snapshot.backgroundRestricted) R.string.health_check_background_restricted
                else R.string.health_check_background_unrestricted,
            status = if (snapshot.backgroundRestricted) HealthStatus.NEEDS_ATTENTION else HealthStatus.OK,
            actionLabel = R.string.app_info,
            onAction = { context.openAppSettings() },
        )

    items +=
        HealthItem(
            icon = Icons.Outlined.RocketLaunch,
            title = R.string.health_check_autostart_title,
            summary = R.string.health_check_autostart_summary,
            status = HealthStatus.UNKNOWN,
            actionLabel = R.string.app_info,
            onAction = { context.openAppSettings() },
        )

    if (snapshot.miui) {
        items +=
            HealthItem(
                icon = Icons.Outlined.WifiTethering,
                title = R.string.health_check_mobile_data_title,
                summary = R.string.health_check_mobile_data_summary,
                status = HealthStatus.UNKNOWN,
                actionLabel = R.string.app_info,
                onAction = { context.openAppSettings() },
            )
    }

    items +=
        HealthItem(
            icon = Icons.Outlined.Notifications,
            title = R.string.permissions_notifications,
            summary =
                if (snapshot.notificationsAllowed) R.string.health_check_notifications_allowed
                else R.string.health_check_notifications_blocked,
            status = if (snapshot.notificationsAllowed) HealthStatus.OK else HealthStatus.NEEDS_ATTENTION,
            actionLabel = R.string.settings,
            onAction = {
                if (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !context.hasPermission(NOTIFICATIONS_PERMISSION)
                ) {
                    onAskPermission(NOTIFICATIONS_PERMISSION)
                } else {
                    SettingsPage.Notifications.NotificationSettings.launch(context)
                }
            },
        )

    items +=
        HealthItem(
            icon = Icons.Outlined.History,
            title = R.string.health_check_exact_alarm_title,
            summary =
                when (snapshot.exactAlarmsAllowed) {
                    true -> R.string.health_check_exact_alarm_allowed
                    false -> R.string.health_check_exact_alarm_missing
                    null -> R.string.health_check_exact_alarm_not_required
                },
            status =
                if (snapshot.exactAlarmsAllowed == false) HealthStatus.NEEDS_ATTENTION else HealthStatus.OK,
            actionLabel = R.string.settings,
            onAction = { openExactAlarmSettings(context) },
        )

    val localPermission = snapshot.localNetworkPermission
    if (localPermission != null) {
        items +=
            HealthItem(
                icon = Icons.Outlined.Wifi,
                title = R.string.diagnostics_local_network,
                summary =
                    if (snapshot.localNetworkGranted) R.string.health_check_permission_granted
                    else R.string.health_check_permission_missing,
                status = if (snapshot.localNetworkGranted) HealthStatus.OK else HealthStatus.NEEDS_ATTENTION,
                actionLabel = R.string.allow,
                onAction = { onAskPermission(localPermission) },
            )
    }

    return items
}

private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val _ =
        runCatching {
            context.startActivity(
                Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.fromParts("package", context.packageName, null),
                    )
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
}
