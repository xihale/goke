package app.goke.ui.screens

import android.content.ClipData
import android.content.ClipDescription
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.model.Task
import app.goke.core.todo.MatrixQuadrant
import app.goke.core.todo.MatrixSection
import app.goke.core.todo.TaskLogic
import app.goke.ui.components.mintClickable
import app.goke.ui.dueLabel
import app.goke.ui.reduceMotion
import app.goke.ui.theme.MintTheme
import app.goke.ui.theme.priorityColor
import java.time.LocalDateTime

private val QuadrantCardShape = RoundedCornerShape(16.dp)
private val MatrixTaskShape = RoundedCornerShape(10.dp)

@Composable
internal fun quadrantTitleRes(quadrant: MatrixQuadrant): Int =
    when (quadrant) {
        MatrixQuadrant.Q1 -> R.string.matrix_q1_title
        MatrixQuadrant.Q2 -> R.string.matrix_q2_title
        MatrixQuadrant.Q3 -> R.string.matrix_q3_title
        MatrixQuadrant.Q4 -> R.string.matrix_q4_title
    }

@Composable
private fun quadrantAccent(quadrant: MatrixQuadrant): Color {
    val colors = MintTheme.colors
    val scheme = MaterialTheme.colorScheme
    return when (quadrant) {
        MatrixQuadrant.Q1 -> colors.removed
        MatrixQuadrant.Q2 -> scheme.primary
        MatrixQuadrant.Q3 -> colors.modified
        MatrixQuadrant.Q4 -> scheme.onSurfaceVariant
    }
}

/**
 * 艾森豪威尔 2x2 四象限视图：每个象限卡片独立滚动，支持象限内快速新建、内联勾选完成、
 * 长按拖拽跨象限分类以及菜单移至象限（不阻塞卡片内纵向滚动）。
 */
@Composable
internal fun TodoMatrixGrid(
    sections: List<MatrixSection>,
    dueByTaskId: Map<String, LocalDateTime?>,
    taskById: Map<String, Task>,
    now: LocalDateTime,
    onToggleTask: (Task, Boolean) -> Unit,
    onTaskClick: (Task) -> Unit,
    onAddInQuadrant: (MatrixQuadrant) -> Unit,
    onMoveTaskToQuadrant: (Task, MatrixQuadrant) -> Unit,
    modifier: Modifier = Modifier,
) {
    val byQuadrant = remember(sections) { sections.associateBy { it.quadrant } }
    val q1 = byQuadrant[MatrixQuadrant.Q1]?.tasks.orEmpty()
    val q2 = byQuadrant[MatrixQuadrant.Q2]?.tasks.orEmpty()
    val q3 = byQuadrant[MatrixQuadrant.Q3]?.tasks.orEmpty()
    val q4 = byQuadrant[MatrixQuadrant.Q4]?.tasks.orEmpty()

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuadrantCard(
                quadrant = MatrixQuadrant.Q1,
                tasks = q1,
                dueByTaskId = dueByTaskId,
                taskById = taskById,
                now = now,
                onToggleTask = onToggleTask,
                onTaskClick = onTaskClick,
                onAdd = { onAddInQuadrant(MatrixQuadrant.Q1) },
                onMoveTaskToQuadrant = onMoveTaskToQuadrant,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            QuadrantCard(
                quadrant = MatrixQuadrant.Q2,
                tasks = q2,
                dueByTaskId = dueByTaskId,
                taskById = taskById,
                now = now,
                onToggleTask = onToggleTask,
                onTaskClick = onTaskClick,
                onAdd = { onAddInQuadrant(MatrixQuadrant.Q2) },
                onMoveTaskToQuadrant = onMoveTaskToQuadrant,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuadrantCard(
                quadrant = MatrixQuadrant.Q3,
                tasks = q3,
                dueByTaskId = dueByTaskId,
                taskById = taskById,
                now = now,
                onToggleTask = onToggleTask,
                onTaskClick = onTaskClick,
                onAdd = { onAddInQuadrant(MatrixQuadrant.Q3) },
                onMoveTaskToQuadrant = onMoveTaskToQuadrant,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            QuadrantCard(
                quadrant = MatrixQuadrant.Q4,
                tasks = q4,
                dueByTaskId = dueByTaskId,
                taskById = taskById,
                now = now,
                onToggleTask = onToggleTask,
                onTaskClick = onTaskClick,
                onAdd = { onAddInQuadrant(MatrixQuadrant.Q4) },
                onMoveTaskToQuadrant = onMoveTaskToQuadrant,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuadrantCard(
    quadrant: MatrixQuadrant,
    tasks: List<Task>,
    dueByTaskId: Map<String, LocalDateTime?>,
    taskById: Map<String, Task>,
    now: LocalDateTime,
    onToggleTask: (Task, Boolean) -> Unit,
    onTaskClick: (Task) -> Unit,
    onAdd: () -> Unit,
    onMoveTaskToQuadrant: (Task, MatrixQuadrant) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = quadrantAccent(quadrant)
    val title = stringResource(quadrantTitleRes(quadrant))
    val reduce = reduceMotion()
    var isDragHover by remember { mutableStateOf(false) }

    val dropTarget =
        remember(quadrant, taskById, onMoveTaskToQuadrant) {
            object : DragAndDropTarget {
                override fun onEntered(event: DragAndDropEvent) {
                    isDragHover = true
                }

                override fun onExited(event: DragAndDropEvent) {
                    isDragHover = false
                }

                override fun onEnded(event: DragAndDropEvent) {
                    isDragHover = false
                }

                override fun onDrop(event: DragAndDropEvent): Boolean {
                    isDragHover = false
                    val clip = event.toAndroidDragEvent().clipData ?: return false
                    if (clip.itemCount <= 0) return false
                    val draggedId = clip.getItemAt(0).text?.toString() ?: return false
                    val draggedTask = taskById[draggedId] ?: return false
                    onMoveTaskToQuadrant(draggedTask, quadrant)
                    return true
                }
            }
        }

    val borderColor by animateColorAsState(
        targetValue = if (isDragHover) accent else scheme.outlineVariant.copy(alpha = 0.5f),
        animationSpec = if (reduce) MintTheme.fastEffects() else MintTheme.effects(),
        label = "quadrant-border-${quadrant.name}",
    )
    val containerColor =
        if (isDragHover) {
            accent.copy(alpha = 0.10f)
        } else {
            scheme.surfaceContainerLow
        }

    Surface(
        modifier =
            modifier.dragAndDropTarget(
                shouldStartDragAndDrop = { event ->
                    event.mimeTypes().contains(ClipDescription.MIMETYPE_TEXT_PLAIN)
                },
                target = dropTarget,
            ),
        shape = QuadrantCardShape,
        color = containerColor,
        border = BorderStroke(if (isDragHover) 1.5.dp else 1.dp, borderColor),
    ) {
        Column(Modifier.fillMaxSize()) {
            // Quadrant header
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = tasks.size.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant,
                )
                IconButton(
                    onClick = onAdd,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.matrix_add_to_quadrant, title),
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (tasks.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.matrix_empty_quadrant),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(tasks, key = { it.id }) { task ->
                        MatrixTaskItem(
                            task = task,
                            currentQuadrant = quadrant,
                            effectiveDue = dueByTaskId[task.id] ?: task.due,
                            now = now,
                            accent = accent,
                            onToggle = { onToggleTask(task, true) },
                            onClick = { onTaskClick(task) },
                            onMoveToQuadrant = { target -> onMoveTaskToQuadrant(task, target) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MatrixTaskItem(
    task: Task,
    currentQuadrant: MatrixQuadrant,
    effectiveDue: LocalDateTime?,
    now: LocalDateTime,
    accent: Color,
    onToggle: () -> Unit,
    onClick: () -> Unit,
    onMoveToQuadrant: (MatrixQuadrant) -> Unit,
) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val colors = MintTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }

    val overdue = effectiveDue != null && TaskLogic.isOverdue(task.copy(due = effectiveDue), now)
    val dueText =
        remember(effectiveDue, task.dueHasTime, task.dueBeforeNextClass, now.toLocalDate()) {
            effectiveDue?.let { ctx.dueLabel(it, task.dueHasTime || task.dueBeforeNextClass, now.toLocalDate()) }
        }
    val priorityTint = colors.priorityColor(task.priority)
    val completeDesc = stringResource(R.string.done_toast, task.title)

    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .dragAndDropSource(
                    transferData = {
                        DragAndDropTransferData(
                            clipData = ClipData.newPlainText("goke-task", task.id),
                        )
                    },
                ),
        shape = MatrixTaskShape,
        color = scheme.surfaceContainerLowest,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .mintClickable(onClick = onClick)
                    .padding(start = 6.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Inline completion checkbox
            Box(
                modifier =
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .mintClickable(role = Role.Checkbox, onClick = onToggle)
                        .semantics { contentDescription = completeDesc },
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier.size(16.dp),
                    shape = CircleShape,
                    color = Color.Transparent,
                    border = BorderStroke(1.5.dp, priorityTint ?: accent),
                ) {}
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (dueText != null) {
                    Text(
                        text = dueText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = if (overdue) colors.removed else scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.matrix_move_to_quadrant),
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
                // ui-lint-ok: 象限任务移至象限溢出菜单
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    MatrixQuadrant.entries
                        .filter { it != currentQuadrant }
                        .forEach { target ->
                            val targetTitle = stringResource(quadrantTitleRes(target))
                            val targetAccent = quadrantAccent(target)
                            DropdownMenuItem(
                                text = { Text(targetTitle) },
                                leadingIcon = {
                                    Box(
                                        Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(targetAccent),
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onMoveToQuadrant(target)
                                },
                            )
                        }
                }
            }
        }
    }
}
