package app.slabless.di

import android.content.Context
import app.slabless.BuildConfig
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.remote.PrefixedTcgdexApi
import app.slabless.data.remote.RoutingTcgdexApi
import app.slabless.data.remote.TcgdexApi
import app.slabless.data.remote.TcgdexCatalog
import app.slabless.data.remote.TcgdexLanguages
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    val json = Json {
        ignoreUnknownKeys = true // TCGdex can add fields without breaking us
        explicitNulls = false
    }

    @Provides
    @Singleton
    fun provideOkHttp(@ApplicationContext context: Context): OkHttpClient = createOkHttp(File(context.cacheDir, "http"))

    fun createOkHttp(cacheDir: File?): OkHttpClient = OkHttpClient.Builder()
        .apply { if (cacheDir != null) cache(Cache(cacheDir, 10L * 1024 * 1024)) }
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", "Slabless-Android/${BuildConfig.VERSION_NAME}")
                    .build(),
            )
        }
        .build()

    @Provides
    @Singleton
    fun provideTcgdexApi(client: OkHttpClient): TcgdexApi =
        RoutingTcgdexApi(createTcgdexApi(client, TcgdexApi.BASE_URL), japaneseApi(client))

    @Provides
    @Singleton
    fun provideTcgdexLanguages(client: OkHttpClient, english: TcgdexApi): TcgdexLanguages {
        val others = java.util.concurrent.ConcurrentHashMap<CardLanguage, TcgdexApi>()
        return TcgdexLanguages { language ->
            when {
                language == CardLanguage.ENGLISH -> english
                // its own catalogue: ids stored with "ja@" (TcgdexCatalog)
                language == CardLanguage.JAPANESE -> others.getOrPut(language) { japaneseApi(client) }
                else -> others.getOrPut(language) { createTcgdexApi(client, TcgdexApi.baseUrl(language)) }
            }
        }
    }

    private fun japaneseApi(client: OkHttpClient): TcgdexApi =
        PrefixedTcgdexApi(createTcgdexApi(client, TcgdexApi.baseUrl(CardLanguage.JAPANESE)), TcgdexCatalog.JAPANESE_PREFIX)

    fun createTcgdexApi(client: OkHttpClient, baseUrl: String): TcgdexApi = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(TcgdexApi::class.java)
}
