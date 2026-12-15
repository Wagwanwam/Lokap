package vn.nhom2.lokap.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import vn.nhom2.lokap.data.collab.FirestoreTripRepository
import vn.nhom2.lokap.domain.collab.TripRepository

@Module
@InstallIn(SingletonComponent::class)
abstract class CollabModule {
    @Binds abstract fun trips(repo: FirestoreTripRepository): TripRepository
}
