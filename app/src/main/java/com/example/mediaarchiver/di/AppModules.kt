package com.example.mediaarchiver.di

import android.content.ContentResolver
import android.content.Context
import android.util.Log
import androidx.room.Room
import androidx.work.WorkManager
import com.example.BuildConfig
import com.example.mediaarchiver.data.db.AppDatabase
import com.example.mediaarchiver.data.db.DownloadDao
import com.example.mediaarchiver.data.source.ArchiveImportAdapter
import com.example.mediaarchiver.data.source.DirectUrlAdapter
import com.example.mediaarchiver.data.source.MediaSourceAdapter
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @Singleton
    fun provideContentResolver(@ApplicationContext context: Context): ContentResolver =
        context.contentResolver

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = false
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val logging = HttpLoggingInterceptor { message ->
            val safeMessage = SIGNED_MEDIA_TOKEN_REGEX.replace(message) { match ->
                "${match.groupValues[1]}[redacted]"
            }
            Log.d("OkHttp", safeMessage)
        }.apply {
            redactHeader("Authorization")
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.HEADERS
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }
        return OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor(logging)
            .build()
    }

    private val SIGNED_MEDIA_TOKEN_REGEX = Regex("""([?&]token=)[^&\s]+""", RegexOption.IGNORE_CASE)

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            AppDatabase.DATABASE_NAME
        ).build()

    @Provides
    fun provideDownloadDao(database: AppDatabase): DownloadDao = database.downloadDao()

    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager =
        WorkManager.getInstance(context)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SourceAdapterModule {

    @Binds
    @IntoSet
    abstract fun bindDirectUrlAdapter(adapter: DirectUrlAdapter): MediaSourceAdapter

    @Binds
    @IntoSet
    abstract fun bindArchiveImportAdapter(adapter: ArchiveImportAdapter): MediaSourceAdapter

    @Binds
    @IntoSet
    abstract fun bindProfileLinkAdapter(
        adapter: com.example.mediaarchiver.data.source.ProfileLinkAdapter
    ): MediaSourceAdapter

    @Binds
    @Singleton
    abstract fun bindWorkScheduler(
        impl: com.example.mediaarchiver.data.queue.WorkManagerDownloadScheduler
    ): com.example.mediaarchiver.data.queue.DownloadWorkScheduler

    @Binds
    @Singleton
    abstract fun bindMediaUriDeleter(
        impl: com.example.mediaarchiver.data.storage.MediaStoreWriter
    ): com.example.mediaarchiver.data.storage.MediaUriDeleter
}
