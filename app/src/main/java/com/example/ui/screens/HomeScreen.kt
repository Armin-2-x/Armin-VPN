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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
            else -> MaterialTheme.colorScheme.outline
        },
        animationSpec = tween(320),
        label = "accentColor"
    )

    val ringGlowColor = when {
        isConnected -> MaterialTheme.colorScheme.primary
        isBusy -> MaterialTheme.colorScheme.secondary
        isWarning -> MaterialTheme.colorScheme.tertiary
        isError -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        ringGlowColor.copy(alpha = if (isConnected || isBusy) 0.10f else 0.03f),
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.background
                    )
                )
            ),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Brand Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = stringResource(R.string.app_name),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.common_brand_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(50.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (uiState.isNetworkOnline) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                                contentDescription = null,
                                tint = if (uiState.isNetworkOnline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (uiState.isNetworkOnline) {
                                    stringResource(R.string.home_network_online)
                                } else {
                                    stringResource(R.string.home_network_offline)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("home_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.home_open_settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Central Power Ring & Button
            PowerOrbButton(
                isConnected = isConnected,
                isBusy = isBusy,
                accentColor = accentColor,
                ringColor = ringGlowColor,
                onClick = onPrimaryAction
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Status Headline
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

            Text(
                text = statusTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = when {
                    isConnected -> MaterialTheme.colorScheme.primary
                    isWarning -> MaterialTheme.colorScheme.tertiary
                    isError -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onBackground
                },
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("home_status_label")
            )
            Spacer(modifier = Modifier.height(6.dp))
            CompositionLocalProvider(
                LocalLayoutDirection provides if (isWarning || isError) LayoutDirection.Ltr else LocalLayoutDirection.current
            ) {
                Text(
                    text = statusSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Real Telemetry Row (Duration / Upload / Download)
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp, horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TelemetryCell(
                        icon = Icons.Rounded.Timer,
                        label = stringResource(R.string.home_duration),
                        value = formatDuration(uiState.telemetry.durationSeconds),
                        subValue = if (isConnected) "TUN" else "--",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryDivider()
                    TelemetryCell(
                        icon = Icons.Rounded.ArrowUpward,
                        label = stringResource(R.string.home_upload),
                        value = formatSpeed(uiState.telemetry.txBytesPerSec),
                        subValue = formatBytes(uiState.telemetry.totalTxBytes),
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryDivider()
                    TelemetryCell(
                        icon = Icons.Rounded.ArrowDownward,
                        label = stringResource(R.string.home_download),
                        value = formatSpeed(uiState.telemetry.rxBytesPerSec),
                        subValue = formatBytes(uiState.telemetry.totalRxBytes),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Selected Server Card or Add CTA
            if (uiState.selectedServer != null) {
                SelectedServerCard(
                    server = uiState.selectedServer,
                    onClick = onOpenServers
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = onProbeSelected,
                        enabled = !uiState.isProbing,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("home_probe_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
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
                    FilledTonalButton(
                        onClick = onOpenServers,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("home_change_server_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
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
            } else {
                Surface(
                    shape = MaterialTheme.shapes.large,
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
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.home_add_server_cta),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "VLESS · VMess · Trojan · SS · OpenVPN · SOCKS5",
                                style = ArminMonoStyle.copy(fontSize = 11.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Live Probe Result Feedback
            AnimatedVisibility(visible = uiState.lastProbeMessage != null) {
                uiState.lastProbeMessage?.let { probe ->
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (probe.reachable) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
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
                                style = MaterialTheme.typography.bodyMedium,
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

            Spacer(modifier = Modifier.height(14.dp))

            // Show core notice only if the selected server's protocol lacks an embedded core or triggered CoreUnavailable
            val selectedMissingCore = uiState.selectedServer?.let { srv ->
                uiState.engineStatuses.firstOrNull { it.protocolGroup == srv.protocol.group }?.nativeCoreBundled == false
            } == true
            AnimatedVisibility(visible = isWarning || selectedMissingCore) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = if (isWarning) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isWarning) {
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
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
                        Text(
                            text = if (state is ConnectionState.CoreUnavailable) {
                                "${state.message}\n${state.requiredArtifact}"
                            } else {
                                stringResource(R.string.home_core_notice_body)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isWarning) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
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

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PowerOrbButton(
    isConnected: Boolean,
    isBusy: Boolean,
    accentColor: Color,
    ringColor: Color,
    onClick: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "orbPulse")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )
    val scale by animateFloatAsState(
        targetValue = if (isConnected) 1.02f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "buttonScale"
    )

    val buttonContentLabel = if (isConnected) {
        stringResource(R.string.home_disconnect_button)
    } else {
        stringResource(R.string.home_connect_button)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(216.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension / 2f
            val animatedRadius = if (isBusy) baseRadius * 0.92f * pulse else baseRadius * 0.94f

            drawCircle(
                color = ringColor.copy(alpha = if (isConnected || isBusy) 0.14f else 0.05f),
                radius = animatedRadius,
                center = center
            )
            drawCircle(
                color = ringColor.copy(alpha = if (isConnected || isBusy) 0.35f else 0.18f),
                radius = baseRadius * 0.80f,
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )
            drawCircle(
                color = ringColor.copy(alpha = 0.12f),
                radius = baseRadius * 0.96f,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )
        }

        Surface(
            shape = CircleShape,
            color = if (isConnected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
            border = BorderStroke(
                width = 2.dp,
                color = accentColor
            ),
            shadowElevation = if (isConnected) 10.dp else 4.dp,
            modifier = Modifier
                .size(144.dp)
                .scale(scale)
                .clip(CircleShape)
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
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(40.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = buttonContentLabel,
                        tint = if (isConnected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.size(44.dp)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = buttonContentLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isConnected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@Composable
private fun SelectedServerCard(
    server: VpnServer,
    onClick: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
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
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    val code = remember(server.countryCode, server.name) {
                        server.countryCode.ifBlank { ServerConfigParser.extractCountryCode(server.name) }.ifBlank { "--" }
                    }
                    Text(
                        text = code.uppercase(),
                        style = ArminMonoStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.home_selected_server),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = server.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = server.protocol.displayName,
                            style = ArminMonoStyle.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = "${server.host}:${server.port}",
                            style = ArminMonoStyle.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
                Text(
                    text = badgeText,
                    style = ArminMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    color = badgeColor
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun TelemetryCell(
    icon: ImageVector,
    label: String,
    value: String,
    subValue: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = value,
                    style = ArminMonoStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = subValue,
                    style = ArminMonoStyle.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun TelemetryDivider() {
    HorizontalDivider(
        modifier = Modifier
            .height(40.dp)
            .width(1.dp),
        color = MaterialTheme.colorScheme.outline
    )
}
