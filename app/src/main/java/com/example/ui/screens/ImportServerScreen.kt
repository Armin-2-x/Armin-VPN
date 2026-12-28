package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.model.ValidationResult
import com.example.core.model.VpnProtocol
import com.example.core.model.VpnServer
import com.example.ui.theme.ArminMonoStyle
import com.example.vpn.config.ServerConfigParser
import com.example.vpn.config.ServerConfigValidator
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportServerScreen(
    onSaveServer: (VpnServer, (ValidationResult) -> Unit) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var activeTab by remember { mutableIntStateOf(0) }

    // URI / File import state
    var rawUriText by remember { mutableStateOf("") }

    // Manual form state
    var selectedProtocol by remember { mutableStateOf(VpnProtocol.VLESS) }
    var name by remember { mutableStateOf("") }
    var countryCode by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("443") }
    var secret by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var cipherMethod by remember { mutableStateOf("aes-256-gcm") }
    var sni by remember { mutableStateOf("") }
    var transport by remember { mutableStateOf("tcp") }
    var pathOrService by remember { mutableStateOf("") }
    var tlsEnabled by remember { mutableStateOf(true) }

    var validationResult by remember { mutableStateOf<ValidationResult?>(null) }
    var candidateServer by remember { mutableStateOf<VpnServer?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { content ->
                rawUriText = content
                val parsed = ServerConfigParser.parse(content)
                parsed.onSuccess { srv ->
                    candidateServer = srv
                    validationResult = ServerConfigValidator.validate(srv)
                }.onFailure { err ->
                    candidateServer = null
                    validationResult = ValidationResult(false, errors = listOf(err.message ?: "Parse error"))
                }
            }
        }
    }

    fun buildAndValidateCurrent(): VpnServer? {
        if (activeTab == 0) {
            val parsed = ServerConfigParser.parse(rawUriText)
            return parsed.fold(
                onSuccess = { srv ->
                    candidateServer = srv
                    validationResult = ServerConfigValidator.validate(srv)
                    srv
                },
                onFailure = { err ->
                    candidateServer = null
                    validationResult = ValidationResult(
                        isValid = false,
                        errors = listOf(err.message ?: "Invalid configuration")
                    )
                    null
                }
            )
        } else {
            val manual = VpnServer(
                id = UUID.randomUUID().toString(),
                name = name.trim().ifBlank { "${selectedProtocol.displayName} · ${host.trim()}" },
                protocol = selectedProtocol,
                countryCode = countryCode.trim().uppercase(),
                city = city.trim(),
                host = host.trim(),
                port = portText.trim().toIntOrNull() ?: 0,
                secret = secret.trim(),
                username = username.trim(),
                cipherMethod = if (selectedProtocol == VpnProtocol.SHADOWSOCKS) cipherMethod.trim() else "",
                transport = transport.trim().ifBlank { "tcp" },
                tlsEnabled = if (selectedProtocol == VpnProtocol.TROJAN) true else tlsEnabled,
                sni = sni.trim(),
                pathOrService = pathOrService.trim()
            )
            candidateServer = manual
            validationResult = ServerConfigValidator.validate(manual)
            return manual
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TopAppBar(
            title = { Text(stringResource(R.string.import_title)) },
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.testTag("import_back_button")) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.common_back)
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SecondaryTabRow(
                selectedTabIndex = activeTab,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Tab(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0; validationResult = null },
                    text = { Text(stringResource(R.string.import_tab_uri)) }
                )
                Tab(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1; validationResult = null },
                    text = { Text(stringResource(R.string.import_tab_manual)) }
                )
            }

            if (activeTab == 0) {
                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("import_pick_file_button")
                ) {
                    Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.import_pick_file))
                }

                OutlinedTextField(
                    value = rawUriText,
                    onValueChange = { rawUriText = it; validationResult = null },
                    label = { Text(stringResource(R.string.import_uri_label)) },
                    placeholder = { Text(stringResource(R.string.import_uri_hint)) },
                    minLines = 6,
                    maxLines = 12,
                    textStyle = ArminMonoStyle.copy(fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("import_uri_input")
                )
            } else {
                Text(
                    text = stringResource(R.string.import_field_protocol),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        VpnProtocol.VLESS,
                        VpnProtocol.VMESS,
                        VpnProtocol.TROJAN,
                        VpnProtocol.SHADOWSOCKS,
                        VpnProtocol.SOCKS5
                    ).forEach { proto ->
                        FilterChip(
                            selected = selectedProtocol == proto,
                            onClick = {
                                selectedProtocol = proto
                                portText = when (proto) {
                                    VpnProtocol.SOCKS5 -> "1080"
                                    VpnProtocol.SHADOWSOCKS -> "8388"
                                    else -> "443"
                                }
                                validationResult = null
                            },
                            label = { Text(proto.displayName) }
                        )
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.import_field_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = countryCode,
                        onValueChange = { countryCode = it.take(2).uppercase() },
                        label = { Text(stringResource(R.string.import_field_country)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = city,
                        onValueChange = { city = it },
                        label = { Text(stringResource(R.string.import_field_city)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text(stringResource(R.string.import_field_host)) },
                        singleLine = true,
                        textStyle = ArminMonoStyle.copy(fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.weight(2f)
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter { ch -> ch.isDigit() }.take(5) },
                        label = { Text(stringResource(R.string.import_field_port)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        textStyle = ArminMonoStyle.copy(fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.weight(1f)
                    )
                }
                if (selectedProtocol == VpnProtocol.SOCKS5) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text(stringResource(R.string.import_field_username)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it },
                    label = { Text(stringResource(R.string.import_field_secret)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (selectedProtocol == VpnProtocol.SHADOWSOCKS) {
                    OutlinedTextField(
                        value = cipherMethod,
                        onValueChange = { cipherMethod = it },
                        label = { Text(stringResource(R.string.import_field_cipher)) },
                        singleLine = true,
                        textStyle = ArminMonoStyle.copy(fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (selectedProtocol in setOf(VpnProtocol.VLESS, VpnProtocol.VMESS, VpnProtocol.TROJAN)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.import_field_tls),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Switch(
                            checked = if (selectedProtocol == VpnProtocol.TROJAN) true else tlsEnabled,
                            enabled = selectedProtocol != VpnProtocol.TROJAN,
                            onCheckedChange = { tlsEnabled = it }
                        )
                    }
                    OutlinedTextField(
                        value = sni,
                        onValueChange = { sni = it },
                        label = { Text(stringResource(R.string.import_field_sni)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pathOrService,
                        onValueChange = { pathOrService = it },
                        label = { Text(stringResource(R.string.import_field_ws_path)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Security Storage Note
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.import_security_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Validation Feedback
            AnimatedVisibility(visible = validationResult != null) {
                validationResult?.let { result ->
                    ValidationResultCard(result = result)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { buildAndValidateCurrent() },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("import_validate_button")
                ) {
                    Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.import_validate))
                }
                Button(
                    onClick = {
                        val srv = buildAndValidateCurrent() ?: return@Button
                        if (validationResult?.isValid == true) {
                            onSaveServer(srv) { savedResult ->
                                validationResult = savedResult
                                if (savedResult.isValid) onBack()
                            }
                        }
                    },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("import_save_button")
                ) {
                    Text(stringResource(R.string.import_save))
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
fun ValidationResultCard(result: ValidationResult) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (result.isValid) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.errorContainer
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (result.isValid) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = if (result.isValid) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    },
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (result.isValid) {
                        stringResource(R.string.import_valid_banner)
                    } else {
                        stringResource(R.string.import_invalid_banner)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (result.isValid) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    }
                )
            }
            if (result.errors.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                result.errors.forEach { err ->
                    Text(
                        text = "• $err",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
            if (result.warnings.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                result.warnings.forEach { warn ->
                    Text(
                        text = "⚠ $warn",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (result.isValid) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        }
                    )
                }
            }
        }
    }
}
