package com.example.core.data

import com.example.core.model.AccountRole
import com.example.core.model.AuthenticatedUser
import com.example.core.security.AuthSecurityManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

sealed interface AuthResult {
    data class Success(val user: AuthenticatedUser) : AuthResult
    data class Error(val message: String) : AuthResult
}

class AuthRepository(
    private val userAccountDao: UserAccountDao,
    private val preferencesRepository: PreferencesRepository,
    private val authSecurityManager: AuthSecurityManager,
) {
    private val _currentUser = MutableStateFlow<AuthenticatedUser?>(null)
    val currentUser: StateFlow<AuthenticatedUser?> = _currentUser.asStateFlow()

    val savedAccounts: Flow<List<AuthenticatedUser>> = userAccountDao.observeAllAccounts().map { entities ->
        entities.mapNotNull { entity ->
            val role = runCatching { AccountRole.valueOf(entity.role) }.getOrNull()
                ?.takeIf { it != AccountRole.LOGGED_OUT } ?: return@mapNotNull null
            AuthenticatedUser(
                username = entity.username,
                role = role,
                createdAtMs = entity.createdAtMs,
                isLocalOnly = true,
            )
        }
    }

    val currentRole: AccountRole
        get() = _currentUser.value?.role ?: AccountRole.LOGGED_OUT

    suspend fun restorePersistedSession(): AuthenticatedUser? {
        val sealed = preferencesRepository.getSealedSession() ?: return null
        val payload = authSecurityManager.unsealSessionPayload(sealed)
        if (payload == null) {
            preferencesRepository.setSealedSession(null)
            _currentUser.value = null
            return null
        }
        val parts = payload.split("|")
        if (parts.size != 3) {
            preferencesRepository.setSealedSession(null)
            _currentUser.value = null
            return null
        }
        val username = parts[0]
        val role = runCatching { AccountRole.valueOf(parts[1]) }.getOrNull()
        val account = userAccountDao.getByUsername(username)
        if (account == null || role == null || role == AccountRole.LOGGED_OUT || account.role != role.name) {
            preferencesRepository.setSealedSession(null)
            _currentUser.value = null
            return null
        }

        val user = AuthenticatedUser(
            username = account.username,
            role = role,
            createdAtMs = account.createdAtMs,
            isLocalOnly = true,
        )
        _currentUser.value = user
        return user
    }

    fun validateActivationCode(code: String): Boolean {
        return authSecurityManager.verifyActivationCode(code)
    }

    fun verifyOnlineParentPass(pass: String): Boolean {
        return authSecurityManager.verifyOnlineParentPass(pass)
    }

    suspend fun registerNormal(usernameInput: String, passwordInput: String): AuthResult {
        return registerInternal(
            usernameInput = usernameInput,
            passwordInput = passwordInput,
            role = AccountRole.NORMAL,
        )
    }

    suspend fun registerAdvanced(
        activationCode: String,
        usernameInput: String,
        passwordInput: String,
    ): AuthResult {
        if (!authSecurityManager.verifyActivationCode(activationCode)) {
            return AuthResult.Error("Invalid activation code. Please check your Advanced registration code and try again.")
        }
        return registerInternal(
            usernameInput = usernameInput,
            passwordInput = passwordInput,
            role = AccountRole.ADVANCED,
        )
    }

    suspend fun loginNormal(usernameInput: String, passwordInput: String): AuthResult {
        return loginInternal(usernameInput, passwordInput, expectedRole = AccountRole.NORMAL)
    }

    suspend fun loginAdvanced(usernameInput: String, passwordInput: String): AuthResult {
        return loginInternal(usernameInput, passwordInput, expectedRole = AccountRole.ADVANCED)
    }

    suspend fun switchToSavedAccount(usernameInput: String): AuthResult {
        val username = usernameInput.trim()
        val account = userAccountDao.getByUsername(username)
            ?: return AuthResult.Error("Saved account \"$username\" no longer exists.")
        val role = runCatching { AccountRole.valueOf(account.role) }.getOrNull()
            ?.takeIf { it != AccountRole.LOGGED_OUT }
            ?: return AuthResult.Error("Saved account \"$username\" has an invalid role.")
        val user = AuthenticatedUser(
            username = account.username,
            role = role,
            createdAtMs = account.createdAtMs,
            isLocalOnly = true,
        )
        persistSealedSession(user)
        _currentUser.value = user
        return AuthResult.Success(user)
    }

    suspend fun deleteSavedAccount(usernameInput: String) {
        val username = usernameInput.trim()
        if (_currentUser.value?.username == username) {
            logout()
        }
        userAccountDao.deleteByUsername(username)
    }

    suspend fun setGoogleSessionUser(
        firebaseUid: String,
        email: String,
        displayName: String?,
        mobileNumber: String?,
        role: AccountRole,
        isSuperAdmin: Boolean = false,
    ): AuthenticatedUser {
        val cleanEmail = com.example.core.firebase.FirebaseClientProvider.normalizeEmail(email) ?: email.trim().lowercase()
        val cleanPhone = com.example.core.firebase.FirebaseClientProvider.normalizeMobileNumber(mobileNumber)
            .takeIf { it.isNotBlank() }
        val resolvedName = displayName?.trim()?.takeIf { it.isNotBlank() } ?: cleanEmail
        val existing = _currentUser.value
        val preserveSuperAdmin = existing != null &&
            existing.firebaseUid == firebaseUid &&
            existing.isSuperAdmin &&
            role == AccountRole.ADVANCED
        val user = AuthenticatedUser(
            username = resolvedName,
            role = role,
            createdAtMs = System.currentTimeMillis(),
            isLocalOnly = false,
            firebaseUid = firebaseUid,
            email = cleanEmail,
            mobileNumber = cleanPhone,
            isGoogleLinked = true,
            isSuperAdmin = role == AccountRole.ADVANCED && (isSuperAdmin || preserveSuperAdmin),
        )
        preferencesRepository.setSealedSession(null)
        _currentUser.value = user
        return user
    }

    fun unlockSuperAdmin(passwordInput: String): AuthResult {
        val current = _currentUser.value
            ?: return AuthResult.Error("Sign in with an Advanced Account before unlocking Super Admin.")
        if (current.role != AccountRole.ADVANCED) {
            return AuthResult.Error("Super Admin requires an active Advanced Account. Normal or guest accounts cannot unlock Super Admin.")
        }
        if (!authSecurityManager.verifySuperAdminPassword(passwordInput)) {
            return AuthResult.Error("Incorrect Super Admin password.")
        }
        val upgraded = current.copy(isSuperAdmin = true)
        _currentUser.value = upgraded
        return AuthResult.Success(upgraded)
    }

    fun lockSuperAdmin() {
        val current = _currentUser.value ?: return
        if (current.isSuperAdmin) {
            _currentUser.value = current.copy(isSuperAdmin = false)
        }
    }

    suspend fun logout() {
        preferencesRepository.setSealedSession(null)
        _currentUser.value = null
    }

    private suspend fun registerInternal(
        usernameInput: String,
        passwordInput: String,
        role: AccountRole,
    ): AuthResult {
        val username = usernameInput.trim()
        if (username.length !in 3..32 || !USERNAME_REGEX.matches(username)) {
            return AuthResult.Error("Username must be 3–32 characters using letters, numbers, '.', '_', or '-'.")
        }
        if (passwordInput.length < 6) {
            return AuthResult.Error("Password must be at least 6 characters long.")
        }
        if (userAccountDao.getByUsername(username) != null) {
            return AuthResult.Error("An account with username \"$username\" already exists on this device.")
        }

        val chars = passwordInput.toCharArray()
        val saltedHash = try {
            authSecurityManager.hashPassword(chars)
        } finally {
            chars.fill('\u0000')
        }

        val now = System.currentTimeMillis()
        val entity = UserAccountEntity(
            username = username,
            role = role.name,
            passwordSaltB64 = saltedHash.saltBase64,
            passwordHashB64 = saltedHash.hashBase64,
            createdAtMs = now,
        )
        userAccountDao.insertAccount(entity)

        val user = AuthenticatedUser(
            username = username,
            role = role,
            createdAtMs = now,
            isLocalOnly = true,
        )
        persistSealedSession(user)
        _currentUser.value = user
        return AuthResult.Success(user)
    }

    private suspend fun loginInternal(
        usernameInput: String,
        passwordInput: String,
        expectedRole: AccountRole,
    ): AuthResult {
        val username = usernameInput.trim()
        if (username.isEmpty() || passwordInput.isEmpty()) {
            return AuthResult.Error("Enter both username and password.")
        }

        val account = userAccountDao.getByUsername(username)
            ?: return AuthResult.Error("Invalid username or password.")

        val chars = passwordInput.toCharArray()
        val verified = try {
            authSecurityManager.verifyPassword(chars, account.passwordSaltB64, account.passwordHashB64)
        } finally {
            chars.fill('\u0000')
        }
        if (!verified) {
            return AuthResult.Error("Invalid username or password.")
        }

        val storedRole = runCatching { AccountRole.valueOf(account.role) }.getOrNull()
        if (storedRole != expectedRole) {
            return if (expectedRole == AccountRole.NORMAL) {
                AuthResult.Error("This username is an Advanced Account. Please sign in using Advanced Login.")
            } else {
                AuthResult.Error("This is a Normal Account without Remote Control access. Sign in via Normal Login or register an Advanced Account.")
            }
        }

        val user = AuthenticatedUser(
            username = account.username,
            role = storedRole,
            createdAtMs = account.createdAtMs,
            isLocalOnly = true,
        )
        persistSealedSession(user)
        _currentUser.value = user
        return AuthResult.Success(user)
    }

    private suspend fun persistSealedSession(user: AuthenticatedUser) {
        val payload = "${user.username}|${user.role.name}|${System.currentTimeMillis()}"
        val sealed = authSecurityManager.sealSessionPayload(payload)
        preferencesRepository.setSealedSession(sealed)
    }

    companion object {
        private val USERNAME_REGEX = Regex("^[A-Za-z0-9_.-]+$")
    }
}
