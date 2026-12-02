package ru.kgcollege.shoulder.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.withTransaction
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import retrofit2.HttpException
import java.io.IOException
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek

@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: Int = 1,
    val role: String,
    val selectedName: String,
    val onboardingComplete: Boolean = true
)

@Entity(tableName = "saved_groups")
data class SavedGroupEntity(
    @PrimaryKey val name: String,
    val position: Int
)

@Entity(tableName = "cached_weeks", primaryKeys = ["ownerKey", "weekStart"])
data class CachedWeekEntity(
    val ownerKey: String,
    val weekStart: String,
    val payloadJson: String,
    val fetchedAt: Long
)

@Entity(tableName = "history_weeks", primaryKeys = ["ownerKey", "weekStart"])
data class HistoryWeekEntity(
    val ownerKey: String,
    val weekStart: String,
    val payloadJson: String,
    val archivedAt: Long
)

@Entity(tableName = "api_list_cache")
data class ApiListCacheEntity(
    @PrimaryKey val cacheKey: String,
    val payloadJson: String,
    val fetchedAt: Long
)

@Dao
interface LocalDao {
    @Query("SELECT * FROM user_profile WHERE id = 1") fun profile(): Flow<UserProfileEntity?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveProfile(profile: UserProfileEntity)
    @Query("DELETE FROM user_profile") suspend fun clearProfile()
    @Query("SELECT * FROM saved_groups ORDER BY position") fun groups(): Flow<List<SavedGroupEntity>>
    @Query("SELECT * FROM saved_groups ORDER BY position") suspend fun groupList(): List<SavedGroupEntity>
    @Query("DELETE FROM saved_groups") suspend fun clearGroups()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertGroups(groups: List<SavedGroupEntity>)
    @Query("SELECT * FROM cached_weeks WHERE ownerKey = :owner ORDER BY weekStart DESC LIMIT 1") suspend fun latestCachedWeek(owner: String): CachedWeekEntity?
    @Query("SELECT * FROM cached_weeks ORDER BY weekStart") suspend fun allCachedWeeks(): List<CachedWeekEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveCachedWeek(week: CachedWeekEntity)
    @Query("DELETE FROM cached_weeks") suspend fun clearCachedWeeks()
    @Query("SELECT * FROM history_weeks WHERE ownerKey = :owner ORDER BY weekStart DESC") fun history(owner: String): Flow<List<HistoryWeekEntity>>
    @Query("SELECT * FROM history_weeks ORDER BY weekStart") suspend fun allHistory(): List<HistoryWeekEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveHistory(week: HistoryWeekEntity)
    @Query("DELETE FROM history_weeks") suspend fun clearHistory()
    @Query("DELETE FROM history_weeks WHERE weekStart < :cutoff") suspend fun pruneHistory(cutoff: String)
    @Query("SELECT * FROM api_list_cache WHERE cacheKey = :key") suspend fun apiList(key: String): ApiListCacheEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveApiList(cache: ApiListCacheEntity)
    @Query("DELETE FROM api_list_cache") suspend fun clearApiLists()
}

@Database(entities = [UserProfileEntity::class, SavedGroupEntity::class, CachedWeekEntity::class, HistoryWeekEntity::class, ApiListCacheEntity::class], version = 3, exportSchema = false)
abstract class LocalDatabase : RoomDatabase() {
    abstract fun dao(): LocalDao
    companion object {
        @Volatile private var instance: LocalDatabase? = null
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS cached_weeks (ownerKey TEXT NOT NULL, weekStart TEXT NOT NULL, payloadJson TEXT NOT NULL, fetchedAt INTEGER NOT NULL, PRIMARY KEY(ownerKey, weekStart))")
                db.execSQL("CREATE TABLE IF NOT EXISTS history_weeks (ownerKey TEXT NOT NULL, weekStart TEXT NOT NULL, payloadJson TEXT NOT NULL, archivedAt INTEGER NOT NULL, PRIMARY KEY(ownerKey, weekStart))")
            }
        }
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS api_list_cache (cacheKey TEXT NOT NULL PRIMARY KEY, payloadJson TEXT NOT NULL, fetchedAt INTEGER NOT NULL)")
            }
        }
        fun get(context: Context): LocalDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context, LocalDatabase::class.java, "shoulder.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { instance = it }
        }
    }
}

class ScheduleRepository(private val dao: LocalDao, private val api: ScheduleService = ApiClient.service) {
    private companion object {
        const val MAX_API_ATTEMPTS = 5
        const val RETRY_DELAY_BASE_MS = 500L
    }

    private val gson = Gson()
    private val lessonsType = object : TypeToken<List<LessonDto>>() {}.type
    private val stringsType = object : TypeToken<List<String>>() {}.type
    private val classroomsType = object : TypeToken<List<ClassroomDto>>() {}.type
    @Volatile var offlineMode: Boolean = false
    val profile = dao.profile()
    val groups = dao.groups()
    suspend fun teachers(): List<String> = cachedList("teachers", stringsType) { apiRequest { api.teachers().teachers } }
    suspend fun availableGroups(): List<String> = cachedList("groups", stringsType) {
        apiRequest { api.groups().groupNames.filterNot { it.equals("Дисциплина/МДК", true) } }
    }
    suspend fun classrooms(building: Int): List<ClassroomDto> = cachedList("classrooms:$building", classroomsType) { apiRequest { api.classrooms(building).classrooms } }
    private suspend fun <T> cachedList(key: String, type: java.lang.reflect.Type, request: suspend () -> T): T {
        if (offlineMode) return readList(key, type) ?: throw java.io.IOException("В локальной базе нет сохранённого списка «$key».")
        return try {
            request().also { value -> dao.saveApiList(ApiListCacheEntity(key, gson.toJson(value), System.currentTimeMillis())) }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            readList(key, type) ?: throw error
        }
    }
    private suspend fun <T> apiRequest(request: suspend () -> T): T {
        var lastError: Exception? = null
        repeat(MAX_API_ATTEMPTS) { attemptIndex ->
            try {
                return request()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                lastError = error
                if (attemptIndex == MAX_API_ATTEMPTS - 1 || !error.isRetryableApiFailure()) throw error
                delay(RETRY_DELAY_BASE_MS * (1L shl attemptIndex))
            }
        }
        throw lastError ?: IOException("API request failed without an exception")
    }
    private fun Exception.isRetryableApiFailure(): Boolean = when (this) {
        is IOException, is JsonParseException -> true
        is HttpException -> code() == 408 || code() == 429 || code() in 500..599
        else -> false
    }
    private suspend fun <T> readList(key: String, type: java.lang.reflect.Type): T? =
        dao.apiList(key)?.let { gson.fromJson<T>(it.payloadJson, type) }
    suspend fun lessons(profile: UserProfileEntity, group: String? = null): List<LessonDto> {
        val owner = ownerKey(profile, group)
        return loadAndCache(owner) {
            if (group != null) api.groupSchedule(group).schedule
            else if (profile.role == "Преподаватель") api.teacherSchedule(profile.selectedName).schedule
            else api.groupSchedule(profile.selectedName).schedule
        }
    }
    suspend fun searchLessons(target: ScheduleTarget): List<LessonDto> = loadAndCache(target.cacheKey) {
        when (target.kind) {
            ScheduleTargetKind.TEACHER -> api.teacherSchedule(target.name).schedule
            ScheduleTargetKind.GROUP -> api.groupSchedule(target.name).schedule
            ScheduleTargetKind.CLASSROOM -> api.classroomSchedule(target.name, target.building ?: error("Не выбран корпус")).schedule
        }
    }
    private suspend fun loadAndCache(owner: String, request: suspend () -> List<LessonDto>): List<LessonDto> {
        archiveExpiredWeeks()
        return try {
            if (offlineMode) throw java.io.IOException("Offline debug mode is active.")
            val clean = apiRequest(request).filter { it.visible() }.sortedWith(compareBy<LessonDto> { it.date }.thenBy { it.number })
            clean.groupBy { weekStart(it.date) }.forEach { (week, items) ->
                dao.saveCachedWeek(CachedWeekEntity(owner, week, gson.toJson(items), System.currentTimeMillis()))
            }
            archiveExpiredWeeks()
            clean
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            val cached = dao.latestCachedWeek(owner) ?: throw error
            gson.fromJson<List<LessonDto>>(cached.payloadJson, lessonsType).orEmpty()
        }
    }
    fun ownerKey(profile: UserProfileEntity): String = "profile:${profile.role}:${profile.selectedName}"
    fun ownerKey(profile: UserProfileEntity, group: String?): String = group?.let { "group:$it" } ?: ownerKey(profile)
    fun ownerKey(target: ScheduleTarget): String = target.cacheKey
    fun history(ownerKey: String) = dao.history(ownerKey)
    fun historyLessons(week: HistoryWeekEntity): List<LessonDto> = gson.fromJson<List<LessonDto>>(week.payloadJson, lessonsType).orEmpty()
    suspend fun archiveExpiredWeeks() {
        val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
        dao.allCachedWeeks().filter { it.weekStart < monday }.forEach { cached ->
            dao.saveHistory(HistoryWeekEntity(cached.ownerKey, cached.weekStart, cached.payloadJson, System.currentTimeMillis()))
        }
        val cutoff = LocalDate.now().minusYears(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
        dao.pruneHistory(cutoff)
    }
    suspend fun saveProfile(role: String, name: String) = dao.saveProfile(UserProfileEntity(role = role, selectedName = name))
    suspend fun saveGroups(names: List<String>) {
        require(names.size <= 3)
        dao.clearGroups()
        dao.insertGroups(names.distinct().mapIndexed { index, name -> SavedGroupEntity(name, index) })
    }
    suspend fun reset() {
        dao.clearProfile()
        dao.clearGroups()
        dao.clearCachedWeeks()
        dao.clearHistory()
        dao.clearApiLists()
    }

    private fun weekStart(isoDate: String): String = LocalDate.parse(isoDate.take(10))
        .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()
}
