package vn.nhom2.lokap.di

import android.content.Context
import androidx.room.Room
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Singleton
import vn.nhom2.lokap.data.collab.CollabDatabase
import vn.nhom2.lokap.data.collab.RoomTripQueue
import vn.nhom2.lokap.data.collab.TRIP_COVERS_3
import vn.nhom2.lokap.data.collab.TRIP_OUTBOX_2
import vn.nhom2.lokap.domain.collab.TripQueue
import vn.nhom2.lokap.domain.collab.TripPending
import vn.nhom2.lokap.domain.collab.TripTransfer
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import vn.nhom2.lokap.data.collab.FirestoreTripAccount
import vn.nhom2.lokap.data.collab.FirestoreTripRepository
import vn.nhom2.lokap.domain.collab.TripAccount
import vn.nhom2.lokap.domain.collab.TripRepository

@Module
@InstallIn(SingletonComponent::class)
abstract class CollabModule {
    @Binds abstract fun queue(queue: RoomTripQueue): TripQueue
    @Binds abstract fun pending(queue: RoomTripQueue): TripPending

    companion object {
        @Provides @Singleton
        fun database(@ApplicationContext context: Context): CollabDatabase =
            Room.databaseBuilder(context,CollabDatabase::class.java,"collab.db")
                .addMigrations(TRIP_OUTBOX_2,TRIP_COVERS_3).build()

        @Provides fun queueDao(database: CollabDatabase) = database.dao()
    }

    @Binds abstract fun transfer(repo: FirestoreTripRepository): TripTransfer
    @Binds abstract fun account(account: FirestoreTripAccount): TripAccount
    @Binds abstract fun trips(repo: FirestoreTripRepository): TripRepository
}
