package com.ava.studio.di

import android.content.Context
import androidx.room.Room
import com.ava.studio.data.db.AvaDao
import com.ava.studio.data.db.AvaDatabase
import com.ava.studio.data.repository.RecordingRepositoryImpl
import com.ava.studio.data.repository.TranscriptRepositoryImpl
import com.ava.studio.data.settings.SettingsRepositoryImpl
import com.ava.studio.domain.repository.RecordingRepository
import com.ava.studio.domain.repository.SettingsRepository
import com.ava.studio.domain.repository.TranscriptRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AvaDatabase =
        Room.databaseBuilder(context, AvaDatabase::class.java, "ava_studio.db")
            // Safe schema upgrades only: user data must never be wiped.
            .addMigrations(AvaDatabase.MIGRATION_1_2)
            .build()

    @Provides
    fun provideDao(db: AvaDatabase): AvaDao = db.dao()

    @Provides
    @Singleton
    fun provideRecordingRepository(impl: RecordingRepositoryImpl): RecordingRepository = impl

    @Provides
    @Singleton
    fun provideSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository = impl

    @Provides
    @Singleton
    fun provideTranscriptRepository(impl: TranscriptRepositoryImpl): TranscriptRepository = impl
}
