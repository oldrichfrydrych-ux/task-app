package cz.olda.tasks.platform

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/**
 * The one HTTP client this app makes, and the only place an engine is named.
 *
 * It lives in `platform/` rather than beside [cz.olda.tasks.data.sync.KtorGoogleTasksApi] because
 * the engine is the Android-specific half of Ktor: `data/` must stay free of platform APIs so
 * Phase 8 can move it to a shared module, and Phase 8 then swaps this file alone.
 *
 * `ignoreUnknownKeys` because Google adds fields to its own resources and an app that falls over
 * when it meets one is an app that breaks without being touched. `explicitNulls = false` matters
 * more: it keeps nulls out of the wire format, so a `PATCH` body carries only the fields it means
 * to change and cannot blank one it never mentioned.
 */
fun googleTasksHttpClient(): HttpClient = HttpClient(OkHttp) {
    install(ContentNegotiation) {
        json(
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
                encodeDefaults = false
            },
        )
    }
    install(HttpTimeout) {
        // Generous, because this runs in the background where nobody is waiting, and a sync that
        // gives up early just runs again a minute later.
        requestTimeoutMillis = 30_000
        connectTimeoutMillis = 15_000
        socketTimeoutMillis = 30_000
    }
    // No retry plugin: a failed run returns WorkManager's retry() and backs off, which is a better
    // place to wait than inside a request that is holding a database transaction open.
    expectSuccess = false
}
