package app.slabless.di

import app.slabless.data.batch.OwnScanPictureKeeper
import app.slabless.data.batch.ScanPictureKeeper
import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.CardLookupRepository
import app.slabless.data.cards.CoilPictureCheck
import app.slabless.data.cards.PictureCheck
import app.slabless.data.pending.PendingScanScheduler
import app.slabless.data.pending.WorkManagerPendingScanScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class PendingScanModule {
    @Binds
    abstract fun bindScheduler(impl: WorkManagerPendingScanScheduler): PendingScanScheduler

    @Binds
    abstract fun bindCardLookup(impl: CardLookupRepository): CardLookup

    @Binds
    abstract fun bindPictureCheck(impl: CoilPictureCheck): PictureCheck

    @Binds
    abstract fun bindScanPictureKeeper(impl: OwnScanPictureKeeper): ScanPictureKeeper
}
