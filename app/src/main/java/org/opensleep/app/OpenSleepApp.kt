package org.opensleep.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import org.opensleep.app.service.alarm.SleepScheduleManager
import javax.inject.Inject

@HiltAndroidApp
class OpenSleepApp : Application() {
    // Eagerly initialize SleepScheduleManager so debt recalculation hooks are always registered
    @Inject lateinit var sleepScheduleManager: SleepScheduleManager
}
