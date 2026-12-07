package com.mozhi.reader.core.di

import com.mozhi.reader.core.diag.ApiCallLogInterceptor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun provideOkHttpClient(apiCallLogInterceptor: ApiCallLogInterceptor): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            // 国内网络常见 AAAA 污染（解析到不可达 IPv6）。Happy Eyeballs 让 IPv4 并行兜底，
            // 否则 connectTimeout 会被不可达地址吃光，永远等不到 IPv4 回退。
            .fastFallback(true)
            // 应用级拦截器：AI 请求诊断日志（设置里默认关闭，关闭时零开销直通）。
            .addInterceptor(apiCallLogInterceptor)
            .build()
}
