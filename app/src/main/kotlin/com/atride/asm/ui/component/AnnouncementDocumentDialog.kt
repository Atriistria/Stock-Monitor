package com.atride.asm.ui.component

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.atride.asm.core.model.AnnouncementDocumentContent
import com.atride.asm.core.model.StockAnnouncementItem
import com.atride.asm.ui.ComponentThemePreviews
import com.atride.asm.ui.PreviewFixtures
import com.atride.asm.ui.StockMonitorAdaptiveThemePreview
import com.atride.asm.ui.i18n.isChineseUi
import com.atride.asm.ui.i18n.tr
import com.atride.asm.ui.i18n.trRuntime
import com.atride.asm.ui.theme.AiAccent
import com.atride.asm.ui.theme.AiAccentContainer
import com.atride.asm.ui.theme.AppIcons
import com.atride.asm.ui.theme.BadgeTextStyle
import com.atride.asm.ui.theme.BrandPrimary
import com.atride.asm.ui.theme.CodeTextStyle
import com.atride.asm.ui.theme.FintechTheme
import com.atride.asm.ui.theme.NumericStyle
import com.atride.asm.ui.theme.StockNameStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * 应用内原生公告原文与 PDF 阅读器：
 * - 零第三方库依赖：基于 Android 系统原生 [PdfRenderer] 懒渲染分页，带 LRU 缓存防止长年报 OOM；
 * - 支持双击缩放与底部缩放栏（100% / 140% / 180% / 220%），放大后支持水平平移 + 垂直翻页零冲突；
 * - 东财纯文本公告采用可选中复制排版；顶部保留「问 AI」直达与「外链」备用入口。
 */
@Composable
fun AnnouncementDocumentDialog(
    item: StockAnnouncementItem,
    content: AnnouncementDocumentContent?,
    isLoading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onAskAi: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = FintechTheme.colors
    var totalPages by remember(item.id, content) { mutableIntStateOf(0) }

    val openExternally: () -> Unit = {
        val targetUrl = when (content) {
            is AnnouncementDocumentContent.PdfFile -> content.resolvedUrl
            is AnnouncementDocumentContent.PlainText -> content.resolvedUrl
            null -> item.detailUrl
        }
        if (targetUrl.isNotBlank()) {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
            }.onFailure {
                Toast.makeText(context, trRuntime("未找到可用浏览器打开链接", "No browser app found to open link"), Toast.LENGTH_SHORT).show()
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bgCanvas)
        ) {
            // 顶部阅读工具栏
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgCanvas)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(start = 4.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = AppIcons.ArrowBack,
                            contentDescription = tr("返回", "Back"),
                            tint = colors.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = item.title,
                            style = StockNameStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val isChinese = isChineseUi()
                        val meta = buildString {
                            append(item.publishDate)
                            if (item.sourceName.isNotBlank()) append(" · ${item.sourceName}")
                            if (totalPages > 0) append(if (isChinese) " · 共 $totalPages 页" else " · $totalPages pages")
                            else if (content is AnnouncementDocumentContent.PlainText) append(if (isChinese) " · 正文" else " · Text")
                        }
                        Text(
                            text = meta,
                            style = CodeTextStyle.copy(fontSize = 10.sp),
                            color = colors.textMuted,
                            maxLines = 1
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(AiAccentContainer)
                            .border(0.5.dp, AiAccent.copy(alpha = 0.4f), RoundedCornerShape(5.dp))
                            .clickable(onClick = onAskAi)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = tr("问 AI", "Ask AI"),
                            style = BadgeTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            color = AiAccent
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(colors.bgSurface)
                            .border(0.5.dp, colors.hairline, RoundedCornerShape(5.dp))
                            .clickable(onClick = openExternally)
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = tr("外链", "Web"),
                            style = BadgeTextStyle.copy(fontSize = 10.sp),
                            color = colors.textSecondary
                        )
                    }
                }
                FintechHairline()
            }

            // 正文阅读区域
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    isLoading -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                color = BrandPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = tr("正在加载公告原文...", "Loading filing document…"),
                                style = CodeTextStyle.copy(fontSize = 12.sp),
                                color = colors.textSecondary
                            )
                        }
                    }

                    error != null || content == null -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = error ?: tr("未能加载公告正文", "Failed to load document"),
                                style = NumericStyle.copy(fontSize = 13.sp, lineHeight = 19.sp),
                                color = colors.textSecondary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(BrandPrimary)
                                        .clickable(onClick = onRetry)
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = tr("重试加载", "Retry"),
                                        style = BadgeTextStyle.copy(fontSize = 12.sp),
                                        color = Color.White
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(colors.bgSurface)
                                        .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                                        .clickable(onClick = openExternally)
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = tr("浏览器打开", "Open in Browser"),
                                        style = BadgeTextStyle.copy(fontSize = 12.sp),
                                        color = colors.textPrimary
                                    )
                                }
                            }
                        }
                    }

                    content is AnnouncementDocumentContent.PdfFile -> {
                        NativePdfReaderPane(
                            filePath = content.filePath,
                            onPageCountKnown = { totalPages = it },
                            onOpenExternal = openExternally
                        )
                    }

                    content is AnnouncementDocumentContent.PlainText -> {
                        PlainTextAnnouncementPane(
                            title = content.title.ifBlank { item.title },
                            body = content.body
                        )
                    }
                }
            }
        }
    }
}

private class SafePdfHandle(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer
) {
    val pageCount: Int = renderer.pageCount
    private val lock = Any()
    @Volatile
    private var closed = false
    private val pageCache = LruCache<Int, Bitmap>(6)

    fun renderPageSync(pageIndex: Int, targetWidthPx: Int): Bitmap? {
        if (closed || pageIndex !in 0 until pageCount) return null
        pageCache.get(pageIndex)?.takeIf { !it.isRecycled }?.let { return it }

        synchronized(lock) {
            if (closed) return null
            pageCache.get(pageIndex)?.takeIf { !it.isRecycled }?.let { return it }
            return runCatching {
                renderer.openPage(pageIndex).use { page ->
                    val safeWidth = targetWidthPx.coerceIn(360, 1800)
                    val ratio = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                    val safeHeight = (safeWidth * ratio).roundToInt().coerceIn(200, 4096)
                    val bmp = Bitmap.createBitmap(safeWidth, safeHeight, Bitmap.Config.ARGB_8888)
                    Canvas(bmp).drawColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pageCache.put(pageIndex, bmp)
                    bmp
                }
            }.getOrNull()
        }
    }

    fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            pageCache.evictAll()
            runCatching { renderer.close() }
            runCatching { pfd.close() }
        }
    }
}

@Composable
private fun NativePdfReaderPane(
    filePath: String,
    onPageCountKnown: (Int) -> Unit,
    onOpenExternal: () -> Unit
) {
    val colors = FintechTheme.colors
    val density = LocalDensity.current
    var handle by remember(filePath) { mutableStateOf<SafePdfHandle?>(null) }
    var openError by remember(filePath) { mutableStateOf<String?>(null) }
    var zoomScale by rememberSaveable(filePath) { mutableFloatStateOf(1.0f) }

    LaunchedEffect(filePath) {
        val opened = withContext(Dispatchers.IO) {
            runCatching {
                val file = File(filePath)
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                SafePdfHandle(pfd, renderer)
            }
        }
        opened.onSuccess { h ->
            handle = h
            openError = null
            onPageCountKnown(h.pageCount)
        }.onFailure { err ->
            openError = err.message ?: trRuntime("PDF 渲染器打开失败", "Failed to open PDF renderer")
        }
    }

    DisposableEffect(handle) {
        val current = handle
        onDispose {
            current?.close()
        }
    }

    if (openError != null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Text(
                    text = tr("PDF 渲染失败：$openError", "PDF render failed: $openError"),
                    style = CodeTextStyle.copy(fontSize = 12.sp),
                    color = colors.textSecondary
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.bgSurface)
                        .border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp))
                        .clickable(onClick = onOpenExternal)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = tr("使用外部应用打开", "Open Externally"),
                        style = BadgeTextStyle.copy(fontSize = 12.sp),
                        color = colors.textPrimary
                    )
                }
            }
        }
        return
    }

    val pdf = handle
    if (pdf == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                color = BrandPrimary,
                strokeWidth = 2.dp,
                modifier = Modifier.size(28.dp)
            )
        }
        return
    }

    val listState = rememberLazyListState()
    val horizontalScrollState = rememberScrollState()
    val currentPage by remember(listState, pdf.pageCount) {
        derivedStateOf {
            (listState.firstVisibleItemIndex + 1).coerceIn(1, pdf.pageCount.coerceAtLeast(1))
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgSurface)
    ) {
        val viewportWidthDp = maxWidth
        val renderWidthPx = with(density) {
            (viewportWidthDp.toPx() * 1.45f).roundToInt().coerceIn(720, 1800)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 10.dp, bottom = 76.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(count = pdf.pageCount, key = { it }) { pageIdx ->
                PdfPageCard(
                    pdf = pdf,
                    pageIndex = pageIdx,
                    renderWidthPx = renderWidthPx,
                    pageWidthDp = (viewportWidthDp - 16.dp) * zoomScale,
                    isZoomed = zoomScale > 1.02f,
                    horizontalScrollState = horizontalScrollState,
                    onDoubleTapToggleZoom = {
                        zoomScale = if (zoomScale > 1.05f) 1.0f else 1.75f
                    }
                )
            }
        }

        // 底部浮动页码与缩放控制胶囊
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.bgCanvas.copy(alpha = 0.94f))
                .border(0.5.dp, colors.hairline, RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = tr("第 $currentPage / ${pdf.pageCount} 页", "Page $currentPage / ${pdf.pageCount}"),
                style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = colors.textPrimary
            )

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(12.dp)
                    .background(colors.hairline)
            )

            Text(
                text = "−",
                style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                color = if (zoomScale > 1.01f) colors.textPrimary else colors.textMuted,
                modifier = Modifier
                    .clickable(enabled = zoomScale > 1.01f) {
                        zoomScale = (zoomScale - 0.35f).coerceAtLeast(1.0f)
                    }
                    .padding(horizontal = 4.dp)
            )

            Text(
                text = "${(zoomScale * 100).roundToInt()}%",
                style = CodeTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = BrandPrimary,
                modifier = Modifier
                    .clickable { zoomScale = if (zoomScale > 1.05f) 1.0f else 1.6f }
                    .padding(horizontal = 2.dp)
            )

            Text(
                text = "+",
                style = StockNameStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                color = if (zoomScale < 2.2f) colors.textPrimary else colors.textMuted,
                modifier = Modifier
                    .clickable(enabled = zoomScale < 2.2f) {
                        zoomScale = (zoomScale + 0.35f).coerceAtMost(2.2f)
                    }
                    .padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun PdfPageCard(
    pdf: SafePdfHandle,
    pageIndex: Int,
    renderWidthPx: Int,
    pageWidthDp: androidx.compose.ui.unit.Dp,
    isZoomed: Boolean,
    horizontalScrollState: androidx.compose.foundation.ScrollState,
    onDoubleTapToggleZoom: () -> Unit
) {
    val colors = FintechTheme.colors
    var imageBitmap by remember(pdf, pageIndex) { mutableStateOf<ImageBitmap?>(null) }
    var aspectRatio by remember(pdf, pageIndex) { mutableFloatStateOf(0.707f) }

    LaunchedEffect(pdf, pageIndex, renderWidthPx) {
        val bmp = withContext(Dispatchers.IO) {
            pdf.renderPageSync(pageIndex, renderWidthPx)
        }
        if (bmp != null && !bmp.isRecycled) {
            aspectRatio = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
            imageBitmap = bmp.asImageBitmap()
        }
    }

    val containerModifier = if (isZoomed) {
        Modifier
            .fillMaxWidth()
            .horizontalScroll(horizontalScrollState)
            .padding(horizontal = 8.dp)
    } else {
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
    }

    Box(
        modifier = containerModifier,
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(pageWidthDp)
                .aspectRatio(aspectRatio)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.White)
                .border(0.5.dp, colors.hairline, RoundedCornerShape(4.dp))
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { onDoubleTapToggleZoom() })
                },
            contentAlignment = Alignment.Center
        ) {
            val img = imageBitmap
            if (img != null) {
                Image(
                    bitmap = img,
                    contentDescription = tr("公告第 ${pageIndex + 1} 页", "Page ${pageIndex + 1}"),
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = tr("第 ${pageIndex + 1} 页渲染中...", "Rendering page ${pageIndex + 1}…"),
                    style = CodeTextStyle.copy(fontSize = 11.sp),
                    color = Color(0xFF888888)
                )
            }
        }
    }
}

@Composable
private fun PlainTextAnnouncementPane(
    title: String,
    body: String
) {
    val colors = FintechTheme.colors
    SelectionContainer {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = StockNameStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 23.sp),
                color = colors.textPrimary
            )
            FintechHairline()
            Text(
                text = body,
                style = NumericStyle.copy(fontSize = 13.5.sp, lineHeight = 22.sp),
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@ComponentThemePreviews
@Composable
private fun AnnouncementPlainTextViewerPreview() {
    StockMonitorAdaptiveThemePreview {
        AnnouncementDocumentDialog(
            item = PreviewFixtures.sampleAnnouncementDigest.items.first(),
            content = AnnouncementDocumentContent.PlainText(
                title = "关于2026年度中期利润分配及股份回购进展公告",
                body = "证券代码：300750    证券简称：宁德时代\n\n本公司及董事会全体成员保证信息披露的内容真实、准确、完整，没有虚假记载、误导性陈述或重大遗漏。\n\n一、利润分配方案基本情况\n拟向全体股东每10股派发现金红利...",
                resolvedUrl = "https://static.cninfo.com.cn/demo.PDF"
            ),
            isLoading = false,
            error = null,
            onRetry = {},
            onAskAi = {},
            onDismiss = {}
        )
    }
}
