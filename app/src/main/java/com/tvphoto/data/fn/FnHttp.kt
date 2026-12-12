package com.tvphoto.data.fn

import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * Attaches `AccessToken` to media requests.
 *
 * Thumbnails and video streams are the one part of the API that is authenticated by
 * the token alone — no `authx` signature — so an interceptor is all that is needed
 * and the images can be handed straight to Coil.
 */
class MediaAuthInterceptor(private val tokenProvider: () -> String?) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = tokenProvider()
        val request = if (token.isNullOrBlank()) {
            chain.request()
        } else {
            chain.request().newBuilder().header("AccessToken", token).build()
        }
        return chain.proceed(request)
    }
}

object FnHttp {

    /**
     * Client for the JSON API and the login WebSocket.
     *
     * Both clients are wired with [FnCertificateTrust]: the NAS serves a self-signed
     * certificate with no usable `subjectAltName`, so the default trust rules cannot
     * connect to it at all.
     */
    fun apiClient(cookieJar: CookieJar, trust: FnCertificateTrust): OkHttpClient =
        OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .tls(trust)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

    /**
     * Client for thumbnails and video. Kept separate because the login WebSocket
     * lives on [apiClient], and because full-size photos deserve a longer read
     * timeout. It shares the cookie jar, since the gateway challenge covers media
     * paths too.
     *
     * Its connection limits are raised deliberately. OkHttp lets five requests per
     * host run at once by default, and this client carries both the images on screen
     * and the prefetcher warming the next fifty — so a thumbnail for a card the user
     * has just focused used to wait behind full-size originals nobody is looking at
     * yet, which reads on a TV as the grid stuttering as focus moves. Eight per host
     * leaves room for the visible thumbnails and is still a trivial load for a NAS on
     * a LAN.
     */
    fun mediaClient(
        cookieJar: CookieJar,
        tokenProvider: () -> String?,
        trust: FnCertificateTrust,
    ): OkHttpClient =
        OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .tls(trust)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .dispatcher(Dispatcher().apply {
                maxRequests = MEDIA_MAX_REQUESTS
                maxRequestsPerHost = MEDIA_MAX_REQUESTS_PER_HOST
            })
            .addInterceptor(MediaAuthInterceptor(tokenProvider))
            .build()

    /**
     * Client for the video stream, which is [mediaClient]'s twin in everything but the
     * line that matters: its own [Dispatcher], hence its own budget of in-flight
     * requests.
     *
     * Sharing [mediaClient] meant sharing its eight-per-host allowance with the
     * prefetcher, the thumbnails on screen and the photo the viewer was waiting for.
     * OkHttp counts `maxRequestsPerHost` per dispatcher, so the player's next read could
     * simply queue behind four full-size originals nobody was looking at — on screen that
     * is a video that plays for two seconds, stops, plays again: dropped frames that have
     * nothing to do with the decoder.
     *
     * The connection pool is shared, so this is not a second TLS handshake to the same
     * pinned certificate; only the queue is separate. Reads are allowed twice as long as
     * an image's, because a 4K original over Wi-Fi can leave the socket quiet for a while
     * and a timeout mid-stream costs a full reopen.
     */
    fun videoClient(
        cookieJar: CookieJar,
        tokenProvider: () -> String?,
        trust: FnCertificateTrust,
        pool: ConnectionPool,
    ): OkHttpClient =
        OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .tls(trust)
            .connectionPool(pool)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .dispatcher(Dispatcher().apply {
                maxRequests = VIDEO_MAX_REQUESTS
                // One stream, one or two reads at a time; the rest is headroom for the
                // reopen that follows a seek.
                maxRequestsPerHost = VIDEO_MAX_REQUESTS
            })
            .addInterceptor(MediaAuthInterceptor(tokenProvider))
            .build()

    /**
     * How many media requests may be in flight. The prefetcher itself runs four at a
     * time (see `ImagePrefetcher`), so these leave the rest of the budget to whatever
     * is actually on screen.
     */
    private const val MEDIA_MAX_REQUESTS = 16
    private const val MEDIA_MAX_REQUESTS_PER_HOST = 8

    /** The player's own queue — see [videoClient]. */
    private const val VIDEO_MAX_REQUESTS = 4

    /** The same trust decision on every connection the app makes to the NAS. */
    private fun OkHttpClient.Builder.tls(trust: FnCertificateTrust): OkHttpClient.Builder =
        sslSocketFactory(trust.sslContext().socketFactory, trust.trustManager)
            .hostnameVerifier(trust.hostnameVerifier)
}
