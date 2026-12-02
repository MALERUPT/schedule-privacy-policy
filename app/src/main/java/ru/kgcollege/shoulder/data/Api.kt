package ru.kgcollege.shoulder.data

import com.google.gson.annotations.SerializedName
import ru.kgcollege.shoulder.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

data class TeacherList(@SerializedName("teachers") val teachers: List<String>)
data class GroupList(@SerializedName("groupnames") val groupNames: List<String>)
data class ClassroomDto(val name: String, val building: Int)
data class ClassroomList(val classrooms: List<ClassroomDto>)
data class ScheduleResponse(val schedule: List<LessonDto>)

enum class ScheduleTargetKind { TEACHER, GROUP, CLASSROOM }
data class ScheduleTarget(val kind: ScheduleTargetKind, val name: String, val building: Int? = null) {
    val displayName: String get() = if (kind == ScheduleTargetKind.CLASSROOM) "Кабинет $name · ${building ?: "?"} корпус" else name
    val cacheKey: String get() = when (kind) {
        ScheduleTargetKind.TEACHER -> "teacher:$name"
        ScheduleTargetKind.GROUP -> "group:$name"
        ScheduleTargetKind.CLASSROOM -> "classroom:${building ?: 0}:$name"
    }
}

data class LessonDto(
    val id: Long,
    @SerializedName("groupname") val groupName: String?,
    @SerializedName("dayofweek") val dayOfWeek: Int,
    val date: String,
    val number: Int,
    val discipline: String?,
    val teacher1: String?,
    val teacher2: String?,
    val classroom1: String?,
    val classroom2: String?,
    @SerializedName("schedules_id") val scheduleId: Int,
    val building: Int?
) {
    val isEmpty get() = discipline.isNullOrBlank() || discipline.equals("None", true)
    val teachers get() = listOfNotNull(teacher1.clean(), teacher2.clean()).distinct()
    val classrooms get() = listOfNotNull(classroom1.clean(), classroom2.clean()).distinct()
    private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() && !it.equals("None", true) && !it.equals("null", true) }
}

interface ScheduleService {
    @GET("api/getTeachers") suspend fun teachers(): TeacherList
    @GET("api/getGroupnames") suspend fun groups(): GroupList
    @GET("api/getClassrooms") suspend fun classrooms(@Query("building") building: Int): ClassroomList
    @GET("api/getSchedule/teacher") suspend fun teacherSchedule(@Query("teacher") teacher: String): ScheduleResponse
    @GET("api/getSchedule/group") suspend fun groupSchedule(@Query("groupname") group: String): ScheduleResponse
    @GET("api/getSchedule/classroom") suspend fun classroomSchedule(@Query("classroom") classroom: String, @Query("building") building: Int): ScheduleResponse
}

object ApiClient {
    val service: ScheduleService by lazy {
        val logger = HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC }
        val client = OkHttpClient.Builder().also {
            if (BuildConfig.DEBUG) it.addInterceptor(logger)
        }.build()
        Retrofit.Builder()
            .baseUrl("https://schedule.kg-college.ru/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build().create(ScheduleService::class.java)
    }
}

fun LessonDto.visible(): Boolean = !isEmpty

