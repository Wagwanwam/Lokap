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
import vn.nhom2.lokap.data.studio.AndroidPress
import vn.nhom2.lokap.data.studio.FirestoreStudio
import vn.nhom2.lokap.data.studio.LocalStudio
import vn.nhom2.lokap.data.studio.StudioDatabase
import vn.nhom2.lokap.domain.studio.GroupStudio
import vn.nhom2.lokap.domain.studio.MyStudio
import vn.nhom2.lokap.domain.studio.Press

@Module
@InstallIn(SingletonComponent::class)
abstract class StudioModule {
    @Binds abstract fun mine(studio: LocalStudio): MyStudio
    @Binds abstract fun group(studio: FirestoreStudio): GroupStudio
    @Binds abstract fun press(press: AndroidPress): Press

    companion object {
        @Provides @Singleton
        fun database(@ApplicationContext context: Context): StudioDatabase =
            Room.databaseBuilder(context,StudioDatabase::class.java,"studio.db").build()

        @Provides fun dao(database: StudioDatabase) = database.dao()
    }
}
