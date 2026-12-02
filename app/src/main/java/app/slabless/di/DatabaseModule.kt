package app.slabless.di

import android.content.Context
import androidx.room.Room
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.dao.CardDao
import app.slabless.data.db.dao.CardVariantDao
import app.slabless.data.db.dao.CollectionDao
import app.slabless.data.db.dao.PendingScanDao
import app.slabless.data.db.dao.ScanBatchDao
import app.slabless.data.db.dao.PriceHistoryDao
import app.slabless.data.db.dao.SetCardDao
import app.slabless.data.db.dao.SetDao
import app.slabless.data.db.dao.TradeDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): SlablessDatabase =
        Room.databaseBuilder(context, SlablessDatabase::class.java, SlablessDatabase.NAME).build()

    @Provides fun provideCardDao(db: SlablessDatabase): CardDao = db.cardDao()
    @Provides fun provideCardVariantDao(db: SlablessDatabase): CardVariantDao = db.cardVariantDao()
    @Provides fun provideCollectionDao(db: SlablessDatabase): CollectionDao = db.collectionDao()
    @Provides fun providePriceHistoryDao(db: SlablessDatabase): PriceHistoryDao = db.priceHistoryDao()
    @Provides fun provideSetDao(db: SlablessDatabase): SetDao = db.setDao()
    @Provides fun providePendingScanDao(db: SlablessDatabase): PendingScanDao = db.pendingScanDao()
    @Provides fun provideScanBatchDao(db: SlablessDatabase): ScanBatchDao = db.scanBatchDao()
    @Provides fun provideSetCardDao(db: SlablessDatabase): SetCardDao = db.setCardDao()
    @Provides fun provideTradeDao(db: SlablessDatabase): TradeDao = db.tradeDao()

    /** Injected so tests can pin "now"; java.time works on minSdk 26 without desugaring. */
    @Provides fun provideClock(): Clock = Clock.systemDefaultZone()
}
