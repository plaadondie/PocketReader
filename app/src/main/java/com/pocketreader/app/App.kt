package com.pocketreader.app

import android.app.Application
import com.pocketreader.app.data.AppContainer

/** 全局容器：数据库 / 仓库 / 翻译服务 / 设置 */
class App : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}