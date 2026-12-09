package org.opensleep.app.service.tracking

import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SonarJniAdapter @Inject constructor(
    private val sonarBridge: SonarNativeBridge
) : SonarHardwarePort {
    override val isNativeLoaded: Boolean
        get() = SonarNativeBridge.isNativeLoaded

    override fun startSonar(carrierFreqHz: Double): Boolean = sonarBridge.startSonar(carrierFreqHz)

    override fun stopSonar() = sonarBridge.stopSonar()

    override fun pollMetrics(): NativeSonarFrame = sonarBridge.pollMetrics()
}
