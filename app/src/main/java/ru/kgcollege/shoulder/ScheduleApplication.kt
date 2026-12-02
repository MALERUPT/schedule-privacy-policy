package ru.kgcollege.shoulder

import android.app.Application
import ru.kgcollege.shoulder.data.LocalDatabase
import ru.kgcollege.shoulder.data.ScheduleRepository

class ScheduleApplication : Application() {
    val repository by lazy {
        ScheduleRepository(LocalDatabase.get(this).dao()).also {
            it.offlineMode = getSharedPreferences("shoulder_debug", MODE_PRIVATE).getBoolean("offline_mode", false)
        }
    }
}

