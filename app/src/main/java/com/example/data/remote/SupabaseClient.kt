package com.example.data.remote

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.*
import java.util.concurrent.TimeUnit

interface SupabaseApi {
    @POST("rest/v1/{table}")
    suspend fun insert(
        @Path("table") table: String,
        @Body data: Map<String, @JvmSuppressWildcards Any?>,
        @Header("Prefer") prefer: String = "return=representation"
    ): List<Map<String, Any>>

    @POST("rest/v1/{table}")
    suspend fun insertList(
        @Path("table") table: String,
        @Body data: List<Map<String, @JvmSuppressWildcards Any?>>,
        @Header("Prefer") prefer: String = "return=representation"
    ): List<Map<String, Any>>

    @GET("rest/v1/{table}")
    suspend fun query(
        @Path("table") table: String,
        @Query("select") select: String = "*",
        @QueryMap filters: Map<String, String> = emptyMap()
    ): List<Map<String, Any>>

    @PATCH("rest/v1/{table}")
    suspend fun update(
        @Path("table") table: String,
        @Body data: Map<String, @JvmSuppressWildcards Any?>,
        @QueryMap filters: Map<String, String>
    )

    @DELETE("rest/v1/{table}")
    suspend fun delete(
        @Path("table") table: String,
        @QueryMap filters: Map<String, String>
    )
}

object SupabaseClient {
    private const val TAG = "SupabaseClient"

    @Volatile
    private var appContext: Context? = null

    /**
     * Inisialisasi single-shot. Idempoten — aman dipanggil berkali-kali.
     * Wajib dipanggil sebelum [api] atau [authApi] dipakai supaya SessionStore
     * (yang butuh Context) tersedia untuk JWT interceptor.
     */
    fun init(context: Context) {
        if (appContext == null) {
            synchronized(this) {
                if (appContext == null) {
                    appContext = context.applicationContext
                }
            }
        }
    }

    val supabaseUrl: String by lazy {
        try {
            BuildConfig.SUPABASE_URL.trim().removeSuffix("/")
        } catch (e: Throwable) {
            "https://your-project.supabase.co"
        }
    }

    /**
     * Supabase publishable key (format: `sb_publishable_xxx`). Pengganti anon
     * key JWT lama (`eyJhbGci...`) yang sudah deprecated. Aman di-bundle di
     * APK karena akses dikontrol oleh Row Level Security (RLS) — kunci ini
     * tidak punya privilege sendiri, hanya identifikasi tenant.
     */
    val supabasePublishableKey: String by lazy {
        try {
            BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()
        } catch (e: Throwable) {
            "sb_publishable_your_key_placeholder"
        }
    }

    val isConfigured: Boolean
        get() = supabaseUrl.isNotEmpty() &&
                !supabaseUrl.contains("your-project.supabase.co") &&
                supabasePublishableKey.isNotEmpty() &&
                supabasePublishableKey.startsWith("sb_publishable_") &&
                !supabasePublishableKey.contains("your_key_placeholder")

    fun sessionStore(): SessionStore? = appContext?.let { SessionStore.getInstance(it) }

    private val moshi: Moshi by lazy {
        Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    }

    private val logging: HttpLoggingInterceptor by lazy {
        HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.HEADERS
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
            // Redact header sensitif supaya tidak masuk Logcat saat debugging.
            redactHeader("Authorization")
            redactHeader("apikey")
        }
    }

    /**
     * Interceptor untuk REST data: attach JWT user (jika ada session valid),
     * fallback ke anon key. Selalu kirim header `apikey` = anon key (wajib
     * PostgREST/Supabase).
     */
    private val jwtInterceptor: Interceptor = Interceptor { chain ->
        val token = sessionStore()?.accessToken ?: supabasePublishableKey
        val request = chain.request().newBuilder()
            .header("apikey", supabasePublishableKey)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .build()
        chain.proceed(request)
    }

    /**
     * Pada 401, coba sekali refresh JWT pakai refresh_token, lalu retry. Bila
     * refresh gagal/expired, clear session — user akan harus login ulang.
     */
    private val tokenAuthenticator: Authenticator = Authenticator { _, response ->
        if (responseCount(response) >= 2) return@Authenticator null  // sudah retry sekali
        val store = sessionStore() ?: return@Authenticator null
        val refresh = store.refreshToken ?: return@Authenticator null
        val authClient = authApi ?: return@Authenticator null
        val newSession = try {
            runBlocking {
                authClient.refreshSession(
                    request = RefreshTokenRequest(refresh_token = refresh),
                    apiKey = supabasePublishableKey
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Refresh token gagal, clearing session", e)
            store.clear()
            return@Authenticator null
        }
        store.save(newSession)
        val newToken = newSession.access_token ?: return@Authenticator null
        response.request.newBuilder()
            .header("Authorization", "Bearer $newToken")
            .build()
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }

    private val dataHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(logging)
            .addInterceptor(jwtInterceptor)
            .authenticator(tokenAuthenticator)
            .build()
    }

    /**
     * OkHttpClient terpisah untuk endpoint Auth Supabase (/auth/v1/) — TIDAK pakai
     * jwtInterceptor karena auth API menerima credentials lewat parameter
     * (header `apikey` + body) bukan via interceptor JWT.
     *
     * CATATAN: JANGAN tulis path seperti "/auth/v1" + asterisk di dalam KDoc.
     * Kotlin support nested block comment, jadi token "slash-asterisk" di
     * dalam KDoc akan dianggap pembuka nested comment yang butuh penutup
     * sendiri. Akibatnya KDoc tidak tertutup → seluruh kode setelahnya
     * di-skip parser → cascade error "Unresolved reference" + "Unclosed
     * comment at EOF" yang sangat misleading.
     */
    private val authHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(logging)
            .build()
    }

    val api: SupabaseApi? by lazy {
        if (!isConfigured) {
            Log.w(TAG, "Supabase is not configured yet. Running in local-only demo mode.")
            null
        } else {
            try {
                Retrofit.Builder()
                    .baseUrl("$supabaseUrl/")
                    .client(dataHttpClient)
                    .addConverterFactory(MoshiConverterFactory.create(moshi))
                    .build()
                    .create(SupabaseApi::class.java)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize Supabase Retrofit client", e)
                null
            }
        }
    }

    val authApi: SupabaseAuthApi? by lazy {
        if (!isConfigured) {
            Log.w(TAG, "Supabase Auth tidak aktif (config kosong).")
            null
        } else {
            try {
                Retrofit.Builder()
                    .baseUrl("$supabaseUrl/")
                    .client(authHttpClient)
                    .addConverterFactory(MoshiConverterFactory.create(moshi))
                    .build()
                    .create(SupabaseAuthApi::class.java)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize Supabase Auth client", e)
                null
            }
        }
    }
}
