package com.ava.studio.di

import android.content.Context
import androidx.room.Room
import com.ava.studio.data.db.AvaDao
import com.ava.studio.data.db.AvaDatabase
import com.ava.studio.data.files.AudioFileManager
import com.ava.studio.data.repository.RecordingRepositoryImpl
import com.ava.studio.data.settings.SettingsRepositoryImpl
import com.ava.studio.domain.repository.RecordingRepository
import com.ava.studio.domain.repository.SettingsRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AvaDatabase =
        Room.databaseBuilder(context, AvaDatabase::class.java, "ava_studio.db")
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideDao(db: AvaDatabase): AvaDao = db.dao()

    @Provides
    @Singleton
    fun provideRecordingRepository(impl: RecordingRepositoryImpl): RecordingRepository = impl

    @Provides
    @Singleton
    fun provideSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository = impl

    /**
     * The single physical archive location for user recordings.
     * Internal app storage (survives cache wipes, covered by FileProvider paths).
     */
    @Provides
    @Singleton
    @Named("recordingsArchiveDir")
    fun provideRecordingsArchiveDir(fileManager: AudioFileManager): File =
        fileManager.recordingsDir
}
