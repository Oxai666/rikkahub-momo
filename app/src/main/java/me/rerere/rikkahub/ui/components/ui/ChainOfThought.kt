package me.rerere.rikkahub.ui.components.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import me.rerere.rikkahub.ui.theme.AppShapes
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEachIndexed
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Sparkles
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.ChainOfThoughtStyle

/**
 * 以时间线/步骤卡片的形式展示一组思考过程。
 *
 * 适用于承载推理步骤、工具调用步骤，或两者混合的链式内容。组件支持：
 * - 在步骤较多时自动折叠，仅展示最后若干步
 * - 点击顶部控制条展开/收起全部步骤
 * - 通过 [collapsedAdaptiveWidth] 控制折叠态是否保持自适应宽度
 *
 * @param modifier 外层卡片的修饰符
 * @param cardColors 卡片配色
 * @param steps 需要渲染的步骤数据列表
 * @param collapsedVisibleCount 折叠时保留可见的尾部步骤数
 * @param collapsedAdaptiveWidth 是否在折叠态下使用内容自适应宽度
 * @param content 每个步骤的具体 UI，由 [ChainOfThoughtScope] 提供步骤构建能力
 */
@Composable
fun <T> ChainOfThought(
    modifier: Modifier = Modifier,
    cardColors: CardColors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ),
    steps: List<T>,
    defaultExpanded: Boolean = true,
    collapsedVisibleCount: Int = 2,
    collapsedAdaptiveWidth: Boolean = false,
    style: ChainOfThoughtStyle = ChainOfThoughtStyle.CARD,
    collapsedSummary: (@Composable () -> Unit)? = null,
    content: @Composable ChainOfThoughtScope.(T) -> Unit
) {
    var expanded by remember(defaultExpanded) { mutableStateOf(defaultExpanded) }
    val isText = style == ChainOfThoughtStyle.TEXT
    val canCollapse = if (isText) steps.size > collapsedVisibleCount else steps.size > 1
    val summary = collapsedSummary.takeIf { isText }
    val lineColor = MaterialTheme.colorScheme.outlineVariant

    val stepList: @Composable (List<T>) -> Unit = { items ->
        Column {
            items.fastForEachIndexed { index, step ->
                val isFirst = index == 0
                val isLast = index == items.lastIndex
                val scope = remember(isFirst, isLast, lineColor, style) {
                    ChainOfThoughtScopeImpl(
                        isFirst = isFirst,
                        isLast = isLast,
                        lineColor = lineColor,
                        style = style,
                    )
                }
                scope.content(step)
            }
        }
    }

    val body: @Composable () -> Unit = {
        if (summary != null) {
            ChainOfThoughtSummaryHeader(
                expanded = expanded,
                onClick = if (canCollapse) {
                    { expanded = !expanded }
                } else {
                    null
                },
                summary = summary,
            )
        } else if (canCollapse) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.width(if (isText) 20.dp else 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (expanded) {
                            Icons.Rounded.KeyboardArrowUp
                        } else {
                            Icons.Rounded.KeyboardArrowDown
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.secondary,
                    )
                }
                Text(
                    modifier = Modifier.padding(start = 8.dp),
                    text = if (expanded) {
                        stringResource(R.string.a11y_collapse)
                    } else {
                        stringResource(R.string.a11y_expand)
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }

        when (style) {
            ChainOfThoughtStyle.CARD -> {
                val visibleSteps = if (expanded || !canCollapse) steps else emptyList()
                if (visibleSteps.isNotEmpty()) {
                    stepList(visibleSteps)
                }
            }

            ChainOfThoughtStyle.TEXT -> {
                val hiddenSteps = if (canCollapse) steps.dropLast(collapsedVisibleCount) else emptyList()
                val pinnedSteps = if (canCollapse) steps.takeLast(collapsedVisibleCount) else steps
                AnimatedVisibility(
                    visible = expanded && hiddenSteps.isNotEmpty(),
                    enter = expandVertically(
                        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                    exit = shrinkVertically(
                        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()),
                ) {
                    stepList(hiddenSteps)
                }
                stepList(pinnedSteps)
            }
        }
    }

    when (style) {
        ChainOfThoughtStyle.CARD -> Card(
            modifier = modifier,
            colors = cardColors,
            shape = AppShapes.CardLarge,
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .animateContentSize(
                        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()
                    ),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                body()
            }
        }

        ChainOfThoughtStyle.TEXT -> Column(modifier = modifier) {
            body()
        }
    }
}

private val ChainOfThoughtStyle.iconColumnWidth: Dp
    get() = when (this) {
        ChainOfThoughtStyle.CARD -> 24.dp
        ChainOfThoughtStyle.TEXT -> 20.dp
    }

@Composable
private fun ChainOfThoughtSummaryHeader(
    expanded: Boolean,
    onClick: (() -> Unit)?,
    summary: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 4.dp)
            .padding(end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f, fill = false)) {
            summary()
        }
        if (onClick != null) {
            RotatingChevron(expanded = expanded)
        }
    }
}

@Composable
private fun RotatingChevron(expanded: Boolean) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
    )
    Icon(
        imageVector = HugeIcons.ArrowRight01,
        contentDescription = null,
        modifier = Modifier
            .size(14.dp)
            .rotate(rotation),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * [ChainOfThought] 内部使用的步骤渲染作用域。
 *
 * 通过该作用域可以声明单个步骤的图标、标题、附加信息以及可展开内容，
 * 并复用统一的时间线布局与交互行为。
 */
interface ChainOfThoughtScope {
    /** 当前展示样式，步骤组件据此选择文字样式和颜色，见 [stepLabelTextStyle] 等辅助函数 */
    val style: ChainOfThoughtStyle

    /**
     * 声明一个非受控步骤，由组件内部管理展开/折叠状态。
     *
     * @param icon 步骤图标
     * @param label 步骤标题区域
     * @param extra 标题右侧的附加信息
     * @param onClick 自定义点击行为；设置后优先于展开/折叠逻辑
     * @param collapsedAdaptiveWidth 是否在折叠且内容隐藏时使用自适应宽度
     * @param content 步骤展开后显示的内容；为 `null` 时步骤不可展开
     */
    @Composable
    fun ChainOfThoughtStep(
        icon: (@Composable () -> Unit)? = null,
        label: (@Composable () -> Unit),
        extra: (@Composable () -> Unit)? = null,
        onClick: (() -> Unit)? = null,
        collapsedAdaptiveWidth: Boolean = false,
        content: (@Composable () -> Unit)? = null,
    )

    /**
     * 声明一个受控步骤，由外部传入展开状态。
     *
     * 适合需要与外部状态联动的场景，例如“推理中预览 / 完成后收起”。
     *
     * @param expanded 当前是否处于展开状态
     * @param onExpandedChange 展开状态变化回调
     * @param icon 步骤图标
     * @param label 步骤标题区域
     * @param extra 标题右侧的附加信息
     * @param onClick 自定义点击行为；设置后优先于展开/折叠逻辑
     * @param collapsedAdaptiveWidth 是否在折叠且内容隐藏时使用自适应宽度
     * @param contentVisible 是否展示内容区域，可与 [expanded] 解耦
     * @param content 步骤内容；为 `null` 时步骤不可展开
     */
    @Composable
    fun ControlledChainOfThoughtStep(
        expanded: Boolean,
        onExpandedChange: (Boolean) -> Unit,
        icon: (@Composable () -> Unit)? = null,
        label: (@Composable () -> Unit),
        extra: (@Composable () -> Unit)? = null,
        onClick: (() -> Unit)? = null,
        collapsedAdaptiveWidth: Boolean = false,
        contentVisible: Boolean = expanded,
        content: (@Composable () -> Unit)? = null,
    )
}

/** 步骤标题的文字样式：卡片样式为加粗的 bodyMedium，文本样式为常规字重 bodyMedium */
val ChainOfThoughtScope.stepLabelTextStyle: TextStyle
    @Composable get() = when (style) {
        ChainOfThoughtStyle.CARD -> MaterialTheme.typography.titleSmall
        ChainOfThoughtStyle.TEXT -> MaterialTheme.typography.bodyMedium
    }

/** 步骤标题的最大行数，文本样式只显示一行 */
val ChainOfThoughtScope.stepLabelMaxLines: Int
    get() = when (style) {
        ChainOfThoughtStyle.CARD -> 2
        ChainOfThoughtStyle.TEXT -> 1
    }

/** 步骤标题及附加信息的颜色；只有文本样式会把失败步骤标红 */
@Composable
fun ChainOfThoughtScope.stepLabelColor(failed: Boolean = false): Color = when (style) {
    ChainOfThoughtStyle.CARD -> MaterialTheme.colorScheme.onSurfaceVariant
    ChainOfThoughtStyle.TEXT -> if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
}

/** 步骤图标着色；只有文本样式会把失败步骤标红 */
@Composable
fun ChainOfThoughtScope.stepIconTint(
    cardTint: Color = LocalContentColor.current.copy(alpha = 0.7f),
    failed: Boolean = false,
): Color = when (style) {
    ChainOfThoughtStyle.CARD -> cardTint
    ChainOfThoughtStyle.TEXT -> if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
}

/**
 * 思考链里代码/输出小块的底色。
 *
 * 思考链卡片本身就是 primaryContainer 半透明紫，块里再用 surfaceContainer 会发白、和卡片割裂；
 * 跟着主色容器走一层更深的半透明紫，深浅主题都能对上。
 */
@Composable
fun chainContentBlockColor(): Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)

/** 文本样式下把纯文本展开内容放进浅色圆角块，卡片样式直接展示 */
@Composable
fun ChainOfThoughtScope.StepContentBlock(content: @Composable () -> Unit) {
    when (style) {
        ChainOfThoughtStyle.CARD -> content()
        ChainOfThoughtStyle.TEXT -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(chainContentBlockColor())
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            content()
        }
    }
}

private class ChainOfThoughtScopeImpl(
    private val isFirst: Boolean,
    private val isLast: Boolean,
    private val lineColor: Color,
    override val style: ChainOfThoughtStyle,
) : ChainOfThoughtScope {
    @Composable
    override fun ChainOfThoughtStep(
        icon: @Composable (() -> Unit)?,
        label: @Composable (() -> Unit),
        extra: @Composable (() -> Unit)?,
        onClick: (() -> Unit)?,
        collapsedAdaptiveWidth: Boolean,
        content: @Composable (() -> Unit)?
    ) {
        var expanded by remember { mutableStateOf(false) }
        ChainOfThoughtStepContent(
            icon = icon,
            label = label,
            extra = extra,
            onClick = onClick,
            collapsedAdaptiveWidth = collapsedAdaptiveWidth,
            expanded = expanded,
            onExpandedChange = { expanded = it },
            contentVisible = expanded,
            content = content,
        )
    }

    @Composable
    override fun ControlledChainOfThoughtStep(
        expanded: Boolean,
        onExpandedChange: (Boolean) -> Unit,
        icon: @Composable (() -> Unit)?,
        label: @Composable (() -> Unit),
        extra: @Composable (() -> Unit)?,
        onClick: (() -> Unit)?,
        collapsedAdaptiveWidth: Boolean,
        contentVisible: Boolean,
        content: @Composable (() -> Unit)?
    ) {
        ChainOfThoughtStepContent(
            icon = icon,
            label = label,
            extra = extra,
            onClick = onClick,
            collapsedAdaptiveWidth = collapsedAdaptiveWidth,
            expanded = expanded,
            onExpandedChange = onExpandedChange,
            contentVisible = contentVisible,
            content = content,
        )
    }

    @Composable
    private fun ChainOfThoughtStepContent(
        icon: @Composable (() -> Unit)?,
        label: @Composable () -> Unit,
        extra: @Composable (() -> Unit)?,
        onClick: (() -> Unit)?,
        collapsedAdaptiveWidth: Boolean,
        expanded: Boolean,
        onExpandedChange: (Boolean) -> Unit,
        contentVisible: Boolean,
        content: @Composable (() -> Unit)?,
    ) {
        if (style == ChainOfThoughtStyle.TEXT) {
            TextStepContent(
                icon = icon,
                label = label,
                extra = extra,
                onClick = onClick,
                expanded = expanded,
                onExpandedChange = onExpandedChange,
                contentVisible = contentVisible,
                content = content,
            )
            return
        }
        val hasContent = content != null
        val rowModifier = Modifier
            .fillMaxWidth()
            .then(
                when {
                    onClick != null -> Modifier
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onClick() }

                    hasContent -> Modifier
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onExpandedChange(!expanded) }

                    else -> Modifier
                }
            )
            // 圆角 clip 会裁掉左下角第二行首字母（如 'n' 的左侧一竖），
            // 点击区域里留出横向内边距，让文字不贴着圆角裁切边。
            .padding(horizontal = 4.dp, vertical = 2.dp)

        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 26.dp),
            ) {
                Row(
                    modifier = rowModifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        label()
                    }

                    if (extra != null) {
                        extra()
                    }

                    if (onClick != null) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (hasContent) {
                        Icon(
                            imageVector = if (expanded) {
                                Icons.Rounded.KeyboardArrowUp
                            } else {
                                Icons.Rounded.KeyboardArrowDown
                            },
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (contentVisible && content != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 8.dp),
                    ) {
                        content()
                    }
                }
            }

            // 时间线盖在整步上：线会跟着展开内容一起延伸，且始终和图标同一条竖线
            Box(modifier = Modifier.matchParentSize()) {
                Column(
                    modifier = Modifier
                        .width(18.dp)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 固定 26dp 槽位，让 14dp 图标和首行文字（24dp 行高 + 上下 1dp padding）同轴居中。
                    // 之前用 padding(top = 5.75.dp) 会让灯泡比文字低约 2dp。
                    Box(
                        modifier = Modifier
                            .width(18.dp)
                            .height(26.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (icon != null) {
                            Box(
                                modifier = Modifier.size(14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                icon()
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.onSurfaceVariant)
                            )
                        }
                    }

                    if (!isLast) {
                        Spacer(Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .weight(1f)
                                .background(
                                    color = lineColor.copy(alpha = 0.8f),
                                    shape = RoundedCornerShape(1.dp),
                                )
                        )
                    }
                }
            }
        }
    }

    /** 文本样式：图标 + 文字 + 紧跟在文字后面的箭头，步骤之间不画连线，展开内容左侧带一条竖线 */
    @Composable
    private fun TextStepContent(
        icon: @Composable (() -> Unit)?,
        label: @Composable () -> Unit,
        extra: (@Composable () -> Unit)?,
        onClick: (() -> Unit)?,
        expanded: Boolean,
        onExpandedChange: (Boolean) -> Unit,
        contentVisible: Boolean,
        content: (@Composable () -> Unit)?,
    ) {
        val hasContent = content != null
        val showContent = contentVisible && hasContent
        val iconColumnWidth = style.iconColumnWidth

        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (onClick != null) {
                            Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onClick() }
                        } else if (hasContent) {
                            Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onExpandedChange(!expanded) }
                        } else {
                            Modifier
                        }
                    )
                    .padding(vertical = 4.dp)
                    .padding(end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(iconColumnWidth),
                    contentAlignment = Alignment.Center,
                ) {
                    if (icon != null) {
                        Box(
                            modifier = Modifier.size(16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            icon()
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant)
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f, fill = false)) {
                    label()
                }

                if (extra != null) {
                    extra()
                }

                if (onClick != null || hasContent) {
                    RotatingChevron(expanded = onClick == null && expanded)
                }
            }

            AnimatedVisibility(
                visible = showContent,
                enter = expandVertically(
                    animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                    expandFrom = Alignment.Top,
                ) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                exit = shrinkVertically(
                    animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                    shrinkTowards = Alignment.Top,
                ) + fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            val x = (iconColumnWidth / 2).toPx()
                            drawLine(
                                color = lineColor,
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                        .padding(start = iconColumnWidth + 8.dp, top = 2.dp, bottom = 8.dp)
                ) {
                    content?.invoke()
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ChainOfThoughtPreview() {
    // 定义步骤数据类
    data class StepData(
        val label: String,
        val icon: ImageVector?,
        val status: String?,
        val hasContent: Boolean = false,
        val hasOnClick: Boolean = false,
        val controlled: Boolean = false,
    )

    MaterialTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text("Chain of thought")
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier.padding(innerPadding),
            ) {
                // 受控状态示例
                var controlledExpanded by remember { mutableStateOf(false) }

                ChainOfThought(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    steps = listOf(
                        StepData("Searching the web", HugeIcons.Search01, "3 results", hasContent = true),
                        StepData("Reading documents", HugeIcons.Sparkles, "Completed", hasOnClick = true),
                        StepData(
                            "Analyzing results (controlled)",
                            HugeIcons.Sparkles,
                            "In progress",
                            hasContent = true,
                            controlled = true
                        ),
                        StepData("Step without icon", null, null),
                        StepData("Final step", HugeIcons.Sparkles, "Done"),
                    ),
                    collapsedVisibleCount = 2,
                ) { step ->
                    val iconComposable: (@Composable () -> Unit)? = step.icon?.let {
                        {
                            Icon(
                                imageVector = it,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    val labelComposable: @Composable () -> Unit = {
                        Text(step.label, style = MaterialTheme.typography.bodyMedium)
                    }
                    val extraComposable: (@Composable () -> Unit)? = step.status?.let {
                        {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    val onClickHandler: (() -> Unit)? = if (step.hasOnClick) {
                        { /* Open bottom sheet */ }
                    } else null
                    val contentComposable: (@Composable () -> Unit)? = if (step.hasContent) {
                        {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (step.label.contains("Search")) {
                                    listOf(
                                        "example.com - Example Domain",
                                        "docs.example.com - Documentation",
                                        "blog.example.com - Blog Post"
                                    ).forEach { result ->
                                        Text(
                                            text = "• $result",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "This is expandable content showing detailed analysis. " +
                                            "It can contain multiple lines of text, code snippets, " +
                                            "or any other composable content.",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    } else null

                    if (step.controlled) {
                        // 受控版本
                        ControlledChainOfThoughtStep(
                            expanded = controlledExpanded,
                            onExpandedChange = { controlledExpanded = it },
                            icon = iconComposable,
                            label = labelComposable,
                            extra = extraComposable,
                            onClick = onClickHandler,
                            content = contentComposable,
                        )
                    } else {
                        // 非受控版本
                        ChainOfThoughtStep(
                            icon = iconComposable,
                            label = labelComposable,
                            extra = extraComposable,
                            onClick = onClickHandler,
                            content = contentComposable,
                        )
                    }
                }
            }
        }
    }
}
