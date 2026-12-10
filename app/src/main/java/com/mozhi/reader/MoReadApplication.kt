package com.mozhi.reader

import android.app.Application
import android.content.res.Configuration
import com.mozhi.reader.core.backup.BackupRestoreBootstrap
import com.mozhi.reader.core.i18n.AppLocales
import com.mozhi.reader.feature.importer.BookTextMaterializeWorker
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class MoReadApplication : Application() {
    override fun onCreate() {
        // 待恢复包必须先于 Hilt component 创建；否则 Room/DataStore 可能已经持有旧文件句柄。
        BackupRestoreBootstrap.applyPending(this)
        // 早于任何经 Application Context 取字符串的组件（Worker、通知、Hilt 单例）。
        AppLocales.applyToApplication(this)
        super.onCreate()
        // 全库维护只在设备空闲时串行执行；首屏只读取当前显示所需的数据。
        BookTextMaterializeWorker.enqueueStartup(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Android 12 及以下系统配置变化会把 Application 资源重置回系统语言。
        AppLocales.applyToApplication(this)
    }
}
