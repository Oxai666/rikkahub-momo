package me.rerere.rikkahub.ui.components.ai

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.plan.PlanSnapshot
import me.rerere.rikkahub.data.plan.PlanStep
import me.rerere.rikkahub.data.plan.PlanStepStatus
import me.rerere.rikkahub.ui.theme.AppShapes
import me.rerere.rikkahub.utils.writeClipboardText

/**
 * 输入框上方的计划进度。
 *
 * 折叠态只占一行：图标 + 「计划」+ 进度 + 当前步骤；点开才铺开步骤表。
 * 全部完成后停 3 秒自动收起，避免一直占着输入区。
 */
@Composable
fun PlanStepsBar(
    plan: PlanSnapshot,
    modifier: Modifier = Modifier,
    onCompletedHidden: () -> Unit = {},
) {
    val context = LocalContext.current
    val allDone = !plan.isEmpty && plan.steps.all { it.status == PlanStepStatus.COMPLETED }
    val planKey = plan.steps.joinToString("|") { "${it.index}:${it.step}" }
    // 隐藏状态跟着快照走：重启后 completedHidden 已经是 true 就直接不显示
    var doneShown by rememberSaveable(plan.updatedAtMs) { mutableStateOf(plan.completedHidden) }
    var expanded by rememberSaveable(planKey) { mutableStateOf(false) }

    // 全部完成后停 3 秒自动收起，避免一直占着输入区。
    // 收起的结论记进 PlanStore（completedHidden），大退重进不会再冒出来闪 3 秒。
    LaunchedEffect(allDone, plan.updatedAtMs, planKey) {
        if (allDone && !doneShown) {
            kotlinx.coroutines.delay(3_000L)
            doneShown = true
            // 落盘别占主线程
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { onCompletedHidden() }
        }
    }

    AnimatedVisibility(visible = !plan.isEmpty && !(allDone && doneShown)) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = AppShapes.CardMedium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column {
                val currentStep = plan.steps.firstOrNull {
                    it.status == PlanStepStatus.IN_PROGRESS
                } ?: plan.steps.firstOrNull { it.status == PlanStepStatus.PENDING }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        // 点一下展开/收起，长按复制整张计划表（不用去消息底部点全量复制）
                        .combinedClickable(
                            onClick = { expanded = !expanded },
                            onLongClick = {
                                context.writeClipboardText(plan.toClipboardText())
                                Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
                            },
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Checklist,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.plan_steps_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (allDone) {
                                    stringResource(R.string.plan_all_done)
                                } else {
                                    stringResource(
                                        R.string.plan_progress,
                                        plan.completedCount(),
                                        plan.steps.size,
                                    )
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text = currentStep?.step ?: plan.explanation.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = if (expanded) {
                            Icons.Rounded.KeyboardArrowUp
                        } else {
                            Icons.Rounded.KeyboardArrowDown
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                AnimatedVisibility(visible = expanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        plan.steps.forEach { step ->
                            PlanStepRow(
                                step = step,
                                onLongClick = {
                                    context.writeClipboardText(step.step)
                                    Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 复制出去的纯文本：有说明就先一行说明，然后「1. 步骤」一行一条 */
private fun PlanSnapshot.toClipboardText(): String = buildString {
    explanation?.trim()?.takeIf { it.isNotEmpty() }?.let { appendLine(it) }
    steps.sortedBy { it.index }.forEachIndexed { position, step ->
        appendLine("${position + 1}. ${step.step}")
    }
}.trim()

@Composable
private fun PlanStepRow(
    step: PlanStep,
    onLongClick: (() -> Unit)? = null,
) {
    val (icon, tint) = when (step.status) {
        PlanStepStatus.COMPLETED -> Icons.Rounded.CheckCircle to MaterialTheme.colorScheme.primary
        PlanStepStatus.IN_PROGRESS -> Icons.Rounded.Refresh to MaterialTheme.colorScheme.primary
        PlanStepStatus.PENDING -> Icons.Rounded.Circle to MaterialTheme.colorScheme.outline
    }
    val textColor = when (step.status) {
        PlanStepStatus.COMPLETED -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        PlanStepStatus.IN_PROGRESS -> MaterialTheme.colorScheme.onSurface
        PlanStepStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    // 进行中的那一环要一直转：静态 Refresh 图标看不出「在跑」
    val spin = rememberInfiniteTransition(label = "plan_step_spin")
    val angle by spin.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "plan_step_spin_angle",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {},
                onLongClick = { onLongClick?.invoke() },
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier
                .size(18.dp)
                .then(if (step.status == PlanStepStatus.IN_PROGRESS) Modifier.rotate(angle) else Modifier),
            tint = tint,
        )
        Text(
            text = step.step,
            style = MaterialTheme.typography.bodySmall,
            color = textColor,
            modifier = Modifier.weight(1f),
        )
    }
}
