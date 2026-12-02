package ru.kgcollege.shoulder.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object CalendarSync {
    private data class ExistingEvent(val eventId: Long, val title: String?, val location: String?, val start: Long, val end: Long, val description: String?)
    private const val CALENDAR_NAME = "КГПК"
    private const val ACCOUNT_NAME = "com.malerupt.schedule.local"
    private fun marker(ownerKey: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(ownerKey.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return "ShoulderSchedule:$digest:Lesson:"
    }
    private val periodTimes = mapOf(
        1 to (LocalTime.of(8, 30) to LocalTime.of(9, 50)),
        2 to (LocalTime.of(10, 0) to LocalTime.of(11, 20)),
        3 to (LocalTime.of(11, 40) to LocalTime.of(13, 0)),
        4 to (LocalTime.of(13, 30) to LocalTime.of(14, 50)),
        5 to (LocalTime.of(15, 0) to LocalTime.of(16, 20)),
        7 to (LocalTime.of(16, 30) to LocalTime.of(17, 50)),
        8 to (LocalTime.of(18, 0) to LocalTime.of(19, 20))
    )

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun deleteScheduleCalendar(context: Context): Boolean {
        if (!hasPermission(context)) return false
        val uri = CalendarContract.Calendars.CONTENT_URI
        val ids = context.contentResolver.query(
            uri,
            arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.ACCOUNT_TYPE}=? AND ${CalendarContract.Calendars.ACCOUNT_NAME}=? AND ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME}=?",
            arrayOf(CalendarContract.ACCOUNT_TYPE_LOCAL, ACCOUNT_NAME, CALENDAR_NAME), null
        )?.use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) } }.orEmpty()
        ids.forEach { id -> context.contentResolver.delete(ContentUris.withAppendedId(uri, id), null, null) }
        return true
    }

    fun sync(context: Context, lessons: List<LessonDto>, ownerKey: String): Int {
        check(hasPermission(context)) { "Разрешите доступ к календарю в настройках Android." }
        val resolver = context.contentResolver
        val calendarsUri = CalendarContract.Calendars.CONTENT_URI
        val localAccountType = CalendarContract.ACCOUNT_TYPE_LOCAL
        val calendarId = resolver.query(
            calendarsUri,
            arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.ACCOUNT_TYPE}=? AND ${CalendarContract.Calendars.ACCOUNT_NAME}=? AND ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME}=?",
            arrayOf(localAccountType, ACCOUNT_NAME, CALENDAR_NAME), null
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
            ?: createLocalCalendar(context, calendarsUri, localAccountType)

        val zone = ZoneId.systemDefault()
        val supported = lessons.filter { periodTimes.containsKey(it.number) }
        if (supported.isEmpty()) return 0
        val weekDates = supported.mapNotNull { runCatching { LocalDate.parse(it.date.take(10)) }.getOrNull() }
        val monday = weekDates.minOrNull()?.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)) ?: return 0
        val from = monday.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = monday.plusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
        val eventsUri = CalendarContract.Events.CONTENT_URI
        val ownerMarker = marker(ownerKey)
        val markerLike = "%$ownerMarker%"
        val existing = mutableMapOf<Long, MutableList<ExistingEvent>>()
        resolver.query(
            eventsUri,
            arrayOf(CalendarContract.Events._ID, CalendarContract.Events.DESCRIPTION, CalendarContract.Events.TITLE, CalendarContract.Events.EVENT_LOCATION, CalendarContract.Events.DTSTART, CalendarContract.Events.DTEND),
            "${CalendarContract.Events.CALENDAR_ID}=? AND ${CalendarContract.Events.DTSTART}>=? AND ${CalendarContract.Events.DTSTART}<? AND ${CalendarContract.Events.DESCRIPTION} LIKE ?",
            arrayOf(calendarId.toString(), from.toString(), until.toString(), markerLike), null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val eventId = cursor.getLong(0)
                val description = cursor.getString(1).orEmpty()
                val id = Regex("${Regex.escape(ownerMarker)}(\\d+)").find(description)?.groupValues?.getOrNull(1)?.toLongOrNull()
                if (id != null) existing.getOrPut(id) { mutableListOf() }.add(
                    ExistingEvent(eventId, cursor.getString(2), cursor.getString(3), cursor.getLong(4), cursor.getLong(5), description)
                )
            }
        }

        var count = 0
        supported.distinctBy { it.id }.forEach { lesson ->
            val date = runCatching { LocalDate.parse(lesson.date.take(10)) }.getOrNull() ?: return@forEach
            val times = periodTimes[lesson.number] ?: return@forEach
            val start = date.atTime(times.first).atZone(zone).toInstant().toEpochMilli()
            val end = date.atTime(times.second).atZone(zone).toInstant().toEpochMilli()
            val title = lesson.discipline?.takeUnless { it.equals("None", true) } ?: "Занятие"
            val description = "$ownerMarker${lesson.id}\n${lesson.teachers.joinToString(" · ")}"
            val location = lesson.classrooms.joinToString(", ").ifBlank { lesson.building?.let { "$it корпус" }.orEmpty() }
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, title)
                put(CalendarContract.Events.DESCRIPTION, description)
                put(CalendarContract.Events.EVENT_LOCATION, location)
                put(CalendarContract.Events.DTSTART, start)
                put(CalendarContract.Events.DTEND, end)
                put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
                put(CalendarContract.Events.HAS_ALARM, 0)
            }
            val oldEvents = existing.remove(lesson.id).orEmpty()
            val matchingEvent = oldEvents.firstOrNull { event ->
                event.title == title && event.location.orEmpty() == location && event.start == start && event.end == end && event.description == description
            }
            if (matchingEvent != null) {
                oldEvents.filter { it.eventId != matchingEvent.eventId }.forEach { duplicate ->
                    resolver.delete(ContentUris.withAppendedId(eventsUri, duplicate.eventId), null, null)
                    count++
                }
            } else if (oldEvents.isNotEmpty()) {
                val keep = oldEvents.first()
                resolver.update(ContentUris.withAppendedId(eventsUri, keep.eventId), values, null, null)
                oldEvents.drop(1).forEach { duplicate -> resolver.delete(ContentUris.withAppendedId(eventsUri, duplicate.eventId), null, null) }
                count++
            } else {
                resolver.insert(eventsUri, values)
                count++
            }
        }
        existing.values.flatten().forEach { stale -> resolver.delete(ContentUris.withAppendedId(eventsUri, stale.eventId), null, null); count++ }
        return count
    }

    fun timeLabel(number: Int): String? = periodTimes[number]?.let { (start, end) ->
        val formatter = DateTimeFormatter.ofPattern("HH:mm")
        "${start.format(formatter)}–${end.format(formatter)}"
    }

    private fun createLocalCalendar(context: Context, calendarsUri: android.net.Uri, accountType: String): Long {
        val syncAdapterUri = calendarsUri.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, ACCOUNT_NAME)
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, accountType)
            .build()
        val values = ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, ACCOUNT_NAME)
            put(CalendarContract.Calendars.ACCOUNT_TYPE, accountType)
            put(CalendarContract.Calendars.NAME, "com.malerupt.schedule.kgpk")
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CALENDAR_NAME)
            put(CalendarContract.Calendars.CALENDAR_COLOR, android.graphics.Color.rgb(36, 86, 200))
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, ACCOUNT_NAME)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
            put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, ZoneId.systemDefault().id)
        }
        return context.contentResolver.insert(syncAdapterUri, values)?.lastPathSegment?.toLongOrNull()
            ?: error("Не удалось создать локальный календарь «$CALENDAR_NAME».")
    }
}

