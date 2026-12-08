package com.smartfitness.app.data.remote

import retrofit2.http.Body
import retrofit2.http.POST

data class OllamaOptions(
    val temperature: Float = 0.25f,
    val num_ctx: Int = 4096
)

data class OllamaGenerateRequest(
    val model: String,
    val system: String? = null,
    val prompt: String,
    val stream: Boolean = false,
    val format: String = "json",
    val think: Boolean = false,
    val keep_alive: String = "5m",
    val options: OllamaOptions = OllamaOptions()
)

data class OllamaGenerateResponse(
    val response: String?
)

interface OllamaApi {
    @POST("api/generate")
    suspend fun generate(@Body request: OllamaGenerateRequest): OllamaGenerateResponse
}