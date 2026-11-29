package cz.olda.tasks.platform

import android.app.PendingIntent
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import cz.olda.tasks.data.sync.TokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** The scope Phase 4 asks for, and the only one: create, edit and delete the signed-in user's tasks. */
const val TASKS_SCOPE = "https://www.googleapis.com/auth/tasks"

/** What [GoogleAuth.authorize] found. */
sealed interface AuthResult {
    /** A token ready to use. [address] is null when Play services did not tell us the account. */
    data class Token(val token: String, val address: String?) : AuthResult

    /**
     * Google wants to show Olda the consent screen. Only a screen may launch this, never a
     * background sync — which is why [GoogleAuth.bearer] answers null instead.
     */
    data class NeedsConsent(val intent: PendingIntent) : AuthResult

    data class Failed(val message: String) : AuthResult
}

/**
 * Turns Olda's consent into an access token for the Tasks API.
 *
 * `AuthorizationClient` was chosen over a hand-rolled OAuth flow for one reason above the others:
 * **the app stores no refresh token and no client secret.** Play services holds the grant; this
 * class holds a short-lived token in memory and asks for another when it expires. There is nothing
 * here to leak and nothing to encrypt.
 *
 * Android-only, and that is deliberate — `docs/design.md` already says Windows will sign in through
 * the browser in Phase 8. What crosses into `data/` is only [TokenSource].
 */
class GoogleAuth(context: Context) : TokenSource {
    private val appContext = context.applicationContext
    private val client = Identity.getAuthorizationClient(appContext)

    private val request = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(TASKS_SCOPE)))
        .build()

    /**
     * The token from the last successful authorization, with the moment it stops being trusted.
     *
     * Google does not tell us when an access token expires, so this assumes the documented hour
     * and re-asks well before it. Asking again is cheap once consent is granted — it is a local
     * Play services call, not a round trip to Google — so the margin is generous on purpose.
     */
    private var cached: String? = null
    private var cachedUntil: Long = 0
    private var cachedAddress: String? = null

    /**
     * Drops the cached token, so the next call fetches a fresh one. Called on a 401: the token
     * looked valid to us and did not to Google, and Google is right.
     */
    fun forgetToken() {
        cached = null
        cachedUntil = 0
    }

    /** [TokenSource.invalidate]: Google said 401, so the cached token is not good any more. */
    override suspend fun invalidate() = forgetToken()

    /** The account Play services last named, or null if it never did. */
    fun signedInAddress(): String? = cachedAddress

    /**
     * Forgets everything this process knows. It does **not** revoke Olda's grant — signing back in
     * is then one tap with no consent screen, which is what the spec asks for: a stray sign-out
     * must not cost a re-upload of 31 tasks.
     */
    fun signOut() {
        forgetToken()
        cachedAddress = null
    }

    override suspend fun bearer(): String? {
        cached?.takeIf { System.currentTimeMillis() < cachedUntil }?.let { return it }
        return when (val result = authorize()) {
            is AuthResult.Token -> result.token
            // A background run must not raise a consent screen, and a failure is not this layer's
            // to report - the engine turns a null into a quiet no-op run.
            is AuthResult.NeedsConsent, is AuthResult.Failed -> null
        }
    }

    /**
     * Asks Play services to authorize the Tasks scope. Returns a token when consent is already
     * granted, and [AuthResult.NeedsConsent] the first time, when only a screen can continue.
     */
    suspend fun authorize(): AuthResult = suspendCancellableCoroutine { continuation ->
        client.authorize(request)
            .addOnSuccessListener { result ->
                continuation.resume(interpret(result))
            }
            .addOnFailureListener { error ->
                continuation.resume(AuthResult.Failed(error.message ?: error.javaClass.simpleName))
            }
    }

    private fun interpret(result: AuthorizationResult): AuthResult {
        val pendingIntent = result.pendingIntent
        if (result.hasResolution() && pendingIntent != null) return AuthResult.NeedsConsent(pendingIntent)
        val token = result.accessToken
            ?: return AuthResult.Failed("authorized with no access token")
        cached = token
        cachedUntil = System.currentTimeMillis() + TOKEN_LIFETIME_MILLIS
        addressOf(result)?.let { cachedAddress = it }
        return AuthResult.Token(token, cachedAddress)
    }

    /**
     * The signed-in address, if this version of Play services will say. It is only ever used to
     * notice that Olda picked a *different* account than last time, and Task 13's reset has a
     * second way to tell when this returns null, so a missing address is not a problem to solve
     * here. Wrapped because the accessor has moved between library versions.
     *
     * Deprecated and suppressed on purpose: `AuthorizationResult` exposes the account no other way
     * in play-services-auth 22, and the alternative — asking Google's userinfo endpoint — would
     * mean requesting a second scope on the consent screen to learn something this app only uses
     * to notice a changed account.
     */
    @Suppress("DEPRECATION")
    private fun addressOf(result: AuthorizationResult): String? =
        runCatching { result.toGoogleSignInAccount()?.email }.getOrNull()

    private companion object {
        /** Google's access tokens last an hour; re-ask after fifty minutes. */
        const val TOKEN_LIFETIME_MILLIS = 50L * 60 * 1000
    }
}
