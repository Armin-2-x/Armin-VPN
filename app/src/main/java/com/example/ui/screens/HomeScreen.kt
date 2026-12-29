package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.model.ConnectionState
import com.example.core.model.ServerAvailability
import com.example.core.model.VpnServer
import com.example.ui.ArminVpnUiState
import com.example.ui.theme.ArminMonoStyle
import com.example.ui.util.formatBytes
import com.example.ui.util.formatDuration
import com.example.ui.util.formatSpeed
import com.example.vpn.config.ServerConfigParser
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun HomeScreen(
    uiState: ArminVpnUiState,
    onPrimaryAction: () -> Unit,
    onOpenServers: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenSettings: () -> Unit,
    onProbeSelected: () -> Unit,
    onOpenEngines: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state = uiState.connectionState
    val isConnected = state is ConnectionState.Connected
    val isBusy = state is ConnectionState.Connecting ||
        state is ConnectionState.PreparingPermission ||
        state is ConnectionState.Reconnecting ||
        state is ConnectionState.Disconnecting
    val isWarning = state is ConnectionState.CoreUnavailable
    val isError = state is ConnectionState.Error

    val accentColor by animateColorAsState(
        targetValue = when {
            isConnected -> MaterialTheme.colorScheme.primary
            isWarning -> MaterialTheme.colorScheme.tertiary
            isError -> MaterialTheme.colorScheme.error
            isBusy -> MaterialTheme.colorScheme.secondary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(260),
        label = "consoleAccent"
    )

    val statusCode = when (state) {
        ConnectionState.Disconnected -> "STANDBY"
        ConnectionState.PreparingPermission -> "PERMISSION"
        is ConnectionState.Connecting -> "NEGOTIATING"
        is ConnectionState.Connected -> "TUN0 · ACTIVE"
        is ConnectionState.Reconnecting -> "RECOVERING"
        ConnectionState.Disconnecting -> "STOPPING"
        is ConnectionState.CoreUnavailable -> "CORE · MISSING"
        is ConnectionState.Error -> "FAULT"
    }

    val statusTitle = when (state) {
        ConnectionState.Disconnected -> stringResource(R.string.status_disconnected)
        ConnectionState.PreparingPermission -> stringResource(R.string.status_preparing)
        is ConnectionState.Connecting -> stringResource(R.string.status_connecting)
        is ConnectionState.Connected -> stringResource(R.string.status_connected)
        is ConnectionState.Reconnecting -> stringResource(R.string.status_reconnecting)
        ConnectionState.Disconnecting -> stringResource(R.string.status_disconnecting)
        is ConnectionState.CoreUnavailable -> stringResource(R.string.status_core_missing)
        is ConnectionState.Error -> stringResource(R.string.status_error)
    }

    val statusSubtitle = when (state) {
        ConnectionState.Disconnected -> if (uiState.selectedServer == null) {
            stringResource(R.string.home_subtitle_no_server)
        } else {
            stringResource(R.string.home_subtitle_disconnected)
        }
        ConnectionState.PreparingPermission -> stringResource(R.string.status_preparing)
        is ConnectionState.Connecting -> "${state.serverName} · ${state.protocol.displayName}"
        is ConnectionState.Connected -> stringResource(R.string.home_subtitle_connected)
        is ConnectionState.Reconnecting -> "${stringResource(R.string.home_subtitle_reconnecting)} (${state.reason})"
        ConnectionState.Disconnecting -> stringResource(R.string.status_disconnecting)
        is ConnectionState.CoreUnavailable -> state.message
        is ConnectionState.Error -> state.message
    }

    val securityTag = remember(uiState.selectedServer) {
        val srv = uiState.selectedServer
        when {
            srv == null -> "NO PROFILE"
            srv.realityPublicKey.isNotBlank() -> "REALITY · ${srv.protocol.displayName}"
            srv.tlsEnabled -> "TLS · ${srv.protocol.displayName}"
            else -> srv.protocol.displayName
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Minimal Editorial Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp
                            ),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(
                                    color = if (uiState.isNetworkOnline) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    },
                                    shape = RoundedCornerShape(2.dp)
                                )
                        )
                    }
                    Text(
                        text = if (uiState.isNetworkOnline) {
                            stringResource(R.string.home_network_online)
                        } else {
                            stringResource(R.string.home_network_offline)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .size(48.dp)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outline,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .testTag("home_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.home_open_settings),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Unified Hardware Control Console
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isConnected || isError || isWarning) {
                        accentColor.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outline
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Console Top Metadata Strip
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .background(accentColor, shape = RoundedCornerShape(1.5.dp))
                                )
                                Text(
                                    text = statusCode,
                                    style = ArminMonoStyle.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.8.sp
                                    ),
                                    color = accentColor
                                )
                            }
                            Text(
                                text = securityTag,
                                style = ArminMonoStyle.copy(
                                    fontSize = 11.sp,
                                    letterSpacing = 0.4.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    // Asymmetric Main Status + Precision Dial Control
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = statusTitle,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = when {
                                    isConnected -> MaterialTheme.colorScheme.primary
                                    isWarning -> MaterialTheme.colorScheme.tertiary
                                    isError -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.testTag("home_status_label")
                            )

                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = formatDuration(uiState.telemetry.durationSeconds),
                                    style = ArminMonoStyle.copy(
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 1.sp
                                    ),
                                    color = if (isConnected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                    }
                                )
                            }

                            CompositionLocalProvider(
                                LocalLayoutDirection provides if (isWarning || isError) {
                                    LayoutDirection.Ltr
                                } else {
                                    LocalLayoutDirection.current
                                }
                            ) {
                                Text(
                                    text = statusSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        PrecisionDialSwitch(
                            isConnected = isConnected,
                            isBusy = isBusy,
                            accentColor = accentColor,
                            onClick = onPrimaryAction
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    // Integrated Monospace Telemetry Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp, horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TelemetryStripCell(
                            icon = Icons.Rounded.ArrowDownward,
                            label = stringResource(R.string.home_download),
                            speed = formatSpeed(uiState.telemetry.rxBytesPerSec),
                            total = formatBytes(uiState.telemetry.totalRxBytes),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        HorizontalDivider(
                            modifier = Modifier
                                .height(36.dp)
                                .width(1.dp),
                            color = MaterialTheme.colorScheme.outline
                        )
                        TelemetryStripCell(
                            icon = Icons.Rounded.ArrowUpward,
                            label = stringResource(R.string.home_upload),
                            speed = formatSpeed(uiState.telemetry.txBytesPerSec),
                            total = formatBytes(uiState.telemetry.totalTxBytes),
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Selected Server Block or Empty Import Slot
            if (uiState.selectedServer != null) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    EndpointSlotCard(
                        server = uiState.selectedServer,
                        onClick = onOpenServers
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onProbeSelected,
                            enabled = !uiState.isProbing,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("home_probe_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        ) {
                            if (uiState.isProbing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.NetworkCheck,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.home_probe_handshake),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = onOpenServers,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("home_change_server_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.home_select_server),
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenImport)
                        .testTag("home_add_server_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(10.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.home_add_server_cta),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = "VLESS · VMess · Trojan · SS · OpenVPN · SOCKS5",
                                    style = ArminMonoStyle.copy(fontSize = 11.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Live Reachability Probe Feedback
            AnimatedVisibility(visible = uiState.lastProbeMessage != null) {
                uiState.lastProbeMessage?.let { probe ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (probe.reachable) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
                        border = BorderStroke(
                            1.dp,
                            if (probe.reachable) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                            } else {
                                MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (probe.reachable) Icons.Rounded.NetworkCheck else Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = if (probe.reachable) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = probe.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (probe.reachable) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                }
                            )
                        }
                    }
                }
            }

            // Honest Core Warning — only visible if the selected protocol lacks an embedded core or triggered CoreUnavailable
            val selectedMissingCore = uiState.selectedServer?.let { srv ->
                uiState.engineStatuses.firstOrNull { it.protocolGroup == srv.protocol.group }?.nativeCoreBundled == false
            } == true
            AnimatedVisibility(visible = isWarning || selectedMissingCore) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isWarning) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isWarning) {
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.outline
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isWarning) Icons.Rounded.WarningAmber else Icons.Outlined.Info,
                                contentDescription = null,
                                tint = if (isWarning) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.home_core_notice_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isWarning) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        CompositionLocalProvider(
                            LocalLayoutDirection provides if (isWarning) LayoutDirection.Ltr else LocalLayoutDirection.current
                        ) {
                            Text(
                                text = if (state is ConnectionState.CoreUnavailable) {
                                    "${state.message}\n${state.requiredArtifact}"
                                } else {
                                    stringResource(R.string.home_core_notice_body)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isWarning) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        TextButton(
                            onClick = onOpenEngines,
                            modifier = Modifier
                                .align(Alignment.End)
                                .testTag("home_open_engines_button")
                        ) {
                            Text(text = stringResource(R.string.settings_engines))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PrecisionDialSwitch(
    isConnected: Boolean,
    isBusy: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "dialSweep")
    val sweepIndex by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 36f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweepTick"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isConnected) 1.03f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "dialScale"
    )
    val mutedTick = MaterialTheme.colorScheme.outline

    val label = if (isConnected) {
        stringResource(R.string.home_disconnect_button)
    } else {
        stringResource(R.string.home_connect_button)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(122.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val tickCount = 36
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerRadius = size.minDimension / 2f - 2.dp.toPx()
            val innerBase = outerRadius - 7.dp.toPx()

            for (i in 0 until tickCount) {
                val angleRad = ((i * (360f / tickCount)) - 90f) * (PI / 180.0)
                val isMajor = i % 3 == 0
                val innerRadius = if (isMajor) innerBase - 3.dp.toPx() else innerBase

                val tickColor = when {
                    isConnected -> accentColor.copy(alpha = if (isMajor) 0.95f else 0.55f)
                    isBusy -> {
                        val dist = ((i - sweepIndex.toInt()) % tickCount + tickCount) % tickCount
                        if (dist < 6) accentColor.copy(alpha = 1f - dist * 0.14f) else mutedTick
                    }
                    else -> if (isMajor) mutedTick else mutedTick.copy(alpha = 0.5f)
                }

                val start = Offset(
                    x = center.x + (cos(angleRad) * innerRadius).toFloat(),
                    y = center.y + (sin(angleRad) * innerRadius).toFloat()
                )
                val end = Offset(
                    x = center.x + (cos(angleRad) * outerRadius).toFloat(),
                    y = center.y + (sin(angleRad) * outerRadius).toFloat()
                )
                drawLine(
                    color = tickColor,
                    start = start,
                    end = end,
                    strokeWidth = if (isMajor) 2.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = if (isConnected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            border = BorderStroke(
                width = 1.5.dp,
                color = if (isConnected) MaterialTheme.colorScheme.primary else accentColor.copy(alpha = 0.65f)
            ),
            modifier = Modifier
                .size(84.dp)
                .scale(pressScale)
                .clip(RoundedCornerShape(24.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = androidx.compose.material3.ripple(bounded = true),
                    onClick = onClick
                )
                .testTag("home_connect_button")
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        color = accentColor,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(26.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = label,
                        tint = if (isConnected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isConnected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun EndpointSlotCard(
    server: VpnServer,
    onClick: () -> Unit
) {
    val availabilityColor = when (server.availability) {
        ServerAvailability.ONLINE -> MaterialTheme.colorScheme.primary
        ServerAvailability.OFFLINE -> MaterialTheme.colorScheme.error
        ServerAvailability.UNKNOWN -> MaterialTheme.colorScheme.outline
    }
    val code = remember(server.countryCode, server.name) {
        server.countryCode
            .ifBlank { ServerConfigParser.extractCountryCode(server.name) }
            .ifBlank { "--" }
            .uppercase()
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("home_selected_server_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(40.dp)
                    .background(availabilityColor, shape = RoundedCornerShape(2.dp))
            )
            Spacer(modifier = Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = code,
                    style = ArminMonoStyle.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = server.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = "${server.protocol.displayName} · ${server.host}:${server.port}",
                        style = ArminMonoStyle.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                val (badgeColor, badgeText) = when {
                    server.availability == ServerAvailability.ONLINE && server.latencyMs != null ->
                        MaterialTheme.colorScheme.primary to stringResource(R.string.servers_latency_ms, server.latencyMs)
                    server.availability == ServerAvailability.OFFLINE ->
                        MaterialTheme.colorScheme.error to stringResource(R.string.servers_offline)
                    else ->
                        MaterialTheme.colorScheme.onSurfaceVariant to stringResource(R.string.servers_latency_untested)
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = badgeText,
                        style = ArminMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = badgeColor
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun TelemetryStripCell(
    icon: ImageVector,
    label: String,
    speed: String,
    total: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = speed,
                    style = ArminMonoStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = total,
                    style = ArminMonoStyle.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}
