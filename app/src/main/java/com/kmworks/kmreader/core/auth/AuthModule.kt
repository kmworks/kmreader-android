package com.kmworks.kmreader.core.auth

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AuthModule {
    /** The gate and the screens depend on the interface (faked in JVM tests); the activity attaches to the concrete service. */
    @Binds
    @Singleton
    abstract fun bindDeviceAuthenticator(service: DeviceAuthenticationService): DeviceAuthenticator
}
