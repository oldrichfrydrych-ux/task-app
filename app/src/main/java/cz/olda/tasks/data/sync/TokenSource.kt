package cz.olda.tasks.data.sync

/**
 * Where the sync engine gets an access token for the Google Tasks API, and the only thing it ever
 * knows about signing in.
 *
 * One function on purpose. Everything about Google's consent screen, Play services and token
 * expiry lives behind it in [cz.olda.tasks.platform.GoogleAuth], so `data/` stays free of
 * Android-only APIs for Phase 8 — `DataLayerIsPlatformFreeTest` holds that line — and so the JVM
 * tests can pass `TokenSource { "test-token" }` and never touch a network.
 *
 * Phase 8 writes a second implementation for Windows, which signs in through the browser;
 * `docs/design.md` already says so. Nothing above this interface changes when it does.
 */
fun interface TokenSource {
    /**
     * A bearer token, or **null when nobody is signed in** — or when Google would need to show
     * Olda the consent screen, which a background sync must never try to do.
     *
     * Null is an ordinary answer and not a failure: a run that gets one does nothing, quietly.
     */
    suspend fun bearer(): String?
}
