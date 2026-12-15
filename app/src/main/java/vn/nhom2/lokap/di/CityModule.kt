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
import vn.nhom2.lokap.data.city.CityDatabase
import vn.nhom2.lokap.data.city.CityDraftDao
import vn.nhom2.lokap.data.city.FirestoreCityRepository
import vn.nhom2.lokap.domain.city.CityRepository

/** Đợt 4 · Thành phố đổi thay. Room riêng `city.db`, không đổi LokapDatabase. */
@Module
@InstallIn(SingletonComponent::class)
abstract class CityModule {
    @Binds abstract fun city(repo: FirestoreCityRepository): CityRepository

    companion object {
        @Provides
        @Singleton
        fun cityDatabase(@ApplicationContext context: Context): CityDatabase =
            Room.databaseBuilder(context, CityDatabase::class.java, "city.db").build()

        @Provides
        fun cityDrafts(db: CityDatabase): CityDraftDao = db.draftDao()
    }
}
