package com.example.core.firebase

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

object GoogleAuthHelper {
    private const val TAG = "Auth"

    fun attemptAutoSignIn(
        context: Context,
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onAuthSuccess: (FirebaseUser) -> Unit,
        onUnauthenticated: () -> Unit,
    ) {
        val auth = FirebaseClientProvider.getAuth(context)
        val existing = auth?.currentUser
        if (existing != null) {
            onAuthSuccess(existing)
            return
        }
        val clientId = runCatching { context.getString(R.string.default_web_client_id) }.getOrNull()
        if (auth == null || clientId.isNullOrBlank()) {
            onUnauthenticated()
            return
        }

        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        scope.launch {
            try {
                val result = withTimeoutOrNull(2_000L) {
                    credentialManager.getCredential(context, request)
                }
                val cred = result?.credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    val authResult = auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    val signedIn = authResult.user ?: auth.currentUser
                    if (signedIn != null) {
                        onAuthSuccess(signedIn)
                    } else {
                        onUnauthenticated()
                    }
                } else {
                    onUnauthenticated()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onUnauthenticated()
            }
        }
    }

    fun onGoogleSignInClicked(
        context: Context,
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onAuthSuccess: (FirebaseUser) -> Unit,
        onAuthError: (String) -> Unit,
        onAuthCancelled: () -> Unit = {},
    ) {
        val auth = FirebaseClientProvider.getAuth(context)
        if (auth == null) {
            onAuthError("Firebase Authentication is not initialized on this build.")
            return
        }
        val clientId = try {
            context.getString(R.string.default_web_client_id)
        } catch (_: Exception) {
            onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
            return
        }

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        scope.launch {
            try {
                val hostContext = (context as? Activity) ?: context
                val cred = credentialManager.getCredential(hostContext, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    val authRes = auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    val signedIn = authRes.user ?: auth.currentUser
                    if (signedIn != null) {
                        onAuthSuccess(signedIn)
                    } else {
                        onAuthError("Google Sign-In completed without a valid Firebase user.")
                    }
                } else {
                    onAuthError("Unexpected credential type received from Google Sign-In.")
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w(TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
                onAuthCancelled()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Google Sign-In failed", e)
                onAuthError(e.localizedMessage ?: "Google Sign-In failed")
            }
        }
    }

    suspend fun signOutGoogleAndFirebase(
        context: Context,
        credentialManager: CredentialManager?,
    ) {
        withContext(NonCancellable) {
            if (credentialManager != null) {
                withTimeoutOrNull(1_500L) {
                    try {
                        credentialManager.clearCredentialState(ClearCredentialStateRequest())
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to clear credential state: ${e.message}")
                    }
                }
            }
            runCatching {
                if (FirebaseClientProvider.ensureInitialized(context)) {
                    Firebase.auth.signOut()
                }
            }
        }
    }
}
