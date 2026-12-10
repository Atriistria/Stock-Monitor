<div align="center">

# StockMonitor · AI Stock Terminal & Multi-Strategy Paper Trading System

[中文](./README.md) | **English**

[![CI - Test & Build Release](https://github.com/Atriistria/Stock-Monitor/actions/workflows/ci.yml/badge.svg)](https://github.com/Atriistria/Stock-Monitor/actions/workflows/ci.yml)
![Android](https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2%20%2F%202.3-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material3-4285F4?logo=jetpackcompose&logoColor=white)
![Koog Agent](https://img.shields.io/badge/JetBrains%20Koog-1.4.0-000000)

An **Android native financial terminal + standalone JVM AI Agent research & paper-trading backend** built for individual investors.<br/>
Features multi-source resilient quotes & pro K-line charts, A-share announcement risk radar with a native in-app PDF reader, read-only AI stock research, multi-strategy Arena benchmarking, and a closed-loop post-close self-review system.

</div>

---

## Key Features

- **Minimalist Fintech Terminal & 3-Source Resilient Pro Charts**
  - Real-time A-share, HK-share, and US-share quotes with intraday anomaly feed, 1D/5D intraday trends, and Daily/Weekly/Monthly candlesticks (MA overlays, volume & sub-chart indicators, pinch zoom, and crosshair HUD).
  - Automatic 3-source fallback (**Tencent Finance → Sina Finance → Eastmoney**) to avoid single-source throttling and stream drops.
  - Persistent Light / Dark themes and adaptive tablet split-pane layouts.
- **A-Share Announcement Risk Radar & In-App Native PDF Reader**
  - Dual-source disclosure fetching (**Cninfo official API + Eastmoney fallback**) covering 30-day notices with deterministic 0-token risk classification (`FATAL` / `WARNING` / `POSITIVE` / `NEUTRAL`) and statutory earnings window alerts.
  - Built-in zero-dependency native PDF viewer powered by Android `PdfRenderer` (lazy pagination, 6-page LRU memory cache, double-tap & button zoom, plain-text fallback, and 1-tap **"Ask AI"** with pre-filled notice context).
  - Clean watchlist & positions lists by default—compact risk badges appear only when a stock triggers a `FATAL` or `WARNING` notice.
- **Autonomous AI Research & Multi-Strategy Arena**
  - Multi-turn tool-calling agents built with **JetBrains Koog 1.4.0 + DeepSeek**, equipped with **10 strictly read-only tools** (raw unadjusted quotes, daily bars, technical indicators, CSI 300 benchmark, 30-day announcement radar, positions, buying power, decision history, performance feedback, and strategy config).
  - Run multiple strategy personas (*Autonomous Free* / *Defensive Conservative* / *Structured Balanced*) side by side under identical market data, rules, and fee models to benchmark returns and drawdowns.
- **Market Regime Detection & Portfolio Health Diagnostics (0-Token)**
  - Deterministic cross-index scoring across CSI 300, Shanghai Composite, and ChiNext classifying the market into *Bull Offensive*, *Range Rotation*, *Weak Defensive*, or *Extreme Risk-Off* with suggested position caps.
  - Per-position health scoring covering stop-loss alerts, single-stock concentration, bearish AI signals, stagnant holdings, and 14-day announcement risks.
- **Realistic A-Share Risk Guardrails & Self-Review Memory Loop**
  - **Zero write permissions for AI**: every decision passes deterministic post-validation (anti-hallucination price check & anti-lookahead date gating) before entering the independent paper-trading engine enforcing 1x cash, 100/200-share lot alignment, **T+1**, limit-up/down & suspension blocks, strict limit-order piercing, slippage, and realistic fees/stamp duty. Stocks with 14-day `FATAL` notices (SEC investigation, delisting warning, trading halt check) are hard-blocked from new `BUY` orders while preserving `SELL` stop-loss exits.
  - Unattended daily cadence: **09:35 Open Settlement → 10:00 Morning Holdings-Only Risk Patrol → 14:30 Main Discovery & Rebalance Window → 15:10 Post-Close Valuation & Self-Review**, automatically injecting the latest review's top 3 discipline rules as soft constraints into the next session.

---

## Screenshots

> Placeholder section: drop device screenshots into `docs/screenshots/` (and whitelist image assets in `.gitignore`) when ready.

| Live Monitor & Wire | Stock K-Line & Announcements | In-App PDF Reader | Paper Arena & Self-Review |
| :---: | :---: | :---: | :---: |
| *(Coming soon)* | *(Coming soon)* | *(Coming soon)* | *(Coming soon)* |

---

## Architecture

```mermaid
flowchart LR
    subgraph Android["Android Client (:app · Compose + Room + Ktor)"]
        UI["Monitor / Watchlist / Simulation / Tasks / AI"]
        PDF["Native PdfRenderer Viewer"]
        Repo["Direct Market & Disclosure Client + Local Cache"]
    end

    subgraph Server["Standalone Agent Server (agent-server · Ktor + Koog + H2)"]
        Sched["DailyMarketScheduler\n09:35 / 10:00 / 14:30 / 15:10"]
        Agents["MarketDiscoveryAgent\nStockResearchAgent\nPortfolioSelfReviewAgent"]
        Tools["10 Read-Only Tools\n(Zero Write Access)"]
        Engine["Deterministic Risk & Paper Execution Engine\n(T+1 / Price Limits / 1x Cash / Fatal Notice Guard)"]
        DB[("Embedded H2 SSOT")]
    end

    subgraph External["External APIs"]
        Market["Tencent / Sina / Eastmoney Quotes"]
        Ann["Cninfo / Eastmoney Disclosures"]
        LLM["DeepSeek API (OpenAI-Compatible)"]
    end

    UI <-->|"REST / JSON"| Server
    Repo --> Market
    Repo --> Ann
    PDF --> Ann
    Sched --> Agents
    Agents --> Tools
    Tools --> Market
    Tools --> Ann
    Agents <--> LLM
    Agents -->|"Validated JSON Decisions Only"| Engine
    Engine <--> DB
```

---

## Tech Stack & Project Structure

| Module | Path | Stack |
| :--- | :--- | :--- |
| **Android App** | `app/` | Kotlin 2.2 · Jetpack Compose (Material 3) · MVI · Koin 4 · Ktor 3 · Room 2.8 · Navigation Compose · R8 Full Mode (~2.4 MB Release APK) |
| **Agent Server** | `agent-server/` | Kotlin 2.3 (JVM 17) · Ktor Server CIO · JetBrains Koog 1.4.0 · Embedded H2 (Pure Java — runs on Windows, Linux, and Android Termux ARM64) |
| **CI/CD** | `.github/workflows/ci.yml` | GitHub Actions parallel pipelines for unit testing and Release APK / FatJar packaging |

```text
StockMonitor/
├── app/                         # Android client module
│   ├── src/main/java/com/atride/asm/
│   │   ├── core/                # Models, navigation, network gateways, indicators & risk classifiers
│   │   ├── data/                # Room database, AI config store, repositories
│   │   ├── feature/             # monitor / watchlist / detail / simulation / tasks / analysis
│   │   └── ui/                  # Fintech theme, K-line canvas, native PDF dialog & Compose Previews
│   └── src/test/                # Android unit tests
├── agent-server/                # Standalone Gradle project (single-JAR deployment)
│   ├── src/main/kotlin/com/atride/asm/server/
│   │   ├── agent/               # Koog discovery, deep research, self-review & 10 read-only tools
│   │   ├── analytics/           # Market regime, portfolio health, equity & drawdown analytics
│   │   ├── domain/              # A-share calendar (incl. 2027 holidays), validators & classifiers
│   │   ├── market/              # 3-source market gateway & dual-source announcement radar
│   │   ├── scheduler/           # Trading-calendar scheduler & autonomous cycle coordinator
│   │   ├── storage/             # Embedded H2 ledger single source of truth (SSOT)
│   │   └── trading/             # A-share deterministic risk manager & atomic execution engine
│   └── src/test/                # 48 domain, risk, wire-protocol & lifecycle unit tests
└── .github/workflows/ci.yml     # GitHub Actions CI workflow
```

---

## Quick Start

### Prerequisites
- **Android App**: JDK 21 (Amazon Corretto, matching `gradle/gradle-daemon-jvm.properties`) + Android Studio (Android SDK 37)
- **Agent Server**: JDK 17+ (desktop or Termux `openjdk-17` on Android)

### 1. Run the Agent Server

> Note: `agent-server` is a standalone Gradle project—pass `-p agent-server` when invoking the root wrapper.

**Local development:**
```bash
# Optional: supply DeepSeek key via env var (or configure in App → AI → Settings to sync automatically)
export DEEPSEEK_API_KEY="sk-your-key"
./gradlew -p agent-server run
```

**Build & run standalone FatJar (ideal for Termux or VPS deployment):**
```bash
./gradlew -p agent-server fatJar
java -jar agent-server/build/libs/agent-server-all.jar
```
The server listens on `http://127.0.0.1:8080` by default (`GET /health`).

### 2. Build & Run the Android App

1. Open the repository root in Android Studio, or build from CLI:
   ```bash
   ./gradlew :app:assembleRelease
   ```
   Output APK: `app/build/outputs/apk/release/app-release.apk`.
2. *(Optional)* Add a default key in root `local.properties` (gitignored):
   ```properties
   DEEPSEEK_API_KEY=sk-your-key
   ```
   Or launch the app, open **AI → Settings**, and enter your DeepSeek API Key and server URL (`http://127.0.0.1:8080` for local Termux).

---

## Testing & CI/CD

```bash
# Run all server unit tests and package FatJar
./gradlew -p agent-server test fatJar

# Run Android unit tests and assemble R8 Release APK
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

Every push or pull request to `main` triggers [GitHub Actions CI](./.github/workflows/ci.yml), running both test suites in parallel and publishing downloadable `stock-monitor-release-apk` and `agent-server-all-jar` artifacts under the **Actions** tab.

---

## Disclaimer

This project is intended strictly for software engineering, AI agent architecture research, and paper-trading experimentation. Market data displays, disclosure risk classifications, portfolio health diagnostics, AI research outputs, and simulated trading performance do **not** constitute financial or investment advice. Trade responsibly at your own risk.
