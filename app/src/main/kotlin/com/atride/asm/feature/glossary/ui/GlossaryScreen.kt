package com.atride.asm.feature.glossary.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atride.asm.R
import com.atride.asm.core.adaptive.AppWindowInfo
import com.atride.asm.core.adaptive.rememberAppWindowInfo
import com.atride.asm.feature.glossary.data.GlossaryCatalog
import com.atride.asm.feature.glossary.model.GlossaryCategory
import com.atride.asm.feature.glossary.model.GlossaryLevel
import com.atride.asm.feature.glossary.model.GlossaryTerm
import com.atride.asm.ui.DevicePreviews
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.ThemePreviews
import com.atride.asm.ui.component.FintechHairline
import com.atride.asm.ui.component.fintechRowClickable
import com.atride.asm.ui.i18n.isChineseUi
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.BrandPrimaryContainer
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.MarketTagChiNext
import com.atride.asm.ui.theme.MarketTagChiNextBg
import com.atride.asm.ui.theme.MarketTagSh
import com.atride.asm.ui.theme.MarketTagShBg
import com.atride.asm.ui.theme.MarketTagStar
import com.atride.asm.ui.theme.MarketTagStarBg
import com.atride.asm.ui.theme.MarketTagSz
import com.atride.asm.ui.theme.MarketTagSzBg
import com.atride.asm.ui.theme.ScreenTitleStyle
import com.atride.asm.ui.theme.StockNameStyle
import com.atride.asm.ui.theme.WarningAmber
import com.atride.asm.ui.theme.WarningContainer

private val QUICK_SEARCH_IDS = listOf(
    "long_vs_short",
    "day_trading_t",
    "macd_indicator",
    "pe_ratio",
    "max_drawdown",
    "mfe_mae"
)

@Composable
fun GlossaryScreen(
    onBack: () -> Unit,
    onAskAi: (prompt: String) -> Unit
) {
    val windowInfo = rememberAppWindowInfo()
    GlossaryContent(
        windowInfo = windowInfo,
        onBack = onBack,
        onAskAi = onAskAi
    )
}

@Composable
internal fun GlossaryContent(
    windowInfo: AppWindowInfo,
    onBack: () -> Unit,
    onAskAi: (prompt: String) -> Unit,
    initialSelectedTermId: String? = null
) {
    val colors = FintechTheme.colors
    val isChinese = isChineseUi()

    // Tier 3 状态保持：旋转、折叠/展开或调整窗口大小时完整保留搜索词、分类与当前词条
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTermId by rememberSaveable { mutableStateOf(initialSelectedTermId) }

    val selectedCategory = remember(selectedCategoryName) {
        selectedCategoryName?.let { name ->
            GlossaryCategory.entries.firstOrNull { it.name == name }
        }
    }

    val filteredTerms = remember(query, selectedCategory) {
        GlossaryCatalog.search(query = query, category = selectedCategory)
    }

    val selectedTerm = remember(selectedTermId) {
        selectedTermId?.let(GlossaryCatalog::findById)
    }

    // 滚动状态提升至响应式分支外，跨越 600dp 断点时不重置阅读位置
    val listState = rememberLazyListState()
    val detailScrollState = rememberScrollState()

    val isCompactDetailOpen = !windowInfo.canShowTwoPanes && selectedTerm != null

    BackHandler(enabled = isCompactDetailOpen) {
        selectedTermId = null
    }

    val activeDetailTerm = if (windowInfo.canShowTwoPanes) {
        selectedTerm ?: filteredTerms.firstOrNull()
    } else {
        selectedTerm
    }

    LaunchedEffect(activeDetailTerm?.id) {
        detailScrollState.scrollTo(0)
    }

    val onSelectRelatedTerm: (GlossaryTerm) -> Unit = { target ->
        selectedTermId = target.id
        if (selectedCategory != null && target.category != selectedCategory) {
            selectedCategoryName = null
        }
        if (query.isNotBlank()) {
            query = ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .imePadding()
    ) {
        GlossaryTopBar(
            title = if (isCompactDetailOpen) {
                selectedTerm.category.label(isChinese)
            } else {
                tr("投资术语百科", "Market Glossary")
            },
            badgeText = if (isCompactDetailOpen) {
                selectedTerm.badge
            } else if (filteredTerms.size == GlossaryCatalog.allTerms.size) {
                tr("${GlossaryCatalog.allTerms.size} 词", "${GlossaryCatalog.allTerms.size} terms")
            } else {
                "${filteredTerms.size}/${GlossaryCatalog.allTerms.size}"
            },
            onBack = {
                if (isCompactDetailOpen) {
                    selectedTermId = null
                } else {
                    onBack()
                }
            }
        )
        FintechHairline()

        if (!isCompactDetailOpen) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 1200.dp)
                ) {
                    GlossarySearchAndFilterBar(
                        query = query,
                        onQueryChange = { query = it },
                        selectedCategory = selectedCategory,
                        onSelectCategory = { selectedCategoryName = it?.name },
                        isChinese = isChinese,
                        isCompactHeight = windowInfo.isCompactHeight
                    )
                    FintechHairline()
                }
            }
        }

        if (windowInfo.canShowTwoPanes) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopCenter
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 1200.dp)
                        .fillMaxSize()
                ) {
                    GlossaryTermList(
                        terms = filteredTerms,
                        selectedTermId = activeDetailTerm?.id,
                        showChevron = false,
                        isChinese = isChinese,
                        listState = listState,
                        onSelectTerm = { selectedTermId = it.id },
                        onResetFilters = {
                            query = ""
                            selectedCategoryName = null
                        },
                        onQuickPick = onSelectRelatedTerm,
                        modifier = Modifier
                            .weight(0.42f)
                            .fillMaxHeight()
                    )

                    VerticalDivider(
                        thickness = 0.5.dp,
                        color = colors.hairline,
                        modifier = Modifier.fillMaxHeight()
                    )

                    Box(
                        modifier = Modifier
                            .weight(0.58f)
                            .fillMaxHeight()
                    ) {
                        if (activeDetailTerm != null) {
                            GlossaryTermDetailPane(
                                term = activeDetailTerm,
                                isChinese = isChinese,
                                scrollState = detailScrollState,
                                onSelectRelated = onSelectRelatedTerm,
                                onAskAi = { onAskAi(buildGlossaryAiPrompt(activeDetailTerm, isChinese)) }
                            )
                        } else {
                            GlossaryEmptyDetailPlaceholder(isChinese = isChinese)
                        }
                    }
                }
            }
        } else if (selectedTerm != null) {
            GlossaryTermDetailPane(
                term = selectedTerm,
                isChinese = isChinese,
                scrollState = detailScrollState,
                onSelectRelated = onSelectRelatedTerm,
                onAskAi = { onAskAi(buildGlossaryAiPrompt(selectedTerm, isChinese)) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        } else {
            GlossaryTermList(
                terms = filteredTerms,
                selectedTermId = null,
                showChevron = true,
                isChinese = isChinese,
                listState = listState,
                onSelectTerm = { selectedTermId = it.id },
                onResetFilters = {
                    query = ""
                    selectedCategoryName = null
                },
                onQuickPick = onSelectRelatedTerm,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    }
}

@Composable
private fun GlossaryTopBar(
    title: String,
    badgeText: String,
    onBack: () -> Unit
) {
    val colors = FintechTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgCanvas)
            .statusBarsPadding()
            .height(48.dp)
            .padding(start = 6.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
            Icon(
                imageVector = AppIcons.ArrowBack,
                contentDescription = stringResource(R.string.common_back),
                tint = colors.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = title,
            style = ScreenTitleStyle.copy(fontSize = 18.sp),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(colors.bgInteractive)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(4.dp))
                .padding(horizontal = 7.dp, vertical = 3.dp)
        ) {
            Text(
                text = badgeText,
                style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                color = colors.textSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun GlossarySearchAndFilterBar(
    query: String,
    onQueryChange: (String) -> Unit,
    selectedCategory: GlossaryCategory?,
    onSelectCategory: (GlossaryCategory?) -> Unit,
    isChinese: Boolean,
    isCompactHeight: Boolean
) {
    val colors = FintechTheme.colors
    val topPad = if (isCompactHeight) 6.dp else 10.dp
    val bottomPad = if (isCompactHeight) 6.dp else 10.dp
    val gap = if (isCompactHeight) 6.dp else 8.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgCanvas)
            .padding(top = topPad, bottom = bottomPad),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        // 极简暗黑搜索框
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(if (isCompactHeight) 34.dp else 38.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.bgSurface)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = AppIcons.Search,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = tr(
                            "搜术语、代码或口语（如 做T / 做空 / MACD / MFE）",
                            "Search terms, tags or slang (e.g. Short, T+0, MACD, MFE)"
                        ),
                        style = CodeTextStyle.copy(fontSize = 12.5.sp),
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = StockNameStyle.copy(
                        fontSize = 13.5.sp,
                        color = colors.textPrimary
                    ),
                    cursorBrush = SolidColor(BrandPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { onQueryChange("") },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = AppIcons.Close,
                        contentDescription = tr("清空搜索", "Clear search"),
                        tint = colors.textSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        // 8 大类横向切换条
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item(key = "cat_all") {
                GlossaryFilterChip(
                    label = tr("全部", "All"),
                    count = GlossaryCatalog.allTerms.size,
                    selected = selectedCategory == null,
                    accentColor = BrandPrimary,
                    onClick = { onSelectCategory(null) }
                )
            }
            items(GlossaryCategory.entries, key = { it.name }) { category ->
                val accent = categoryAccent(category).first
                GlossaryFilterChip(
                    label = category.shortLabel(isChinese),
                    count = GlossaryCatalog.countByCategory(category),
                    selected = selectedCategory == category,
                    accentColor = accent,
                    onClick = {
                        onSelectCategory(if (selectedCategory == category) null else category)
                    }
                )
            }
        }
    }
}

@Composable
private fun GlossaryFilterChip(
    label: String,
    count: Int,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    val shape = RoundedCornerShape(6.dp)
    val bgColor = if (selected) accentColor.copy(alpha = 0.16f) else colors.bgSurface
    val borderColor = if (selected) accentColor.copy(alpha = 0.7f) else colors.hairline
    val textColor = if (selected) accentColor else colors.textSecondary

    Row(
        modifier = Modifier
            .clip(shape)
            .background(bgColor)
            .border(0.5.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            style = CodeTextStyle.copy(
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = textColor,
            maxLines = 1
        )
        Text(
            text = count.toString(),
            style = CodeTextStyle.copy(fontSize = 10.sp),
            color = if (selected) accentColor.copy(alpha = 0.85f) else colors.textMuted,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlossaryTermList(
    terms: List<GlossaryTerm>,
    selectedTermId: String?,
    showChevron: Boolean,
    isChinese: Boolean,
    listState: LazyListState,
    onSelectTerm: (GlossaryTerm) -> Unit,
    onResetFilters: () -> Unit,
    onQuickPick: (GlossaryTerm) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors

    if (terms.isEmpty()) {
        val quickTerms = remember {
            QUICK_SEARCH_IDS.mapNotNull(GlossaryCatalog::findById)
        }
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 32.dp)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = tr("未找到匹配术语", "No matching terms found"),
                style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary
            )
            Text(
                text = tr(
                    "试试搜索简写（如 MACD、PE、ROE、T+1）或口语（如 做T、做空、打板、割肉）。",
                    "Try badges like MACD, PE, ROE, T+1, or tactics like Short, Swing, Limit-Up."
                ),
                style = CodeTextStyle.copy(fontSize = 12.sp, lineHeight = 18.sp),
                color = colors.textSecondary
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(BrandPrimaryContainer)
                    .border(0.5.dp, BrandPrimary.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                    .clickable(onClick = onResetFilters)
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    text = tr("重置筛选", "Reset Filters"),
                    style = CodeTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    color = BrandPrimary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = tr("高频词条直达", "Popular Terms"),
                style = CodeTextStyle.copy(fontSize = 11.sp),
                color = colors.textMuted
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickTerms.forEach { term ->
                    GlossaryCompactChip(
                        badge = term.badge,
                        label = term.title(isChinese),
                        onClick = { onQuickPick(term) }
                    )
                }
            }
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        items(terms, key = { it.id }) { term ->
            val isSelected = term.id == selectedTermId
            GlossaryTermListRow(
                term = term,
                isSelected = isSelected,
                showChevron = showChevron,
                isChinese = isChinese,
                onClick = { onSelectTerm(term) }
            )
            FintechHairline(modifier = Modifier.padding(horizontal = 16.dp))
        }
        item(key = "bottom_nav_spacer") {
            Spacer(modifier = Modifier.navigationBarsPadding())
        }
    }
}

@Composable
private fun GlossaryTermListRow(
    term: GlossaryTerm,
    isSelected: Boolean,
    showChevron: Boolean,
    isChinese: Boolean,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    val (catFg, catBg) = categoryAccent(term.category)
    val levelColor = levelAccent(term.level)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(if (isSelected) colors.bgInteractive else Color.Transparent)
            .fintechRowClickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelected) {
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .fillMaxHeight()
                    .background(BrandPrimary)
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(
                    start = if (isSelected) 13.5.dp else 16.dp,
                    end = if (showChevron) 8.dp else 16.dp,
                    top = 11.dp,
                    bottom = 11.dp
                ),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(catBg)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = term.badge,
                        style = CodeTextStyle.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = catFg,
                        maxLines = 1
                    )
                }
                Text(
                    text = term.title(isChinese),
                    style = StockNameStyle.copy(
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(levelColor.copy(alpha = 0.14f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = term.level.label(isChinese),
                        style = BadgeTextStyle.copy(fontSize = 9.5.sp),
                        color = levelColor,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = term.oneLiner(isChinese),
                style = CodeTextStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                color = colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showChevron) {
            Icon(
                imageVector = AppIcons.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier
                    .padding(end = 12.dp)
                    .size(16.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlossaryTermDetailPane(
    term: GlossaryTerm,
    isChinese: Boolean,
    scrollState: ScrollState,
    onSelectRelated: (GlossaryTerm) -> Unit,
    onAskAi: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = FintechTheme.colors
    val (catFg, catBg) = categoryAccent(term.category)
    val levelColor = levelAccent(term.level)

    val relatedTerms = remember(term.id) {
        term.relatedIds.mapNotNull(GlossaryCatalog::findById)
    }

    val displayAliases = remember(term.id, isChinese) {
        val mainTitle = term.title(isChinese).lowercase()
        term.aliases
            .filter { it.lowercase() != mainTitle && it.lowercase() != term.badge.lowercase() }
            .take(6)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 头部元数据 + 主副标题
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(catBg)
                        .padding(horizontal = 6.dp, vertical = 2.5.dp)
                ) {
                    Text(
                        text = term.category.label(isChinese),
                        style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                        color = catFg
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(levelColor.copy(alpha = 0.14f))
                        .padding(horizontal = 6.dp, vertical = 2.5.dp)
                ) {
                    Text(
                        text = term.level.label(isChinese),
                        style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                        color = levelColor
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(colors.bgInteractive)
                        .border(0.5.dp, colors.hairline, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.5.dp)
                ) {
                    Text(
                        text = term.badge,
                        style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary
                    )
                }
            }

            Text(
                text = term.title(isChinese),
                style = ScreenTitleStyle.copy(
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = colors.textPrimary
            )

            // 跨语种对照副标题（中文看英文专有词，英文看中文对应词）
            Text(
                text = term.title(!isChinese),
                style = CodeTextStyle.copy(fontSize = 12.sp),
                color = colors.textMuted
            )

            if (displayAliases.isNotEmpty()) {
                Text(
                    text = tr("常见别称 · ", "Also known as · ") + displayAliases.joinToString(" / "),
                    style = CodeTextStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = colors.textMuted
                )
            }
        }

        // 2. 核心定义（左侧 2.5dp 蓝色强调条）
        GlossaryAccentCard(
            title = tr("核心定义", "PLAIN DEFINITION"),
            titleColor = BrandPrimary,
            accentColor = BrandPrimary,
            body = term.oneLiner(isChinese),
            isFormula = false
        )

        // 3. 规则、公式与判读标准
        GlossarySectionCard(
            title = tr("公式与判读标准", "FORMULA & KEY THRESHOLDS"),
            titleColor = colors.textSecondary,
            body = term.formulaOrRule(isChinese),
            isFormula = true
        )

        // 4. 实战案例与本 App 应用
        GlossarySectionCard(
            title = tr("实战举例与本 App 应用", "REAL EXAMPLE & IN-APP USAGE"),
            titleColor = MarketTagSz,
            body = term.exampleAndAppUsage(isChinese),
            isFormula = false
        )

        // 5. 常见误区与避坑（琥珀警示强调）
        GlossaryAccentCard(
            title = tr("常见误区与避坑", "COMMON PITFALLS"),
            titleColor = WarningAmber,
            accentColor = WarningAmber,
            containerColor = WarningContainer.copy(alpha = 0.08f),
            borderColor = WarningAmber.copy(alpha = 0.28f),
            body = term.pitfall(isChinese),
            isFormula = false
        )

        // 6. 关联术语快捷跳转
        if (relatedTerms.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = tr("关联术语（点击跳转）", "RELATED TERMS"),
                    style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textMuted
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    relatedTerms.forEach { rel ->
                        GlossaryCompactChip(
                            badge = rel.badge,
                            label = rel.title(isChinese),
                            onClick = { onSelectRelated(rel) }
                        )
                    }
                }
            }
        }

        // 7. 问 AI 结合实盘深讲 CTA
        Spacer(modifier = Modifier.height(2.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AiAccentContainer)
                .border(0.5.dp, AiAccent.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                .clickable(onClick = onAskAi)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = AppIcons.AutoAwesome,
                contentDescription = null,
                tint = AiAccent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = tr(
                    "问 AI 结合实盘案例深讲「${term.badge}」",
                    "Ask AI for Live Case Studies on ${term.badge}"
                ),
                style = StockNameStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                color = AiAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun GlossaryAccentCard(
    title: String,
    titleColor: Color,
    accentColor: Color,
    body: String,
    isFormula: Boolean,
    containerColor: Color = FintechTheme.colors.bgSurface,
    borderColor: Color = FintechTheme.colors.hairline
) {
    val colors = FintechTheme.colors
    val shape = RoundedCornerShape(8.dp)
    val styledBody = remember(body, colors.textPrimary, colors.bgInteractive) {
        formatGlossaryRichText(
            raw = body,
            boldColor = colors.textPrimary,
            codeBg = colors.bgInteractive,
            codeColor = BrandPrimary
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(shape)
            .background(containerColor)
            .border(0.5.dp, borderColor, shape)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(accentColor)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = title,
                style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                color = titleColor
            )
            Text(
                text = styledBody,
                style = if (isFormula) {
                    CodeTextStyle.copy(fontSize = 13.sp, lineHeight = 20.sp)
                } else {
                    StockNameStyle.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Normal,
                        lineHeight = 21.sp
                    )
                },
                color = colors.textPrimary
            )
        }
    }
}

@Composable
private fun GlossarySectionCard(
    title: String,
    titleColor: Color,
    body: String,
    isFormula: Boolean
) {
    val colors = FintechTheme.colors
    val shape = RoundedCornerShape(8.dp)
    val styledBody = remember(body, colors.textPrimary, colors.bgInteractive) {
        formatGlossaryRichText(
            raw = body,
            boldColor = colors.textPrimary,
            codeBg = colors.bgInteractive,
            codeColor = BrandPrimary
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, shape)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            style = CodeTextStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
            color = titleColor
        )
        Text(
            text = styledBody,
            style = if (isFormula) {
                CodeTextStyle.copy(fontSize = 13.sp, lineHeight = 20.5.sp)
            } else {
                StockNameStyle.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Normal,
                    lineHeight = 21.sp
                )
            },
            color = colors.textPrimary
        )
    }
}

@Composable
private fun GlossaryCompactChip(
    badge: String,
    label: String,
    onClick: () -> Unit
) {
    val colors = FintechTheme.colors
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(colors.bgSurface)
            .border(0.5.dp, colors.hairline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = badge,
            style = CodeTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
            color = BrandPrimary,
            maxLines = 1
        )
        Text(
            text = label,
            style = CodeTextStyle.copy(fontSize = 11.5.sp),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun GlossaryEmptyDetailPlaceholder(isChinese: Boolean) {
    val colors = FintechTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (isChinese) "请在左侧选择一条术语查看详细解析" else "Select a term on the left to inspect details",
            style = CodeTextStyle.copy(fontSize = 12.5.sp),
            color = colors.textMuted
        )
    }
}

private fun categoryAccent(category: GlossaryCategory): Pair<Color, Color> = when (category) {
    GlossaryCategory.MARKET_BASICS -> MarketTagSh to MarketTagShBg
    GlossaryCategory.ASHARE_RULES -> MarketTagStar to MarketTagStarBg
    GlossaryCategory.TRADING_STRATEGIES -> BrandPrimary to BrandPrimaryContainer
    GlossaryCategory.TECHNICALS -> MarketTagSz to MarketTagSzBg
    GlossaryCategory.FUNDAMENTALS -> MarketTagChiNext to MarketTagChiNextBg
    GlossaryCategory.FILINGS_EVENTS -> WarningAmber to WarningContainer
    GlossaryCategory.ASSETS_INSTRUMENTS -> AiAccent to AiAccentContainer
    GlossaryCategory.PORTFOLIO_RISK -> MarketTagSh to MarketTagShBg
}

private fun levelAccent(level: GlossaryLevel): Color = when (level) {
    GlossaryLevel.BEGINNER -> BrandPrimary
    GlossaryLevel.INTERMEDIATE -> WarningAmber
    GlossaryLevel.ADVANCED -> AiAccent
}

private fun buildGlossaryAiPrompt(term: GlossaryTerm, isChinese: Boolean): String = if (isChinese) {
    "请结合近期 A 股真实盘面案例，深入通俗地讲解「${term.titleZh}（${term.badge}）」：" +
        "1）核心逻辑与关键数值怎么看；2）举 1 个具体股票场景演示；3）实战最容易踩的误区与风控要点。"
} else {
    "Explain '${term.titleEn} (${term.badge})' in depth using concrete market examples: " +
        "1) core mechanics and key thresholds; 2) a practical case study; 3) common pitfalls and risk controls."
}

/**
 * 轻量内联富文本解析：将词条正文中的 `**加粗**` 与 `` `代码/指标` `` 渲染为原生样式，避免裸露符号。
 */
internal fun formatGlossaryRichText(
    raw: String,
    boldColor: Color,
    codeBg: Color,
    codeColor: Color
): AnnotatedString = buildAnnotatedString {
    var i = 0
    val n = raw.length
    while (i < n) {
        if (i + 1 < n && raw[i] == '*' && raw[i + 1] == '*') {
            val end = raw.indexOf("**", startIndex = i + 2)
            if (end > i + 2) {
                val startOffset = length
                append(raw.substring(i + 2, end))
                addStyle(
                    SpanStyle(fontWeight = FontWeight.SemiBold, color = boldColor),
                    start = startOffset,
                    end = length
                )
                i = end + 2
                continue
            }
        }
        if (raw[i] == '`') {
            val end = raw.indexOf('`', startIndex = i + 1)
            if (end > i + 1) {
                val startOffset = length
                append(" ")
                append(raw.substring(i + 1, end))
                append(" ")
                addStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        background = codeBg,
                        color = codeColor
                    ),
                    start = startOffset,
                    end = length
                )
                i = end + 1
                continue
            }
        }
        append(raw[i])
        i++
    }
}

@DevicePreviews
@ThemePreviews
@Composable
private fun GlossaryListPreview() {
    StockMonitorAdaptiveThemePreview {
        GlossaryContent(
            windowInfo = rememberAppWindowInfo(),
            onBack = {},
            onAskAi = {}
        )
    }
}

@ThemePreviews
@Composable
private fun GlossaryDetailPreview() {
    StockMonitorAdaptiveThemePreview {
        GlossaryContent(
            windowInfo = rememberAppWindowInfo(),
            onBack = {},
            onAskAi = {},
            initialSelectedTermId = "day_trading_t"
        )
    }
}
