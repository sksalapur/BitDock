package com.bitdock.app.di

import com.bitdock.app.data.audio.FfmpegAudioEngine
import com.bitdock.app.data.logs.JsonSyncLogRepository
import com.bitdock.app.data.metadata.AndroidMetadataReader
import com.bitdock.app.data.preferences.DataStoreSettingsRepository
import com.bitdock.app.data.storage.AndroidSafStorageRepository
import com.bitdock.app.data.usb.AndroidUsbDeviceRepository
import com.bitdock.app.domain.audio.AudioEngine
import com.bitdock.app.domain.repository.MetadataReader
import com.bitdock.app.domain.repository.SafStorageRepository
import com.bitdock.app.domain.repository.SettingsRepository
import com.bitdock.app.domain.repository.SyncController
import com.bitdock.app.domain.repository.SyncLogRepository
import com.bitdock.app.domain.repository.UsbDeviceRepository
import com.bitdock.app.service.AndroidSyncController
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(
        impl: DataStoreSettingsRepository
    ): SettingsRepository

    @Binds
    @Singleton
    abstract fun bindSafStorageRepository(
        impl: AndroidSafStorageRepository
    ): SafStorageRepository

    @Binds
    @Singleton
    abstract fun bindMetadataReader(
        impl: AndroidMetadataReader
    ): MetadataReader

    @Binds
    @Singleton
    abstract fun bindUsbDeviceRepository(
        impl: AndroidUsbDeviceRepository
    ): UsbDeviceRepository

    @Binds
    @Singleton
    abstract fun bindSyncController(
        impl: AndroidSyncController
    ): SyncController

    @Binds
    @Singleton
    abstract fun bindAudioEngine(
        impl: FfmpegAudioEngine
    ): AudioEngine

    @Binds
    @Singleton
    abstract fun bindSyncLogRepository(
        impl: JsonSyncLogRepository
    ): SyncLogRepository
}
