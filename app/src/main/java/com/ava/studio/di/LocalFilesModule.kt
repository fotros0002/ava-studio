package com.ava.studio.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Qualifier
import javax.inject.Singleton

/** پوشهٔ فایل‌های خصوصی اپ — برای همهٔ DataStoreها؛ در تست JVM با tmp جایگزین می‌شود. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AvaFilesDir

@Module
@InstallIn(SingletonComponent::class)
object LocalFilesModule {

    @Provides
    @Singleton
    @AvaFilesDir
    fun provideFilesDir(@ApplicationContext context: Context): File = context.filesDir
}
