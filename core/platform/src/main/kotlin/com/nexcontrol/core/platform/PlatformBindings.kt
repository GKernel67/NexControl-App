package com.nexcontrol.core.platform

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class PlatformBindings {
    @Binds abstract fun biometricGate(impl: KeystoreBiometricGate): BiometricGate
}
