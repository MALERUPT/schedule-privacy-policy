package ru.kgcollege.shoulder

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import ru.kgcollege.shoulder.data.ScheduleRepository
import ru.kgcollege.shoulder.ui.ScheduleApp

val LocalRepository = staticCompositionLocalOf<ScheduleRepository> { error("Repository missing") }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repo = (application as ScheduleApplication).repository
        setContent {
            CompositionLocalProvider(LocalRepository provides repo) {
                MaterialTheme { Surface { ScheduleApp() } }
            }
        }
    }
}

