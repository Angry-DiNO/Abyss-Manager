package com.abyss.manager.data.network

import com.google.gson.JsonObject
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.QueryMap

/**
 * Endpoints exactly as listed in the project brief. Every call returns the raw
 * [Response] so that empty bodies (DELETE etc.) and HTTP errors are handled in
 * one place (AbyssRepository.call).
 */
interface AbyssApi {
    @POST("auth/login")
    suspend fun login(@Body body: JsonObject): Response<ResponseBody>

    @GET("v1/about")
    suspend fun about(): Response<ResponseBody>

    @GET("v1/resources")
    suspend fun resources(@QueryMap query: Map<String, String>): Response<ResponseBody>

    @GET("v1/files/{id}")
    suspend fun file(@Path("id") id: String): Response<ResponseBody>

    @PUT("v1/files/{id}")
    suspend fun renameFile(@Path("id") id: String, @Body body: JsonObject): Response<ResponseBody>

    @PATCH("v1/files/{id}")
    suspend fun moveFile(@Path("id") id: String, @Body body: JsonObject): Response<ResponseBody>

    @DELETE("v1/files/{id}")
    suspend fun deleteFile(@Path("id") id: String): Response<ResponseBody>

    @POST("v1/folders")
    suspend fun createFolder(@Body body: JsonObject): Response<ResponseBody>

    @GET("v1/folders/list")
    suspend fun listFolders(@QueryMap query: Map<String, String>): Response<ResponseBody>

    @GET("v1/folders/{id}")
    suspend fun folder(@Path("id") id: String): Response<ResponseBody>

    @PUT("v1/folders/{id}")
    suspend fun renameFolder(@Path("id") id: String, @Body body: JsonObject): Response<ResponseBody>

    @PATCH("v1/folders/{id}")
    suspend fun moveFolder(@Path("id") id: String, @Body body: JsonObject): Response<ResponseBody>

    @DELETE("v1/folders/{id}")
    suspend fun deleteFolder(@Path("id") id: String): Response<ResponseBody>

    @POST("v1/remote/drive/{fileId}")
    suspend fun remoteImport(@Path("fileId") fileId: String): Response<ResponseBody>

    /** Body schema for this endpoint is NOT confirmed by the brief; see README. */
    @POST("v1/remote/drive/{fileId}/folder")
    suspend fun remoteImportToFolder(
        @Path("fileId") fileId: String,
        @Body body: JsonObject,
    ): Response<ResponseBody>

    @GET("v1/subtitles/{id}/list")
    suspend fun subtitles(@Path("id") id: String): Response<ResponseBody>

    @PUT("v1/upload/subtitles/{id}")
    suspend fun uploadSubtitle(
        @Path("id") id: String,
        @Query("language") language: String,
        @Query("filename") filename: String,
        @Body body: RequestBody,
    ): Response<ResponseBody>

    @DELETE("v1/subtitles/{id}")
    suspend fun deleteSubtitle(@Path("id") id: String): Response<ResponseBody>
}
