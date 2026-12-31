package com.ava.studio.di

import com.ava.studio.data.billing.BillingGate
import com.ava.studio.data.billing.TranscriptionBillingManager
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BillingModule {

    /** پیپلاین تبدیل فقط به قرارداد [BillingGate] وابسته است. */
    @Binds
    @Singleton
    abstract fun bindBillingGate(impl: TranscriptionBillingManager): BillingGate
}
