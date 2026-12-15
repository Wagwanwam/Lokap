package vn.nhom2.lokap.di

import android.content.Context
import androidx.room.Room
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import vn.nhom2.lokap.data.twinshot.FirestoreTwinJournalReader
import vn.nhom2.lokap.data.twinshot.FirestoreTwinPairCloser
import vn.nhom2.lokap.data.twinshot.FirestoreTwinShotRepository
import vn.nhom2.lokap.data.twinshot.TwinPendingDao
import vn.nhom2.lokap.data.twinshot.TwinPrefDao
import vn.nhom2.lokap.data.twinshot.TwinReminderDao
import vn.nhom2.lokap.data.twinshot.TwinSentDao
import vn.nhom2.lokap.data.twinshot.TwinShotDatabase
import vn.nhom2.lokap.data.twinshot.WorkManagerTwinReminderScheduler
import vn.nhom2.lokap.domain.twinshot.TwinJournalReader
import vn.nhom2.lokap.domain.twinshot.TwinPairCloser
import vn.nhom2.lokap.domain.twinshot.TwinReminderScheduler
import vn.nhom2.lokap.domain.twinshot.TwinShotRepository

/** Đợt 5 · TwinShot. Room riêng `twinshot.db`. WallClock/ElapsedClock dùng lại của CityModule, không provide lại. */
@Module
@InstallIn(SingletonComponent::class)
abstract class TwinShotModule {
    @Binds abstract fun repo(impl: FirestoreTwinShotRepository): TwinShotRepository
    @Binds abstract fun reminders(impl: WorkManagerTwinReminderScheduler): TwinReminderScheduler
    @Binds abstract fun closer(impl: FirestoreTwinPairCloser): TwinPairCloser
    @Binds abstract fun journal(impl: FirestoreTwinJournalReader): TwinJournalReader

    companion object {
        @Provides @Singleton
        fun twinShotDatabase(@ApplicationContext context: Context): TwinShotDatabase =
            Room.databaseBuilder(context, TwinShotDatabase::class.java, "twinshot.db").build()
        @Provides fun twinPending(db: TwinShotDatabase): TwinPendingDao = db.pendingDao()
        @Provides fun twinSent(db: TwinShotDatabase): TwinSentDao = db.sentDao()
        @Provides fun twinPrefs(db: TwinShotDatabase): TwinPrefDao = db.prefDao()
        @Provides fun twinReminderRows(db: TwinShotDatabase): TwinReminderDao = db.reminderDao()
    }
}
