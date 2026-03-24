package com.busrider.network

import com.busrider.models.RideEvent
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST

/**
 * Retrofit interface for the ride-events backend.
 *
 * Usage:
 *   val api = APIService.instance
 *   val response = api.postRideEvent(event)
 */
interface APIService {

    /** Report a ride enter/exit event to the backend. */
    @POST("/v1/ride-events")
    suspend fun postRideEvent(@Body event: RideEvent): Response<Unit>

    companion object {
        private const val BASE_URL = "https://api.example.com"

        /** Singleton Retrofit-backed implementation of [APIService]. */
        val instance: APIService by lazy {
            val loggingInterceptor = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BODY
            }

            val client = OkHttpClient.Builder()
                .addInterceptor(loggingInterceptor)
                .build()

            Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(APIService::class.java)
        }
    }
}
