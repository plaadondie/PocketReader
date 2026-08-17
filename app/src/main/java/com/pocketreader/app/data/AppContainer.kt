package com.pocketreader.app.data

import android.content.Context
import com.pocketreader.app.data.db.AppDatabase
import com.pocketreader.app.net.TranslationService
import com.pocketreader.app.settings.SettingsRepo
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** 手工依赖注入容器（避免引入 DI 框架） */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val db: AppDatabase = AppDatabase.build(appContext)
    val settings: SettingsRepo = SettingsRepo(appContext)

    private val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    val books: BookRepository = BookRepository(db, appContext)
    val dictionaries: DictionaryRepository = DictionaryRepository(db, appContext)
    val translator: TranslationService = TranslationService(okHttp, settings)
}