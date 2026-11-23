package app.slabless.di

import app.slabless.data.prices.PriceRefreshPacing
import app.slabless.data.prices.PriceRefreshRepository
import app.slabless.data.prices.PriceRefreshScheduler
import app.slabless.data.prices.WorkManagerPriceRefreshScheduler
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class PriceModule {
    @Binds
    abstract fun bindScheduler(impl: WorkManagerPriceRefreshScheduler): PriceRefreshScheduler

    companion object {
        @Provides
        @PriceRefreshPacing
        fun providePacing(): Long = PriceRefreshRepository.DEFAULT_PACING_MILLIS
    }
}
