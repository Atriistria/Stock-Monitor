<div align="center">

# StockMonitor · AI 股票盯盘与多策略模拟交易终端

[English](./README.md) | **中文**

[![CI - Test & Build Release](https://github.com/Atriistria/Stock-Monitor/actions/workflows/ci.yml/badge.svg)](https://github.com/Atriistria/Stock-Monitor/actions/workflows/ci.yml)
![Android](https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2%20%2F%202.3-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material3-4285F4?logo=jetpackcompose&logoColor=white)
![Koog Agent](https://img.shields.io/badge/JetBrains%20Koog-1.4.0-000000)

一套面向个人投资者的 **Android 原生金融终端 + 独立 JVM AI Agent 投研模拟后端**。<br/>
主打高可用多源实时行情、A 股公告排雷与应用内原生 PDF 阅读、零写权限 AI 自主选股、多策略同场模拟对照（Arena）、盘后自我复盘闭环，以及基于 Jetpack Macrobenchmark 与 Baseline Profile 的冷启动和帧率工程优化。

</div>

---

## 核心特性

- **极简金融终端与三源容灾专业 K 线**
  - 支持 A 股 / 港股 / 美股实时行情、真实开休市状态、下拉刷新与盘中异动监控；提供分时、5 日、日 K / 周 K / 月 K（含 MA 均线、VOL/MACD/KDJ/RSI 副图指标、手势缩放、十字查价 HUD 与模拟持仓成本参考虚线）。
  - 腾讯财经 + 新浪财经 + 东方财富三源自动回退，规避单一免费接口限流断流。
  - 完整深色 / 浅色双主题持久化、自选股表头排序与置顶、长按快捷操作及自适应平板分栏布局。
- **A 股公告排雷与原生 PDF 阅读器**
  - **巨潮资讯（Cninfo）+ 东方财富**双源拉取近 30 日公司公告，本地 0 Token 确定性划分「致命硬雷 / 负面关注 / 利好催化 / 常规」，支持分类筛选与财报密集窗口提醒。
  - 基于 Android 原生 `PdfRenderer` 在应用内直接分页渲染公告 PDF（支持双击/按钮缩放、LRU 防 OOM 缓存与东财纯文本正文回退），一键携带当前公告标题向 AI 提问解读。
  - 自选列表与模拟持仓默认保持干净，仅在命中高危或负面公告时挂轻量风险角标。
- **AI 自主投研与多策略同场对照（Arena）**
  - 基于 **JetBrains Koog 1.4.0 + DeepSeek** 的多轮工具调用 Agent，内置 **10 个严格只读业务工具**（未复权行情、日 K、技术指标、沪深 300 基准、近 30 日公告排雷、账户持仓、资金买力、历史决策、绩效反馈与策略配置）。
  - 支持多套策略人格（自主探索型 / 保守防守型 / 结构化均衡型）在同一行情、同一费率与同一规则下独立记账、横向对比净值与超额收益，配备滑动查净值曲线与委托/成交多维筛选（方向、状态、已实现盈亏）。
- **市场环境识别 & 持仓健康度诊断（0 Token）**
  - 每日交叉评估沪深 300、上证指数与创业板指趋势评分与 20 日波动率，划分「多头进攻 / 震荡轮动 / 弱势防守 / 极端避险」四档并给出建议总仓位上限。
  - 逐票诊断止损预警、单票集中度、AI 看空未减仓、长期横盘与近 14 日公告风险。
- **真实 A 股物理风控 + 盘后复盘记忆闭环**
  - **AI 零资金/下单写权限**：所有决策必须通过确定性后置校验（防伪造参考价、防未来数据泄漏）再交由独立交易引擎执行，严守 1x 现金、主板 100 股 / 科创板 200 股、T+1、涨跌停/停牌不成交、严格限价击穿、真实滑点与佣金印花税；近 14 日命中立案/退市/停牌核查的致命公告自动硬拦截新建买单（不阻断已有持仓止损卖出）。
  - 无人值守排班：**09:35 开盘撮合 → 10:00 早盘持仓风控（不开新仓）→ 14:30 尾盘主力选股 → 15:10 盘后终局估值与 AI 自我复盘**（同时支持复盘页按需手动「立即复盘」），并将最近一期复盘纪律作为软约束自动注入次日决策上下文。
- **生产级性能工程（`:benchmarks` + Baseline Profile）**
  - 内置独立 `:benchmarks` 模块，覆盖冷启动（TTID/TTFD）、5 Tab 切换、行情/自选列表滚动与 K 线画布拖拽指标测试。
  - 随 Release APK 打包真机实录的 `baseline-prof.txt` 与 `startup-prof.txt` 并启用 DEX 布局优化（APK 内二进制 `baseline.prof` 仅 ~9.5 KB，Android 14 首次冷启提速约 19%）。

---

## 界面预览

> 截图位预留：后续可直接将实机截图放至 `docs/screenshots/`（需在 `.gitignore` 放行对应图片）并替换下方链接。

| 盯盘与市场异动 | 个股 K 线与公告排雷 | 应用内 PDF 阅读 | 模拟交易与多策略复盘 |
| :---: | :---: | :---: | :---: |
| *(待补充截图)* | *(待补充截图)* | *(待补充截图)* | *(待补充截图)* |

---

## 系统架构

```mermaid
flowchart LR
    subgraph Android["Android Client (:app · Compose + Room + Ktor)"]
        UI["盯盘 / 自选 / 模拟 / 监控 / AI"]
        PDF["原生 PdfRenderer 公告阅读器"]
        Repo["行情/公告直连网关 & 本地缓存"]
    end

    subgraph Server["Standalone Agent Server (agent-server · Ktor + Koog + H2)"]
        Sched["DailyMarketScheduler\n09:35 / 10:00 / 14:30 / 15:10"]
        Agents["MarketDiscoveryAgent\nStockResearchAgent\nPortfolioSelfReviewAgent"]
        Tools["10 Read-Only Tools\n(零账户写权限)"]
        Engine["确定性风控 & 模拟撮合引擎\n(T+1 / 涨跌停 / 1x 现金 / 硬雷拦截)"]
        DB[("Embedded H2 SSOT")]
    end

    subgraph External["External APIs"]
        Market["腾讯 / 新浪 / 东方财富 行情"]
        Ann["巨潮资讯 (Cninfo) / 东财公告"]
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
    Agents -->|"仅输出 JSON 决策"| Engine
    Engine <--> DB
```

---

## 技术栈与项目结构

| 模块 | 目录 | 核心技术 |
| :--- | :--- | :--- |
| **Android 客户端** | `app/` | Kotlin 2.2 · Jetpack Compose (Material 3) · MVI · Koin 4 · Ktor 3 · Room 2.8 · Navigation Compose · Baseline Profile + R8 Full Mode（~2.5 MB Release APK） |
| **性能基准模块** | `benchmarks/` | Jetpack Macrobenchmark 1.5 · Baseline Profile Plugin 1.5 · UI Automator 2.4 · 启动与交互帧率基准测试 |
| **独立 AI 服务端** | `agent-server/` | Kotlin 2.3 (JVM 17) · Ktor Server CIO · JetBrains Koog 1.4.0 · Embedded H2（纯 Java，支持 Windows / Linux / 手机 Termux ARM64） |
| **持续集成** | `.github/workflows/ci.yml` | GitHub Actions 双并行流水线（自动跑单测并构建 Release APK 与 `agent-server-all.jar`） |

```text
StockMonitor/
├── app/                         # Android 原生应用模块
│   ├── src/main/kotlin/com/atride/asm/
│   │   ├── core/                # 模型、导航、交易日历、网络网关、确定性指标与公告风控规则
│   │   ├── data/                # Room 数据库、AI 配置存储、业务仓库
│   │   ├── feature/             # monitor / watchlist / detail / simulation / tasks / analysis
│   │   └── ui/                  # Fintech 主题、专业 K 线画布、原生 PDF 弹窗与 Previews
│   ├── src/release/generated/baselineProfiles/ # 真机实录 ART Baseline & Startup Profiles
│   └── src/test/kotlin/         # Android 单元测试
├── benchmarks/                  # Macrobenchmark 与 Baseline Profile 生成模块
│   └── src/main/kotlin/com/atride/asm/benchmarks/
│       ├── BaselineProfileGenerator.kt
│       ├── StartupBenchmark.kt
│       ├── TabSwitchBenchmark.kt
│       ├── FeedAndWatchlistScrollBenchmark.kt
│       └── StockDetailKlineBenchmark.kt
├── agent-server/                # 独立 Gradle 工程（可单文件 JAR 部署到电脑或手机 Termux）
│   ├── src/main/kotlin/com/atride/asm/server/
│   │   ├── agent/               # Koog 选股、个股深度研究、自动复盘与 10 个只读工具
│   │   ├── analytics/           # 市场环境识别、持仓健康度、净值与回撤分析
│   │   ├── domain/              # A 股交易日历（含 2027 节假日）、校验器、公告分类器
│   │   ├── market/              # 三源行情网关 & 双源公告缓存服务
│   │   ├── scheduler/           # 交易日历定时调度器与自主周期编排器
│   │   ├── storage/             # 嵌入式 H2 账本唯一事实源（SSOT）
│   │   └── trading/             # 2026 A 股模拟风控与原子撮合引擎
│   └── src/test/kotlin/         # 核心领域、风控、协议、复盘与闭环单元测试
└── .github/workflows/ci.yml     # GitHub Actions CI 工作流
```

---

## 快速开始

### 环境要求
- **Android 客户端**：JDK 21（Amazon Corretto，见 `gradle/gradle-daemon-jvm.properties`）+ Android Studio（Android SDK 37）
- **Agent 服务端**：JDK 17+（本地开发或手机 Termux `openjdk-17`）

### 1. 启动 Agent 服务端

> 注意：`agent-server` 是独立 Gradle 工程，执行命令时需通过 `-p agent-server` 指定目录。

**本地开发运行：**
```bash
# 可选：通过环境变量提供 DeepSeek Key（也可直接在 App 内「AI → 设置」填写后自动同步给服务端）
export DEEPSEEK_API_KEY="sk-your-key"
./gradlew -p agent-server run
```

**打包单文件 FatJar（适合部署到手机 Termux 或个人服务器）：**
```bash
./gradlew -p agent-server fatJar
java -jar agent-server/build/libs/agent-server-all.jar
```
服务端默认监听 `http://127.0.0.1:8080`，健康检查接口：`GET /health`。

### 2. 编译与运行 Android 客户端

1. 使用 Android Studio 打开仓库根目录，或命令行构建：
   ```bash
   ./gradlew :app:assembleRelease
   ```
   产物输出：`app/build/outputs/apk/release/app-release.apk`。
2. （可选）在根目录 `local.properties` 中配置默认测试 Key（该文件已加入 `.gitignore`，不会提交到仓库）：
   ```properties
   DEEPSEEK_API_KEY=sk-your-key
   ```
   也可在安装后直接打开 App → **「AI」Tab → 右上角设置**，填入 DeepSeek API Key 与服务端地址（手机本地 Termux 填 `http://127.0.0.1:8080`）。

---

## 测试、基准与 CI/CD

```bash
# 运行服务端全部单元测试并打包 FatJar
./gradlew -p agent-server test fatJar

# 运行 Android 单元测试并构建 R8 Release APK（自动内置 Baseline Profile）
./gradlew :app:testDebugUnitTest :app:assembleRelease

# 连接 Android 13+ 真机重新生成 Baseline & Startup Profile
./gradlew :app:generateReleaseBaselineProfile

# 连接真机运行 Macrobenchmark 性能基准测试
./gradlew :benchmarks:connectedBenchmarkReleaseAndroidTest
```

每次推送到 `main` 或发起 Pull Request 时，[GitHub Actions CI](./.github/workflows/ci.yml) 会自动并行运行两端单元测试并构建最新产物，可在仓库 **Actions** 页面的 Artifacts 中直接下载 `stock-monitor-release-apk` 与 `agent-server-all-jar`。

---

## 免责声明

本项目仅供软件工程、AI Agent 架构与 A 股模拟交易规则的技术研究与个人学习使用。项目中所有行情展示、公告分级、持仓诊断、AI 研究结论及模拟盘收益均**不构成任何真实的证券投资建议或收益承诺**。股市有风险，实盘投资请审慎独立决策。
