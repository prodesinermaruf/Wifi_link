package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.model.AccountRole
import com.example.core.model.AuthenticatedUser
import com.example.core.model.ThemePreference
import com.example.ui.components.StatusBadge
import com.example.ui.theme.LocalStatusColors

private enum class AuthPortalMode { NORMAL, ADVANCED }
private enum class AuthActionMode { LOGIN, REGISTER }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountAuthScreen(
    currentUser: AuthenticatedUser?,
    authError: String?,
    authNotice: String?,
    authBusy: Boolean,
    isAndroidKeystoreActive: Boolean,
    themePreference: ThemePreference,
    onSetTheme: (ThemePreference) -> Unit,
    onClearFeedback: () -> Unit,
    onLoginNormal: (String, String) -> Unit,
    onRegisterNormal: (String, String) -> Unit,
    onValidateActivationCode: (String) -> Boolean,
    onRegisterAdvanced: (String, String, String) -> Unit,
    onLoginAdvanced: (String, String) -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColors = LocalStatusColors.current

    var portalMode by remember { mutableStateOf(AuthPortalMode.NORMAL) }
    var normalAction by remember { mutableStateOf(AuthActionMode.LOGIN) }
    var advancedAction by remember { mutableStateOf(AuthActionMode.LOGIN) }

    var normalUsername by remember { mutableStateOf("") }
    var normalPassword by remember { mutableStateOf("") }

    var activationCode by remember { mutableStateOf("") }
    var activationVerified by remember { mutableStateOf(false) }
    var advancedUsername by remember { mutableStateOf("") }
    var advancedPassword by remember { mutableStateOf("") }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .testTag("account_auth_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (currentUser == null) "Accounts & Access Levels" else "Signed-In Account",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.testTag("account_screen_title"),
                    )
                    Text(
                        text = "Local-only device accounts — credentials are hashed with PBKDF2-HMAC-SHA256 and active sessions are sealed with ${if (isAndroidKeystoreActive) "Android Keystore" else "device-local AES-GCM"}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                LocalOnlyDisclosureCard()
            }

            if (authError != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = statusColors.dangerContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = authError,
                            color = statusColors.danger,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .padding(12.dp)
                                .testTag("auth_error_banner"),
                        )
                    }
                }
            }

            if (authNotice != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = statusColors.healthyContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = authNotice,
                            color = statusColors.healthy,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .padding(12.dp)
                                .testTag("auth_notice_banner"),
                        )
                    }
                }
            }

            if (currentUser != null) {
                item {
                    SignedInProfileCard(
                        user = currentUser,
                        onLogout = {
                            activationCode = ""
                            activationVerified = false
                            advancedPassword = ""
                            normalPassword = ""
                            onLogout()
                        },
                    )
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilterChip(
                            selected = portalMode == AuthPortalMode.NORMAL,
                            onClick = {
                                portalMode = AuthPortalMode.NORMAL
                                onClearFeedback()
                            },
                            label = { Text("Normal Account") },
                            leadingIcon = {
                                Icon(Icons.Filled.Person, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("mode_normal_tab"),
                        )
                        FilterChip(
                            selected = portalMode == AuthPortalMode.ADVANCED,
                            onClick = {
                                portalMode = AuthPortalMode.ADVANCED
                                onClearFeedback()
                            },
                            label = { Text("Advanced Login") },
                            leadingIcon = {
                                Icon(Icons.Filled.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("mode_advanced_tab"),
                        )
                    }
                }

                if (portalMode == AuthPortalMode.NORMAL) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, statusColors.hairlineBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = if (normalAction == AuthActionMode.LOGIN) "Normal Account Sign In" else "Create Normal Account",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = "Includes Internet Speed Monitor, Download/Upload/Ping/Jitter tests, Speed History, and Network Information. Remote Control is hidden for Normal Accounts.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = normalAction == AuthActionMode.LOGIN,
                                        onClick = {
                                            normalAction = AuthActionMode.LOGIN
                                            onClearFeedback()
                                        },
                                        label = { Text("Sign In") },
                                        modifier = Modifier.testTag("normal_login_mode_button"),
                                    )
                                    FilterChip(
                                        selected = normalAction == AuthActionMode.REGISTER,
                                        onClick = {
                                            normalAction = AuthActionMode.REGISTER
                                            onClearFeedback()
                                        },
                                        label = { Text("Create Account") },
                                        modifier = Modifier.testTag("normal_register_mode_button"),
                                    )
                                }

                                OutlinedTextField(
                                    value = normalUsername,
                                    onValueChange = { normalUsername = it },
                                    label = { Text("Username") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("normal_username_input"),
                                )
                                OutlinedTextField(
                                    value = normalPassword,
                                    onValueChange = { normalPassword = it },
                                    label = { Text("Password (min 6 characters)") },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("normal_password_input"),
                                )

                                Button(
                                    onClick = {
                                        if (normalAction == AuthActionMode.LOGIN) {
                                            onLoginNormal(normalUsername, normalPassword)
                                        } else {
                                            onRegisterNormal(normalUsername, normalPassword)
                                        }
                                    },
                                    enabled = !authBusy && normalUsername.isNotBlank() && normalPassword.isNotBlank(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("normal_auth_submit_button"),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    if (authBusy) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    } else {
                                        Text(if (normalAction == AuthActionMode.LOGIN) "Sign In (Normal)" else "Create Normal Account")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, statusColors.hairlineBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Filled.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = if (advancedAction == AuthActionMode.LOGIN) "Advanced Account Sign In" else "Create Advanced Account",
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                }
                                Text(
                                    text = "Unlocks the full Remote Control Dashboard (Add/Pair Device, QR Scanner, Screen Mirroring, Touch, Keyboard, Mouse, Trusted Devices, Connection History & Advanced Settings) without auto-connecting any device.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = advancedAction == AuthActionMode.LOGIN,
                                        onClick = {
                                            advancedAction = AuthActionMode.LOGIN
                                            onClearFeedback()
                                        },
                                        label = { Text("Advanced Sign In") },
                                        modifier = Modifier.testTag("advanced_login_mode_button"),
                                    )
                                    FilterChip(
                                        selected = advancedAction == AuthActionMode.REGISTER,
                                        onClick = {
                                            advancedAction = AuthActionMode.REGISTER
                                            onClearFeedback()
                                        },
                                        label = { Text("Register with Code") },
                                        modifier = Modifier.testTag("advanced_register_mode_button"),
                                    )
                                }

                                if (advancedAction == AuthActionMode.LOGIN) {
                                    OutlinedTextField(
                                        value = advancedUsername,
                                        onValueChange = { advancedUsername = it },
                                        label = { Text("Advanced Username") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("advanced_login_username_input"),
                                    )
                                    OutlinedTextField(
                                        value = advancedPassword,
                                        onValueChange = { advancedPassword = it },
                                        label = { Text("Password") },
                                        singleLine = true,
                                        visualTransformation = PasswordVisualTransformation(),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("advanced_login_password_input"),
                                    )
                                    Button(
                                        onClick = { onLoginAdvanced(advancedUsername, advancedPassword) },
                                        enabled = !authBusy && advancedUsername.isNotBlank() && advancedPassword.isNotBlank(),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("advanced_login_submit_button"),
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Text("Sign In & Unlock Remote Control")
                                    }
                                } else {
                                    if (!activationVerified) {
                                        Text(
                                            text = "Step 1 of 2: Enter your Advanced registration activation code to proceed.",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        OutlinedTextField(
                                            value = activationCode,
                                            onValueChange = { input ->
                                                if (input.length <= 12 && input.all(Char::isDigit)) {
                                                    activationCode = input
                                                }
                                            },
                                            label = { Text("Activation Code") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("activation_code_input"),
                                        )
                                        Button(
                                            onClick = {
                                                if (onValidateActivationCode(activationCode)) {
                                                    activationVerified = true
                                                }
                                            },
                                            enabled = activationCode.isNotBlank(),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("verify_activation_code_button"),
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Text("Validate Activation Code")
                                        }
                                    } else {
                                        StatusBadge(
                                            text = "Activation Code Verified · Step 2 of 2",
                                            textColor = statusColors.healthy,
                                            containerColor = statusColors.healthyContainer,
                                            icon = Icons.Filled.CheckCircle,
                                            modifier = Modifier.testTag("activation_verified_badge"),
                                        )
                                        OutlinedTextField(
                                            value = advancedUsername,
                                            onValueChange = { advancedUsername = it },
                                            label = { Text("Create Advanced Username") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("advanced_reg_username_input"),
                                        )
                                        OutlinedTextField(
                                            value = advancedPassword,
                                            onValueChange = { advancedPassword = it },
                                            label = { Text("Create Password (min 6 characters)") },
                                            singleLine = true,
                                            visualTransformation = PasswordVisualTransformation(),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("advanced_reg_password_input"),
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            TextButton(
                                                onClick = {
                                                    activationVerified = false
                                                    onClearFeedback()
                                                },
                                            ) {
                                                Text("Back")
                                            }
                                            Button(
                                                onClick = {
                                                    onRegisterAdvanced(activationCode, advancedUsername, advancedPassword)
                                                },
                                                enabled = !authBusy && advancedUsername.isNotBlank() && advancedPassword.isNotBlank(),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .testTag("advanced_register_submit_button"),
                                                shape = RoundedCornerShape(12.dp),
                                            ) {
                                                Text("Create Advanced Account")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, statusColors.hairlineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Appearance", style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemePreference.entries.forEach { t ->
                                FilterChip(
                                    selected = themePreference == t,
                                    onClick = { onSetTheme(t) },
                                    label = { Text(t.label) },
                                    modifier = Modifier.testTag("theme_chip_${t.name}"),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalOnlyDisclosureCard() {
    val statusColors = LocalStatusColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, statusColors.hairlineBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Local-Only Device Accounts", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "Accounts live strictly on this Android device in encrypted local storage—no cloud account servers, telemetry, or automatic peer connections.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SignedInProfileCard(
    user: AuthenticatedUser,
    onLogout: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
    val isAdv = user.role == AccountRole.ADVANCED
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, statusColors.hairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("signed_in_profile_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = user.username,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.testTag("signed_in_username"),
                    )
                    StatusBadge(
                        text = user.role.label,
                        textColor = if (isAdv) MaterialTheme.colorScheme.primary else statusColors.healthy,
                        containerColor = if (isAdv) MaterialTheme.colorScheme.primaryContainer else statusColors.healthyContainer,
                        icon = if (isAdv) Icons.Filled.VerifiedUser else Icons.Filled.Person,
                        modifier = Modifier.testTag("signed_in_role_badge"),
                    )
                }
            }

            Text(
                text = if (isAdv) {
                    "Active Permissions:\n• Internet Speed Monitor, Download/Upload/Ping/Jitter, Speed History & Network Info\n• Remote Control Dashboard, Add/Pair Device, QR Scanner, Screen Mirroring, Touch/Keyboard/Mouse Control, Trusted Devices, Connection History & Advanced Settings"
                } else {
                    "Active Permissions:\n• Internet Speed Monitor & Manual Speed Test\n• Download, Upload, Ping & Jitter\n• Local Speed History & Network Information\n• Remote Control features are locked for Normal Accounts"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedButton(
                onClick = onLogout,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = statusColors.danger),
                border = BorderStroke(1.dp, statusColors.danger),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("logout_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.Logout, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Sign Out Securely")
            }
        }
    }
}
