package com.atride.asm.core.di

import com.atride.asm.core.network.AgentServerApiClient
import com.atride.asm.core.network.KtorClientProvider
import com.atride.asm.core.network.StockApiService
import com.atride.asm.core.network.StockApiServiceImpl
import io.ktor.client.HttpClient
import org.koin.dsl.module

val networkModule = module {
    single { KtorClientProvider.createClient() }
    // 延迟到 Dispatchers.IO 首次请求时再初始化 HttpClient / SSLContext，避免阻塞首帧主线程
    single<StockApiService> { StockApiServiceImpl(lazy { get<HttpClient>() }) }
    single { AgentServerApiClient(lazy { get<HttpClient>() }, get()) }
}
