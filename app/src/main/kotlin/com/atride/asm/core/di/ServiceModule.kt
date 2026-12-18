package com.atride.asm.core.di

import com.atride.asm.BuildConfig
import com.atride.asm.data.ai.AiAnalysisService
import com.atride.asm.data.ai.AiConfigStore
import com.atride.asm.data.ai.DeepSeekAiAnalysisService
import com.atride.asm.data.ai.LocalAiAnalysisService
import com.atride.asm.data.decision.AiDecisionEngine
import com.atride.asm.data.decision.DecisionModelClient
import com.atride.asm.data.decision.DecisionStore
import com.atride.asm.data.decision.DeepSeekDecisionModelClient
import com.atride.asm.data.repository.RoomDecisionStore
import com.atride.asm.feature.ledger.ocr.OnDeviceBrokerOcrImporter
import io.ktor.client.HttpClient
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val serviceModule = module {
    single { AiConfigStore(appMetaDao = get(), buildConfigDefaultKey = BuildConfig.DEEPSEEK_API_KEY) }
    single { LocalAiAnalysisService() }
    single<AiAnalysisService> {
        DeepSeekAiAnalysisService(
            httpClientProvider = lazy { get<HttpClient>() },
            configStore = get(),
            stockApiService = get(),
            watchlistDao = get(),
            fallbackService = get()
        )
    }
    single<DecisionModelClient> {
        DeepSeekDecisionModelClient(
            httpClientProvider = lazy { get<HttpClient>() },
            configStore = get()
        )
    }
    single<DecisionStore> { RoomDecisionStore(decisionDao = get()) }
    single {
        AiDecisionEngine(
            stockApiService = get(),
            modelClient = get(),
            decisionStore = get()
        )
    }
    single { OnDeviceBrokerOcrImporter(context = androidContext(), apiService = get()) }
}
