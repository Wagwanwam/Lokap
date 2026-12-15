package vn.nhom2.lokap.di

import android.content.Context
import androidx.room.Room
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Singleton
import vn.nhom2.lokap.data.collab.CollabDatabase
import vn.nhom2.lokap.data.collab.RoomTripQueue
import vn.nhom2.lokap.domain.collab.TripQueue
import vn.nhom2.lokap.domain.collab.TripPending
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import vn.nhom2.lokap.data.collab.FirestoreTripRepository
import vn.nhom2.lokap.domain.collab.TripRepository

@Module
@InstallIn(SingletonComponent::class)
abstract class CollabModule {
    @Binds abstract fun queue(queue: RoomTripQueue): TripQueue
    @Binds abstract fun pending(queue: RoomTripQueue): TripPending

    companion object {
        @Provides @Singleton
        fun database(@ApplicationContext context: Context): CollabDatabase =
            Room.databaseBuilder(context,CollabDatabase::class.java,"collab.db").build()

        @Provides fun queueDao(database: CollabDatabase) = database.dao()
    }

    @Binds abstract fun trips(repo: FirestoreTripRepository): TripRepository
}
