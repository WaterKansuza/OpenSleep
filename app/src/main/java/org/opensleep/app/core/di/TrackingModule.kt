package org.opensleep.app.core.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import org.opensleep.app.service.alarm.AlarmClockPort
import org.opensleep.app.service.alarm.AlarmConfigStore
import org.opensleep.app.service.alarm.AndroidAlarmClockAdapter
import org.opensleep.app.service.alarm.RoomAlarmConfigStore
import org.opensleep.app.service.tracking.AlarmTriggerPort
import org.opensleep.app.service.tracking.AndroidAlarmTriggerAdapter
import org.opensleep.app.service.tracking.AndroidSensorAudioAdapter
import org.opensleep.app.service.tracking.DefaultSleepSensing
import org.opensleep.app.service.tracking.PassiveHardwarePort
import org.opensleep.app.service.tracking.SleepSensing
import org.opensleep.app.service.tracking.SonarHardwarePort
import org.opensleep.app.service.tracking.SonarJniAdapter
import org.opensleep.app.service.tracking.SystemTrackingClock
import org.opensleep.app.service.tracking.TrackingClock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class TrackingModule {

    @Binds
    @Singleton
    abstract fun bindSleepSensing(impl: DefaultSleepSensing): SleepSensing

    @Binds
    @Singleton
    abstract fun bindPassiveHardwarePort(impl: AndroidSensorAudioAdapter): PassiveHardwarePort

    @Binds
    @Singleton
    abstract fun bindSonarHardwarePort(impl: SonarJniAdapter): SonarHardwarePort

    @Binds
    @Singleton
    abstract fun bindAlarmClockPort(impl: AndroidAlarmClockAdapter): AlarmClockPort

    @Binds
    @Singleton
    abstract fun bindAlarmConfigStore(impl: RoomAlarmConfigStore): AlarmConfigStore

    @Binds
    @Singleton
    abstract fun bindTrackingClock(impl: SystemTrackingClock): TrackingClock

    @Binds
    @Singleton
    abstract fun bindAlarmTriggerPort(impl: AndroidAlarmTriggerAdapter): AlarmTriggerPort
}
