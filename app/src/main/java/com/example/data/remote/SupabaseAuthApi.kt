package com.example.data.remote

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query

/**
 * REST contract untuk Supabase Auth (GoTrue). Dipakai sebagai pengganti
 * mekanisme login custom yang sebelumnya compare password plaintext di
 * tabel public.users.
 *
 * Endpoint reference: https://supabase.com/docs/reference/javascript/auth-api
 *
 * Catatan: SupabaseAuthApi pakai Retrofit instance terpisah dari SupabaseApi
 * supaya header Authorization tidak kena overwrite oleh interceptor JWT — di
 * sini kita selalu pakai publishable key (sesuai spec GoTrue) untuk endpoint
 * signup & token, sedangkan endpoint logout butuh Bearer JWT user.
 *
 * DTO di bawah TIDAK pakai @JsonClass(generateAdapter=true) — Moshi KSP
 * codegen tidak support Map<String, Any?> value type. Sebagai gantinya, di
 * SupabaseClient kita pakai KotlinJsonAdapterFactory (reflection-based)
 * yang sudah handle ini otomatis.
 */
interface SupabaseAuthApi {

    @POST("auth/v1/signup")
    suspend fun signUp(
        @Body request: SignUpRequest,
        @Header("apikey") apiKey: String,
        @Header("Content-Type") contentType: String = "application/json"
    ): AuthSession

    @POST("auth/v1/token")
    suspend fun signInWithPassword(
        @Query("grant_type") grantType: String = "password",
        @Body request: PasswordGrantRequest,
        @Header("apikey") apiKey: String,
        @Header("Content-Type") contentType: String = "application/json"
    ): AuthSession

    @POST("auth/v1/token")
    suspend fun refreshSession(
        @Query("grant_type") grantType: String = "refresh_token",
        @Body request: RefreshTokenRequest,
        @Header("apikey") apiKey: String,
        @Header("Content-Type") contentType: String = "application/json"
    ): AuthSession

    @POST("auth/v1/logout")
    suspend fun signOut(
        @Header("apikey") apiKey: String,
        @Header("Authorization") bearer: String
    )

    @POST("auth/v1/recover")
    suspend fun requestPasswordReset(
        @Body request: RecoverRequest,
        @Header("apikey") apiKey: String,
        @Header("Content-Type") contentType: String = "application/json"
    )

    @GET("auth/v1/user")
    suspend fun getCurrentUser(
        @Header("apikey") apiKey: String,
        @Header("Authorization") bearer: String
    ): AuthUser
}

data class SignUpRequest(
    val email: String,
    val password: String,
    val data: Map<String, String>? = null
)

data class PasswordGrantRequest(
    val email: String,
    val password: String
)

data class RefreshTokenRequest(
    val refresh_token: String
)

data class RecoverRequest(
    val email: String
)

data class AuthSession(
    val access_token: String? = null,
    val refresh_token: String? = null,
    val expires_in: Long? = null,
    val token_type: String? = null,
    val user: AuthUser? = null
)

data class AuthUser(
    val id: String = "",
    val email: String? = null
)
