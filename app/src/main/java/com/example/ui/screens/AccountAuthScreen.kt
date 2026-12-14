package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.firebase.FirebaseClientProvider
import com.example.core.model.AccountRole
import com.example.core.model.AuthenticatedUser
import com.example.core.model.ThemePreference
import com.example.ui.components.StatusBadge
import com.example.ui.components.WiFiLinkBrandWavesIcon
import com.example.ui.theme.LocalRemoteColors
import com.example.ui.theme.LocalStatusColors

private enum class AuthPortalDestination { WELCOME, ONLINE, OFFLINE }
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
    savedAccounts: List<AuthenticatedUser> = emptyList(),
    onSwitchAccount: (String) -> Unit = {},
    onDeleteAccount: (String) -> Unit = {},
    onGoogleNormalSignIn: () -> Unit = {},
    onGoogleAdvancedSignIn: (mobileNumber: String, password: String) -> Unit = { _, _ -> },
    onLinkMobileForAdvanced: (mobileNumber: String, password: String) -> Unit = { _, _ -> },
    onUnlockSuperAdmin: (String) -> Unit = {},
    onLockSuperAdmin: () -> Unit = {},
    autofillMobileNumber: String = "",
    modifier: Modifier = Modifier,
) {
    val statusColors = LocalStatusColors.current

    var portalDestination by rememberSaveable { mutableStateOf(AuthPortalDestination.WELCOME) }
    var portalMode by remember { mutableStateOf(AuthPortalMode.NORMAL) }
    var normalAction by remember { mutableStateOf(AuthActionMode.LOGIN) }
    var advancedAction by remember { mutableStateOf(AuthActionMode.LOGIN) }
    var showAddOrLoginForm by remember { mutableStateOf(false) }

    var normalUsername by remember { mutableStateOf("") }
    var normalPassword by remember { mutableStateOf("") }

    var activationCode by remember { mutableStateOf("") }
    var activationVerified by remember { mutableStateOf(false) }
    var advancedUsername by remember { mutableStateOf("") }
    var advancedPassword by remember { mutableStateOf("") }

    LaunchedEffect(currentUser?.username) {
        if (currentUser != null) {
            showAddOrLoginForm = false
            normalPassword = ""
            advancedPassword = ""
            activationCode = ""
            activationVerified = false
        } else {
            portalDestination = AuthPortalDestination.WELCOME
        }
    }

    if (currentUser == null && portalDestination != AuthPortalDestination.WELCOME) {
        BackHandler {
            portalDestination = AuthPortalDestination.WELCOME
            onClearFeedback()
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .imePadding()
                .testTag("account_auth_list"),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (currentUser == null) "Accounts & Access" else "Signed-In Account",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.testTag("account_screen_title"),
                        )
                        StatusBadge(
                            text = if (isAndroidKeystoreActive) "Keystore Local" else "AES-GCM Local",
                            textColor = MaterialTheme.colorScheme.primary,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            icon = Icons.Filled.Info,
                        )
                    }
                    Text(
                        text = if (currentUser == null) {
                            "Choose Online (Firebase + Google) or Offline encrypted device authentication."
                        } else {
                            "Encrypted on-device accounts (PBKDF2-SHA256) with Cloud Sync & Super Admin controls."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
                        authBusy = authBusy,
                        showAddForm = showAddOrLoginForm,
                        autofillMobileNumber = autofillMobileNumber,
                        onToggleAddForm = {
                            showAddOrLoginForm = !showAddOrLoginForm
                            portalDestination = AuthPortalDestination.ONLINE
                            onClearFeedback()
                        },
                        onLinkMobileForAdvanced = onLinkMobileForAdvanced,
                        onUnlockSuperAdmin = onUnlockSuperAdmin,
                        onLockSuperAdmin = onLockSuperAdmin,
                        onLogout = {
                            activationCode = ""
                            activationVerified = false
                            advancedPassword = ""
                            normalPassword = ""
                            showAddOrLoginForm = false
                            portalDestination = AuthPortalDestination.WELCOME
                            onLogout()
                        },
                    )
                }
            }

            if (currentUser == null && portalDestination == AuthPortalDestination.WELCOME) {
                item {
                    WelcomeBackPortalCard(
                        onSelectOnlineLogin = {
                            portalDestination = AuthPortalDestination.ONLINE
                            onClearFeedback()
                        },
                        onSelectOfflineLogin = {
                            portalDestination = AuthPortalDestination.OFFLINE
                            onClearFeedback()
                        },
                    )
                }
                if (savedAccounts.isNotEmpty()) {
                    item {
                        SavedAccountsCard(
                            savedAccounts = savedAccounts,
                            activeUsername = currentUser?.username,
                            authBusy = authBusy,
                            onSwitchAccount = onSwitchAccount,
                            onDeleteAccount = onDeleteAccount,
                        )
                    }
                }
            } else {
                if (currentUser == null) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            OutlinedButton(
                                onClick = {
                                    portalDestination = AuthPortalDestination.WELCOME
                                    onClearFeedback()
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("back_to_welcome_portal_button"),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back to Welcome",
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Back to Welcome")
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = portalDestination == AuthPortalDestination.ONLINE,
                                    onClick = {
                                        portalDestination = AuthPortalDestination.ONLINE
                                        onClearFeedback()
                                    },
                                    label = { Text("Online") },
                                    modifier = Modifier.testTag("portal_switch_online_chip"),
                                )
                                FilterChip(
                                    selected = portalDestination == AuthPortalDestination.OFFLINE,
                                    onClick = {
                                        portalDestination = AuthPortalDestination.OFFLINE
                                        onClearFeedback()
                                    },
                                    label = { Text("Offline") },
                                    modifier = Modifier.testTag("portal_switch_offline_chip"),
                                )
                            }
                        }
                    }
                }

                if (savedAccounts.isNotEmpty() && (currentUser != null || portalDestination == AuthPortalDestination.OFFLINE)) {
                    item {
                        SavedAccountsCard(
                            savedAccounts = savedAccounts,
                            activeUsername = currentUser?.username,
                            authBusy = authBusy,
                            onSwitchAccount = onSwitchAccount,
                            onDeleteAccount = onDeleteAccount,
                        )
                    }
                }

                val showOnlineSection = (currentUser == null && portalDestination == AuthPortalDestination.ONLINE) ||
                    (currentUser != null && showAddOrLoginForm)
                val showOfflineSection = (currentUser == null && portalDestination == AuthPortalDestination.OFFLINE) ||
                    (currentUser != null && showAddOrLoginForm)

                if (showOnlineSection) {
                    item {
                        GoogleOnlineAccountCard(
                            authBusy = authBusy,
                            autofillMobileNumber = autofillMobileNumber,
                            onGoogleNormalSignIn = onGoogleNormalSignIn,
                            onGoogleAdvancedSignIn = onGoogleAdvancedSignIn,
                        )
                    }
                }

                if (showOfflineSection) {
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
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = if (normalAction == AuthActionMode.LOGIN) "Normal Account Sign In" else "Create Normal Account",
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    Text(
                                        text = "Speed Monitor, History & Network Info (Remote Control hidden).",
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
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                        text = "Unlocks full Remote Control, Screen Mirroring, File Manager & Host tools.",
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
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, statusColors.hairlineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("Appearance", style = MaterialTheme.typography.titleSmall)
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
private fun WelcomeBackPortalCard(
    onSelectOnlineLogin: () -> Unit,
    onSelectOfflineLogin: () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    val welcomeBottom = if (remoteColors.isDark) Color(0xFF0A1220) else remoteColors.navyCardElevated
    val offlineSurface = if (remoteColors.isDark) Color(0xFF121C2E) else remoteColors.navyCardElevated

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = remoteColors.navyDeep,
        border = BorderStroke(1.dp, remoteColors.cyanGlow.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("welcome_portal_root"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(remoteColors.navyDeep, remoteColors.navyMid, welcomeBottom),
                    ),
                )
                .padding(horizontal = 18.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Orbital Glowing Brand Emblem
            Box(
                modifier = Modifier.size(94.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(remoteColors.cyanGlow.copy(alpha = 0.35f), Color.Transparent),
                        ),
                        radius = size.minDimension * 0.5f,
                    )
                    drawCircle(
                        color = remoteColors.cyanGlow.copy(alpha = 0.7f),
                        radius = size.minDimension * 0.42f,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                    drawArc(
                        color = remoteColors.electricBlue,
                        startAngle = -25f,
                        sweepAngle = 210f,
                        useCenter = false,
                        topLeft = Offset(size.width * 0.04f, size.height * 0.04f),
                        size = androidx.compose.ui.geometry.Size(size.width * 0.92f, size.height * 0.92f),
                        style = Stroke(width = 2.5.dp.toPx()),
                    )
                }
                WiFiLinkBrandWavesIcon(size = 52.dp)
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = remoteColors.textPrimary, fontWeight = FontWeight.Bold)) {
                            append("WiFi")
                        }
                        withStyle(SpanStyle(color = remoteColors.cyanGlow, fontWeight = FontWeight.Bold)) {
                            append("Link")
                        }
                    },
                    fontSize = 30.sp,
                )
                Text(
                    text = "Monitor  •  Test  •  Connect",
                    style = MaterialTheme.typography.bodySmall,
                    color = remoteColors.textMuted,
                )
            }

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = remoteColors.navyCard.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, remoteColors.glassStroke.copy(alpha = 0.85f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = "Welcome Back!",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = remoteColors.textPrimary,
                    )
                    Text(
                        text = "Login to access your internet dashboard and more features.",
                        style = MaterialTheme.typography.bodySmall,
                        color = remoteColors.textMuted,
                        textAlign = TextAlign.Center,
                    )

                    // Primary Electric-Blue Online Login Button
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Transparent,
                        border = BorderStroke(1.dp, Color(0xFF7DD3FC).copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onSelectOnlineLogin)
                            .testTag("online_login_portal_button"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(Color(0xFF1D7AF3), remoteColors.electricBlue, remoteColors.cyanGlow),
                                    ),
                                )
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Public,
                                contentDescription = "Online Login",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp),
                            )
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(34.dp)
                                    .background(Color.White.copy(alpha = 0.35f)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Online Login",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                )
                                Text(
                                    text = "Login with your online account",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.88f),
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = Color.White,
                            )
                        }
                    }

                    // Secondary Outlined Offline Login Button
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = offlineSurface,
                        border = BorderStroke(1.dp, remoteColors.cyanGlow.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onSelectOfflineLogin)
                            .testTag("offline_login_portal_button"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WifiOff,
                                contentDescription = "Offline Login",
                                tint = remoteColors.textPrimary,
                                modifier = Modifier.size(28.dp),
                            )
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(34.dp)
                                    .background(remoteColors.glassStroke),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Offline Login",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = remoteColors.textPrimary,
                                )
                                Text(
                                    text = "Login without internet",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = remoteColors.textMuted,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = remoteColors.textMuted,
                            )
                        }
                    }

                    Spacer(Modifier.height(2.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        HorizontalDivider(
                            modifier = Modifier.weight(1f),
                            color = remoteColors.glassStroke,
                        )
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(remoteColors.cyanGlow.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VerifiedUser,
                                contentDescription = null,
                                tint = remoteColors.cyanGlow,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        HorizontalDivider(
                            modifier = Modifier.weight(1f),
                            color = remoteColors.glassStroke,
                        )
                    }

                    Text(
                        text = "WiFiLink  •  Faster  •  Smarter",
                        style = MaterialTheme.typography.labelMedium,
                        color = remoteColors.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun GoogleOnlineAccountCard(
    authBusy: Boolean,
    autofillMobileNumber: String = "",
    onGoogleNormalSignIn: () -> Unit,
    onGoogleAdvancedSignIn: (mobileNumber: String, password: String) -> Unit,
) {
    val statusColors = LocalStatusColors.current
    var mobileInput by remember { mutableStateOf("") }
    var mobileEdited by remember { mutableStateOf(false) }
    var advancedPasswordInput by remember { mutableStateOf("") }

    LaunchedEffect(autofillMobileNumber) {
        if (!mobileEdited && mobileInput.isBlank() && autofillMobileNumber.isNotBlank()) {
            mobileInput = autofillMobileNumber
        }
    }

    val normalizedPhone = FirebaseClientProvider.normalizeMobileNumber(mobileInput)
    val isPhoneValid = FirebaseClientProvider.isValidMobileNumber(normalizedPhone)
    val isPassEntered = advancedPasswordInput.trim().isNotEmpty()

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("google_online_account_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text(
                        text = "Online Login",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Sign in with Google Normal (no pass) or Google + Mobile + Online Parent Pass for full control & Cloud Sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Button(
                onClick = onGoogleNormalSignIn,
                enabled = !authBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("google_normal_signin_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Continue with Google (Normal · No Pass)")
            }

            HorizontalDivider(color = statusColors.hairlineBorder)

            Text(
                text = "Online Parent Login (Mobile + Online Parent Pass)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            OutlinedTextField(
                value = mobileInput,
                onValueChange = { input ->
                    if (input.length <= 20) {
                        mobileEdited = true
                        mobileInput = input
                    }
                },
                label = { Text("Mobile Number") },
                placeholder = { Text("+15551234567") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.PhoneAndroid, contentDescription = null) },
                trailingIcon = {
                    if (autofillMobileNumber.isNotBlank() && mobileInput != autofillMobileNumber) {
                        TextButton(
                            onClick = {
                                mobileEdited = false
                                mobileInput = autofillMobileNumber
                            },
                            modifier = Modifier.testTag("autofill_mobile_button"),
                        ) {
                            Text("Auto-fill")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                supportingText = {
                    val text = when {
                        mobileInput.isBlank() -> "Same verified Google email & mobile number auto-link across devices."
                        autofillMobileNumber == mobileInput -> "Auto-filled device mobile number"
                        isPhoneValid -> "Valid mobile format"
                        else -> "Enter 7–16 digits (optional + country code)"
                    }
                    Text(
                        text = text,
                        color = if (mobileInput.isNotBlank() && !isPhoneValid) {
                            statusColors.danger
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("google_mobile_number_input"),
            )

            OutlinedTextField(
                value = advancedPasswordInput,
                onValueChange = { if (it.length <= 64) advancedPasswordInput = it },
                label = { Text("Online Parent Pass") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                supportingText = {
                    val text = if (advancedPasswordInput.isBlank()) {
                        "Required to unlock Online Parent full control"
                    } else {
                        "Online Parent Pass entered"
                    }
                    Text(
                        text = text,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("google_advanced_password_input"),
            )

            OutlinedButton(
                onClick = { onGoogleAdvancedSignIn(normalizedPhone, advancedPasswordInput) },
                enabled = !authBusy && isPhoneValid && isPassEntered,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("google_advanced_signin_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Google + Mobile + Online Parent Pass")
            }
        }
    }
}

@Composable
private fun SignedInProfileCard(
    user: AuthenticatedUser,
    authBusy: Boolean,
    showAddForm: Boolean,
    autofillMobileNumber: String = "",
    onToggleAddForm: () -> Unit,
    onLinkMobileForAdvanced: (String, String) -> Unit,
    onUnlockSuperAdmin: (String) -> Unit,
    onLockSuperAdmin: () -> Unit,
    onLogout: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
    val remoteColors = LocalRemoteColors.current
    val isAdv = user.role == AccountRole.ADVANCED
    var upgradeMobileInput by remember { mutableStateOf("") }
    var upgradeMobileEdited by remember { mutableStateOf(false) }
    var upgradePasswordInput by remember { mutableStateOf("") }
    var superAdminPassInput by remember { mutableStateOf("") }

    LaunchedEffect(autofillMobileNumber) {
        if (!upgradeMobileEdited && upgradeMobileInput.isBlank() && autofillMobileNumber.isNotBlank()) {
            upgradeMobileInput = autofillMobileNumber
        }
    }

    val normalizedUpgradePhone = FirebaseClientProvider.normalizeMobileNumber(upgradeMobileInput)
    val isUpgradePhoneValid = FirebaseClientProvider.isValidMobileNumber(normalizedUpgradePhone)
    val isUpgradePassValid = upgradePasswordInput.trim().isNotEmpty()

    LaunchedEffect(user.canAccessSuperAdmin) {
        if (user.canAccessSuperAdmin) {
            superAdminPassInput = ""
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, statusColors.hairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("signed_in_profile_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusBadge(
                            text = if (user.isGoogleLinked) "${user.role.label} · Online" else user.role.label,
                            textColor = if (isAdv) MaterialTheme.colorScheme.primary else statusColors.healthy,
                            containerColor = if (isAdv) MaterialTheme.colorScheme.primaryContainer else statusColors.healthyContainer,
                            icon = if (isAdv) Icons.Filled.VerifiedUser else Icons.Filled.Person,
                            modifier = Modifier.testTag("signed_in_role_badge"),
                        )
                        if (user.canAccessSuperAdmin) {
                            StatusBadge(
                                text = "Super Admin",
                                textColor = remoteColors.proGold,
                                containerColor = remoteColors.proGoldContainer,
                                icon = Icons.Filled.Shield,
                                modifier = Modifier.testTag("super_admin_active_badge"),
                            )
                        }
                    }
                }
            }

            if (user.isGoogleLinked) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    user.email?.let { email ->
                        Text(
                            text = "Google Email: $email",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.testTag("signed_in_google_email"),
                        )
                    }
                    if (!user.mobileNumber.isNullOrBlank()) {
                        Text(
                            text = "Linked Mobile: ${user.mobileNumber}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("signed_in_google_mobile"),
                        )
                    }
                }
            }

            Text(
                text = if (isAdv) {
                    "Access: Speed Monitor, History, Network Info & Full Hybrid (LAN + Online) Control."
                } else {
                    "Access: Speed Monitor, History & Network Info (Remote Control locked)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (user.isGoogleLinked && !isAdv) {
                OutlinedTextField(
                    value = upgradeMobileInput,
                    onValueChange = {
                        if (it.length <= 20) {
                            upgradeMobileEdited = true
                            upgradeMobileInput = it
                        }
                    },
                    label = { Text("Link Mobile Number to Unlock Online Parent") },
                    placeholder = { Text("+15551234567") },
                    singleLine = true,
                    trailingIcon = {
                        if (autofillMobileNumber.isNotBlank() && upgradeMobileInput != autofillMobileNumber) {
                            TextButton(
                                onClick = {
                                    upgradeMobileEdited = false
                                    upgradeMobileInput = autofillMobileNumber
                                },
                                modifier = Modifier.testTag("autofill_upgrade_mobile_button"),
                            ) {
                                Text("Auto-fill")
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("upgrade_mobile_number_input"),
                )
                OutlinedTextField(
                    value = upgradePasswordInput,
                    onValueChange = { if (it.length <= 64) upgradePasswordInput = it },
                    label = { Text("Online Parent Pass") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("upgrade_advanced_password_input"),
                )
                Button(
                    onClick = { onLinkMobileForAdvanced(normalizedUpgradePhone, upgradePasswordInput) },
                    enabled = !authBusy && isUpgradePhoneValid && isUpgradePassValid,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("upgrade_mobile_advanced_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Verify Mobile + Online Parent Pass")
                }
            }

            if (isAdv) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (user.canAccessSuperAdmin) remoteColors.proGoldContainer.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(
                        1.dp,
                        if (user.canAccessSuperAdmin) remoteColors.proGold.copy(alpha = 0.6f) else statusColors.hairlineBorder,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("super_admin_panel_card"),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (user.canAccessSuperAdmin) Icons.Filled.LockOpen else Icons.Filled.Shield,
                                contentDescription = null,
                                tint = remoteColors.proGold,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Super Admin Mode (All Online + Offline Devices)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = if (user.canAccessSuperAdmin) {
                                        "Active: All Online, Offline & Global synced devices are controllable on one page."
                                    } else {
                                        "Advanced Account unlocked. Enter Super Admin password to manage all Online + Offline devices together."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (!user.canAccessSuperAdmin) {
                            OutlinedTextField(
                                value = superAdminPassInput,
                                onValueChange = { if (it.length <= 64) superAdminPassInput = it },
                                label = { Text("Super Admin Password") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("super_admin_password_input"),
                            )
                            Button(
                                onClick = { onUnlockSuperAdmin(superAdminPassInput) },
                                enabled = !authBusy && superAdminPassInput.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = remoteColors.proGold,
                                    contentColor = Color.White,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("unlock_super_admin_button"),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Filled.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Unlock Super Admin Access", fontWeight = FontWeight.Bold)
                            }
                        } else {
                            OutlinedButton(
                                onClick = onLockSuperAdmin,
                                enabled = !authBusy,
                                border = BorderStroke(1.dp, remoteColors.proGold),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("lock_super_admin_button"),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp), tint = remoteColors.proGold)
                                Spacer(Modifier.width(6.dp))
                                Text("Lock Super Admin Mode", color = remoteColors.proGold)
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onToggleAddForm,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("toggle_add_account_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (showAddForm) "Hide Login" else "Add Account")
                }

                OutlinedButton(
                    onClick = onLogout,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = statusColors.danger),
                    border = BorderStroke(1.dp, statusColors.danger),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("logout_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sign Out")
                }
            }
        }
    }
}

@Composable
private fun SavedAccountsCard(
    savedAccounts: List<AuthenticatedUser>,
    activeUsername: String?,
    authBusy: Boolean,
    onSwitchAccount: (String) -> Unit,
    onDeleteAccount: (String) -> Unit,
) {
    val statusColors = LocalStatusColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, statusColors.hairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("saved_accounts_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Saved Accounts (${savedAccounts.size})",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Tap Switch to change active account without losing your device pairing or Host connection.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            savedAccounts.forEach { account ->
                val isActive = activeUsername.equals(account.username, ignoreCase = true)
                val isAdv = account.role == AccountRole.ADVANCED
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isActive) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    },
                    border = if (isActive) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                    } else {
                        null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("saved_account_row_${account.username}"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (isAdv) Icons.Filled.VerifiedUser else Icons.Filled.Person,
                            contentDescription = account.role.label,
                            tint = if (isAdv) MaterialTheme.colorScheme.primary else statusColors.healthy,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = account.username,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = account.role.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (isActive) {
                            StatusBadge(
                                text = "Active",
                                textColor = statusColors.healthy,
                                containerColor = statusColors.healthyContainer,
                            )
                        } else {
                            OutlinedButton(
                                onClick = { onSwitchAccount(account.username) },
                                enabled = !authBusy,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("switch_account_button_${account.username}"),
                            ) {
                                Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Switch")
                            }
                        }
                        IconButton(
                            onClick = { onDeleteAccount(account.username) },
                            enabled = !authBusy,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("delete_account_button_${account.username}"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Remove ${account.username}",
                                tint = statusColors.danger,
                            )
                        }
                    }
                }
            }
        }
    }
}
