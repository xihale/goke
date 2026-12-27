package app.goke.ui.screens

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.goke.R
import app.goke.core.model.TaskTemplate
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.MintAlertDialog
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.SectionLabel
import app.goke.ui.components.TonalField
import app.goke.ui.components.mintClickable
import app.goke.ui.icons.DeleteOutline

/** 内置校园常用模板（实验报告、考试复习、课程作业），可直接实例化或保存为自定义模板。 */
internal fun starterTaskTemplates(resources: Resources): List<TaskTemplate> =
    listOf(
        TaskTemplate(
            id = "starter:lab-report",
            name = resources.getString(R.string.template_starter_lab_name),
            title = resources.getString(R.string.template_starter_lab_name),
            tags = listOf(resources.getString(R.string.template_starter_lab_tag)),
            priority = 2,
            estimateMinutes = 90,
            subtaskTitles =
                listOf(
                    resources.getString(R.string.template_starter_lab_sub_1),
                    resources.getString(R.string.template_starter_lab_sub_2),
                    resources.getString(R.string.template_starter_lab_sub_3),
                    resources.getString(R.string.template_starter_lab_sub_4),
                ),
        ),
        TaskTemplate(
            id = "starter:exam-prep",
            name = resources.getString(R.string.template_starter_exam_name),
            title = resources.getString(R.string.template_starter_exam_name),
            tags = listOf(resources.getString(R.string.template_starter_exam_tag)),
            priority = 3,
            estimateMinutes = 120,
            important = true,
            subtaskTitles =
                listOf(
                    resources.getString(R.string.template_starter_exam_sub_1),
                    resources.getString(R.string.template_starter_exam_sub_2),
                    resources.getString(R.string.template_starter_exam_sub_3),
                    resources.getString(R.string.template_starter_exam_sub_4),
                ),
        ),
        TaskTemplate(
            id = "starter:assignment-checklist",
            name = resources.getString(R.string.template_starter_assignment_name),
            title = resources.getString(R.string.template_starter_assignment_name),
            tags = listOf(resources.getString(R.string.template_starter_assignment_tag)),
            priority = 1,
            estimateMinutes = 60,
            subtaskTitles =
                listOf(
                    resources.getString(R.string.template_starter_assignment_sub_1),
                    resources.getString(R.string.template_starter_assignment_sub_2),
                    resources.getString(R.string.template_starter_assignment_sub_3),
                    resources.getString(R.string.template_starter_assignment_sub_4),
                ),
        ),
    )

/** 保存 / 重命名模板对话框：自动聚焦并拦截空白名称。 */
@Composable
internal fun TemplateNameDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    val focusRequester = remember { FocusRequester() }
    val canSubmit = name.trim().isNotEmpty()
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    fun submit() {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        onConfirm(trimmed)
        onDismiss()
    }

    MintAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            TonalField(
                label = "",
                value = name,
                onChange = { name = it },
                placeholder = stringResource(R.string.template_name_hint),
                singleLine = true,
                imeAction = ImeAction.Done,
                onImeAction = ::submit,
                focusRequester = focusRequester,
            )
        },
        confirmButton = {
            TextButton(
                enabled = canSubmit,
                onClick = ::submit,
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** 模板库底部抽屉：展示「我的模板」（实例化 / 重命名 / 删除）与「校园常用模板」（直接实例化 / 保存为我的模板）。 */
@Composable
internal fun TaskTemplateLibrarySheet(
    savedTemplates: List<TaskTemplate>,
    onInstantiate: (TaskTemplate) -> Unit,
    onRename: (TaskTemplate) -> Unit,
    onDelete: (TaskTemplate) -> Unit,
    onSaveStarter: (TaskTemplate) -> Unit,
    onDismiss: () -> Unit,
) {
    val resources = LocalResources.current
    val scheme = MaterialTheme.colorScheme
    val starters = remember(resources) { starterTaskTemplates(resources) }
    val sortedSaved = remember(savedTemplates) { savedTemplates.sortedByDescending { it.updatedAt } }

    MintBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = stringResource(R.string.template_manage_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 12.dp),
            )

            SectionLabel(stringResource(R.string.template_section_saved))
            Spacer(Modifier.height(6.dp))
            if (sortedSaved.isEmpty()) {
                Text(
                    text = stringResource(R.string.template_saved_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            } else {
                ExpressiveGroup {
                    sortedSaved.forEach { tpl ->
                        item {
                            TemplateLibraryRow(
                                template = tpl,
                                onClick = { onInstantiate(tpl) },
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { onRename(tpl) }) {
                                            Icon(
                                                Icons.Rounded.Edit,
                                                contentDescription = stringResource(R.string.template_rename_action),
                                                tint = scheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        IconButton(onClick = { onDelete(tpl) }) {
                                            Icon(
                                                Icons.Rounded.DeleteOutline,
                                                contentDescription = stringResource(R.string.template_delete_action),
                                                tint = scheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            SectionLabel(stringResource(R.string.template_section_starter))
            Spacer(Modifier.height(6.dp))
            ExpressiveGroup {
                starters.forEach { tpl ->
                    item {
                        TemplateLibraryRow(
                            template = tpl,
                            onClick = { onInstantiate(tpl) },
                            trailing = {
                                IconButton(onClick = { onSaveStarter(tpl) }) {
                                    Icon(
                                        Icons.Rounded.Add,
                                        contentDescription = stringResource(R.string.template_save_to_mine),
                                        tint = scheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TemplateLibraryRow(
    template: TaskTemplate,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val summaryParts =
        buildList {
            if (template.subtaskTitles.isNotEmpty()) {
                add(stringResource(R.string.template_subtask_count, template.subtaskTitles.size))
            }
            val estimate = template.estimateMinutes
            if (estimate != null) {
                add(stringResource(R.string.focus_minutes_short, estimate))
            }
            template.tags.take(2).forEach { add("@$it") }
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .mintClickable(pressedScale = 0.98f, role = Role.Button, onClick = onClick)
                .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = template.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (summaryParts.isNotEmpty()) {
                Text(
                    text = summaryParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}
