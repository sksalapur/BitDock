package com.bitdock.app.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import com.bitdock.app.domain.audio.AudioEngine
import com.bitdock.app.domain.repository.MetadataReader
import com.bitdock.app.domain.repository.SafStorageRepository
import com.bitdock.app.domain.usecase.BatchRenameDapUseCase
import com.bitdock.app.domain.usecase.BuildSyncPlanUseCase
import com.bitdock.app.domain.usecase.CompareAudioQualityUseCase
import com.bitdock.app.domain.usecase.FormatTrackNameUseCase
import com.bitdock.app.domain.usecase.ScanCorruptAudioUseCase
import com.bitdock.app.domain.usecase.SyncPlaylistsUseCase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

private val Context.bitDockDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bitdock_settings"
)

/**
 * Single-threaded dispatcher shared across all SAF, MetadataRetriever, and FFmpeg USB OTG I/O
 * so budget USB 2.0 DAP SD cards never suffer from concurrent stream contention.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class UsbIoDispatcher

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    @UsbIoDispatcher
    fun provideUsbIoDispatcher(): CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    @Provides
    @Singleton
    fun providePreferencesDataStore(
        @ApplicationContext context: Context
    ): DataStore<Preferences> = context.bitDockDataStore

    @Provides
    @Singleton
    fun provideFormatTrackNameUseCase(): FormatTrackNameUseCase = FormatTrackNameUseCase()

    @Provides
    @Singleton
    fun provideCompareAudioQualityUseCase(): CompareAudioQualityUseCase =
        CompareAudioQualityUseCase()

    @Provides
    @Singleton
    fun provideBuildSyncPlanUseCase(
        safStorageRepository: SafStorageRepository,
        metadataReader: MetadataReader,
        formatTrackNameUseCase: FormatTrackNameUseCase,
        audioEngine: AudioEngine,
        compareAudioQualityUseCase: CompareAudioQualityUseCase
    ): BuildSyncPlanUseCase = BuildSyncPlanUseCase(
        safStorage = safStorageRepository,
        metadataReader = metadataReader,
        formatTrackNameUseCase = formatTrackNameUseCase,
        audioEngine = audioEngine,
        compareAudioQualityUseCase = compareAudioQualityUseCase
    )

    @Provides
    @Singleton
    fun provideSyncPlaylistsUseCase(
        safStorageRepository: SafStorageRepository,
        audioEngine: AudioEngine
    ): SyncPlaylistsUseCase = SyncPlaylistsUseCase(
        safStorage = safStorageRepository,
        audioEngine = audioEngine
    )

    @Provides
    @Singleton
    fun provideScanCorruptAudioUseCase(
        safStorageRepository: SafStorageRepository,
        audioEngine: AudioEngine
    ): ScanCorruptAudioUseCase = ScanCorruptAudioUseCase(
        safStorage = safStorageRepository,
        audioEngine = audioEngine
    )

    @Provides
    @Singleton
    fun provideBatchRenameDapUseCase(
        safStorageRepository: SafStorageRepository,
        metadataReader: MetadataReader,
        formatTrackNameUseCase: FormatTrackNameUseCase
    ): BatchRenameDapUseCase = BatchRenameDapUseCase(
        safStorage = safStorageRepository,
        metadataReader = metadataReader,
        formatTrackNameUseCase = formatTrackNameUseCase
    )
}
