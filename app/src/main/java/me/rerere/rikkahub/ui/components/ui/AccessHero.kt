package me.rerere.rikkahub.ui.components.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 权限 / 工具页的状态色调：OK=能用了，WARN=差一步，ERROR=坏了，OFF=没开，BUSY=在检测。
 *
 * 只用来挑容器色，文字色一律跟着主题走，深色 / AMOLED / 动态色都安全。
 */
enum class AccessTone { OK, WARN, ERROR, OFF, BUSY }

/**
 * 状态色：跟用户的直觉对齐 —— 在跑/可用=绿，出问题/没在跑=红，差一步=琥珀，关着=灰。
 * 不用主题主色代替「绿」，否则换个主题「运行中」就不是绿的了。
 */
@Composable
fun AccessTone.tint(): Color = when (this) {
    AccessTone.OK -> Color(0xFF33A852)
    AccessTone.WARN -> Color(0xFFE0A100)
    AccessTone.ERROR -> Color(0xFFE5484D)
    AccessTone.OFF -> MaterialTheme.colorScheme.outline
    AccessTone.BUSY -> MaterialTheme.colorScheme.primary
}

/** 状态胶囊：一个小圆点 + 一句话。 */
@Composable
fun StatusPill(
    text: String,
    tone: AccessTone,
    modifier: Modifier = Modifier,
) {
    val tint = tone.tint()
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = tint.copy(alpha = 0.16f),
        contentColor = tint,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(tint, CircleShape)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/** 小数据块：上面一行小标签、下面一行取值。 */
@Composable
fun InfoChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 权限 / 工具页的头部大卡：左上工具图标 + 右上状态胶囊 + 大标题 + 副标题，
 * 底色是主色（按状态换）到容器色的横向渐变，右上角一个半透明大圆做装饰。
 */
@Composable
fun AccessHeroCard(
    icon: ImageVector,
    title: String,
    status: String,
    tone: AccessTone,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val tint = tone.tint()
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .background(
                Brush.linearGradient(
                    listOf(tint.copy(alpha = 0.28f), container, container)
                )
            )
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 48.dp, y = (-56).dp)
                .size(168.dp)
                .background(tint.copy(alpha = 0.10f), CircleShape)
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(x = (-36).dp, y = 44.dp)
                .size(104.dp)
                .background(tint.copy(alpha = 0.07f), CircleShape)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(tint.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(26.dp),
                        tint = tint,
                    )
                }
                Spacer(Modifier.weight(1f))
                StatusPill(text = status, tone = tone)
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (content != null) {
                content()
            }
            if (actionLabel != null && onAction != null) {
                Button(
                    onClick = onAction,
                    enabled = actionEnabled,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(text = actionLabel, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** 列表项开头的状态圆点：36dp 圆底 + 10dp 实心点，比裸圆点跟列表行更配。 */
@Composable
fun StatusDotBox(
    tone: AccessTone,
    modifier: Modifier = Modifier,
) {
    val tint = tone.tint()
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(tint, CircleShape)
        )
    }
}

/** 接入步骤行：序号圆底（做完打勾）+ 标题 + 说明 + 右侧状态胶囊。 */
@Composable
fun StepStatusRow(
    index: Int,
    title: String,
    subtitle: String,
    done: Boolean,
    tone: AccessTone,
    modifier: Modifier = Modifier,
    pill: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val tint = tone.tint()
    val row: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                if (done) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = tint,
                    )
                } else {
                    Text(
                        text = index.toString(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = tint,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (pill != null) {
                StatusPill(text = pill, tone = tone)
            }
        }
    }
    val shape = RoundedCornerShape(24.dp)
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = color,
            modifier = modifier.fillMaxWidth(),
        ) { row() }
    } else {
        Surface(
            shape = shape,
            color = color,
            modifier = modifier.fillMaxWidth(),
        ) { row() }
    }
}
