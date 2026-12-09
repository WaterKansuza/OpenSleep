# OpenSleep

Local-first sleep tracking, sleep debt recovery, and circadian scheduling on a single device with zero network dependency for core sleep data.

## Language

**Sleep Session**:
A recorded period of sleep, either an overnight night sleep or a daytime **Power Nap**, containing its timing, sleep stages, nocturnal sound events, and optional morning check-in.
_Avoid_: Sleep entry, sleep log, tracking run.

**Demo Session**:
A synthetic **Sleep Session** generated for previewing hypnograms and layouts; excluded from **Sleep Debt**, **Sleep Insights**, latency estimation, and backups.
_Avoid_: Sample night, fake session, mock data.

**Sleep Record**:
The authoritative history of a person's **Sleep Sessions**, personal sleep profile, and computed **Sleep Debt** snapshots.
_Avoid_: Sleep database, sleep repo, session store.

**Sleep Debt**:
Cumulative 14-day exponentially decayed shortfall between a person's active **Sleep Need** and effective sleep across real **Sleep Sessions**.
_Avoid_: Sleep deficit, fatigue score.

**Sleep Need**:
A person's nightly sleep requirement in minutes, either manually set or auto-calibrated from well-rested natural wakes.
_Avoid_: Target duration, sleep goal.

**Power Nap**:
A short daytime **Sleep Session** with a timed wake-up that credits partial recovery toward **Sleep Debt** without ending **Night Tracking** until the sleeper confirms waking.
_Avoid_: Quick nap, daytime sleep.

**Smart Wake Window**:
A debt-aware time window before a hard alarm deadline during which **Night Tracking** may wake the sleeper early upon detecting light sleep or wakefulness.
_Avoid_: Gentle window, alarm range.

**Night Tracking**:
The live orchestration of an active **Sleep Session** from start through 30-second epoch staging, sound capture, **Smart Wake Window** gating, and finalization.
_Avoid_: Tracking service, recording loop.

**Sleep Sensing**:
Live acquisition of motion, breathing, breath waveform, contactless snooze gestures, nocturnal sound events, and hardware readiness across ultrasonic sonar or passive sensors.
_Avoid_: Sensor wrapper, audio/sonar source.

**Sleep Schedule**:
The unified plan combining weekday/rest-day wake times, custom or debt-adjusted bedtime recommendations, **Bedtime Reminder** timing, and alarms.
_Avoid_: Alarm planner, wake config.

**Bedtime Reminder**:
A pre-sleep notification anchored to the debt-adjusted bedtime (or custom bedtime when set) from the **Sleep Schedule**.
_Avoid_: Sleep alert, wind-down alarm.

**Sleep Insights**:
Non-diagnostic period analytics derived from real **Sleep Sessions**, covering nightly quality metrics, circadian regularity, summary reports, and pattern warnings.
_Avoid_: Sleep stats, health diagnostics.
