package com.chronos.reminder.routines.data

import com.chronos.reminder.reminders.data.MessageResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface RoutinesApi {

    @GET("api/routines")
    suspend fun list(@Query("archived") archived: Boolean): Response<RoutinesResponse>

    @GET("api/routines/{id}")
    suspend fun get(@Path("id") id: String): Response<RoutineDto>

    @POST("api/routines")
    suspend fun create(@Body body: RoutineRequest): Response<RoutineDto>

    @PUT("api/routines/{id}")
    suspend fun update(@Path("id") id: String, @Body body: RoutineRequest): Response<RoutineDto>

    @DELETE("api/routines/{id}")
    suspend fun delete(@Path("id") id: String): Response<MessageResponse>

    // action: pause | resume | archive | unarchive
    @POST("api/routines/{id}/{action}")
    suspend fun setState(@Path("id") id: String, @Path("action") action: String): Response<RoutineDto>

    @GET("api/routines/occurrences")
    suspend fun getDay(@Query("from") day: String?): Response<RoutineDayDto>

    // Same endpoint for a whole week or month, 62 days at most
    @GET("api/routines/occurrences")
    suspend fun getRange(@Query("from") from: String, @Query("to") to: String): Response<RoutineDayDto>

    @PUT("api/routines/occurrences")
    suspend fun answer(@Body body: AnswerOccurrenceRequest): Response<RoutineAckDto>

    @POST("api/routines/occurrences/snooze")
    suspend fun snooze(@Body body: SnoozeOccurrenceRequest): Response<RoutineAckDto>

    @POST("api/routines/occurrences/exception")
    suspend fun excuse(@Body body: ExcuseOccurrencesRequest): Response<RoutineAckDto>

    @GET("api/routines/progress")
    suspend fun getProgress(): Response<RoutineProgressDto>

    @GET("api/routines/settings")
    suspend fun getSettings(): Response<RoutineSettingsDto>

    @PUT("api/routines/settings")
    suspend fun saveSettings(@Body body: RoutineSettingsDto): Response<RoutineSettingsDto>

    @PUT("api/routines/pause")
    suspend fun setGlobalPause(@Body body: GlobalPauseRequest): Response<GlobalPauseDto>

    @DELETE("api/routines/pause")
    suspend fun resumeGlobalPause(): Response<GlobalPauseDto>
}
