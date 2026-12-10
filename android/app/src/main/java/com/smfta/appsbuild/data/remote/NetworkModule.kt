package com.smfta.appsbuild.data.remote

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object NetworkModule {
    fun createApi(baseUrl: String): SmftaApiService {
        val logger = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
            redactHeader("Authorization")
            redactHeader("x-api-key")
        }
        val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .addInterceptor(logger)
            .build()

        val trimmedUrl = baseUrl.trim()
        require(trimmedUrl.startsWith("https://", ignoreCase = true)) {
            "Backend URL must use HTTPS. Cleartext HTTP is disabled for security."
        }
        val safeUrl = if (trimmedUrl.endsWith("/")) trimmedUrl else "$trimmedUrl/"
        return Retrofit.Builder()
            .baseUrl(safeUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(SmftaApiService::class.java)
    }
}
