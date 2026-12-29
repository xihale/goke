package app.goke.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.goke.R
import app.goke.core.parcel.DeadlineSpec
import app.goke.core.parcel.ParcelRule
import app.goke.core.parcel.ParcelRuleEngine
import app.goke.core.parcel.RuleTemplate
import app.goke.core.util.Ids
import app.goke.data.ParcelRuleConfig
import app.goke.data.ParcelRuleStore
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.DiscardChangesDialog
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.FieldText
import app.goke.ui.components.FlatOptionGroup
import app.goke.ui.components.MintBottomSheet
import app.goke.ui.components.isNoiseWordsDraftDirty
import app.goke.ui.components.isParcelRuleDraftDirty
import app.goke.ui.components.mintClickable

/** 正在编辑的规则：originBuiltinId 非空 = 编辑的是内置种子，保存时 fork 成用户规则并停用原条目。 */
data class RuleDraft(
    val rule: ParcelRule,
    val originBuiltinId: String? = null,
    val sample: String = "",
    val isNew: Boolean = false,
)

/** 快递规则管理：自定义规则列表（增改停用）、内置开关、噪声词。 */
@Composable
fun ParcelRulesSection(
    store: ParcelRuleStore,
    onFeedback: ((FeedbackEvent) -> Unit)? = null,
) {
    val actions = LocalActions.current
    val cfg by store.flow.collectAsStateWithLifecycle()
    var draft by remember { mutableStateOf<RuleDraft?>(null) }
    var noiseOpen by remember { mutableStateOf(false) }
    var confirmFullReset by remember { mutableStateOf(false) }
    val resetToast = stringResource(R.string.parcel_rules_reset_toast)

    ExpressiveGroup(title = stringResource(R.string.parcel_rules)) {
        if (cfg.user.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.parcel_rules_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
        cfg.user.forEach { rule ->
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .mintClickable(pressedScale = 0.98f) { draft = RuleDraft(rule) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 16.dp)) {
                        Text(rule.name.ifBlank { rule.template.take(12) }, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            rule.template,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // ui-lint-ok: 拆分点击行，点击整行编辑规则，右侧开关独立启停
                    Switch(rule.enabled, onCheckedChange = { store.upsert(rule.copy(enabled = it)) })
                }
            }
        }
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .mintClickable(pressedScale = 0.98f) {
                        draft = RuleDraft(ParcelRule(Ids.next(), "", ""), isNew = true)
                    }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.parcel_rule_add),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
    ExpressiveGroup(title = stringResource(R.string.parcel_rules_builtin)) {
        ParcelRuleEngine.BUILTIN.forEach { b ->
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .mintClickable(pressedScale = 0.98f) { draft = RuleDraft(b.copy(id = Ids.next(), builtin = false), originBuiltinId = b.id) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 16.dp)) {
                        Text(b.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            b.template,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // ui-lint-ok: 拆分点击行，点击整行编辑规则，右侧开关独立启停
                    Switch(b.id !in cfg.disabledBuiltins, onCheckedChange = { store.setBuiltinEnabled(b.id, it) })
                }
            }
        }
        if (cfg.disabledBuiltins.isNotEmpty()) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .mintClickable(pressedScale = 0.98f) { store.restoreBuiltinDefaults() }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.parcel_rules_restore_builtin),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
    ExpressiveGroup(title = stringResource(R.string.parcel_noise)) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    cfg.rejects.joinToString("，"),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .mintClickable(pressedScale = 0.98f) { noiseOpen = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.parcel_noise_edit),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
    if (cfg != ParcelRuleConfig()) {
        ExpressiveGroup {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .mintClickable(pressedScale = 0.98f) { confirmFullReset = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.parcel_rules_restore),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    draft?.let { RuleEditSheet(it, store) { draft = null } }
    if (noiseOpen) NoiseWordsSheet(store, cfg.rejects) { noiseOpen = false }
    if (confirmFullReset) {
        val noiseResetCount = if (cfg.rejects == ParcelRuleEngine.DEFAULT_REJECTS) 0 else cfg.rejects.size
        ConfirmDialog(
            title = stringResource(R.string.parcel_rules_reset_confirm_title),
            text =
                stringResource(
                    R.string.parcel_rules_reset_confirm_body,
                    cfg.user.size,
                    cfg.disabledBuiltins.size,
                    noiseResetCount,
                ),
            confirm = stringResource(R.string.parcel_rules_reset_confirm_action),
            danger = true,
            onConfirm = {
                actions.feedback(FeedbackEvent.DELETE)
                onFeedback?.invoke(FeedbackEvent.DELETE)
                store.restoreDefaults()
                actions.toast(resetToast)
            },
            onDismiss = { confirmFullReset = false },
        )
    }
}

/** 规则编辑 sheet：模板 + 截止语义 + 样本实测；内置规则保存即 fork。 */
@Composable
fun RuleEditSheet(
    draft: RuleDraft,
    store: ParcelRuleStore,
    onDismiss: () -> Unit,
) {
    val actions = LocalActions.current
    var rule by remember(draft) { mutableStateOf(draft.rule) }
    var sample by remember(draft) { mutableStateOf(draft.sample) }
    var confirmDelete by remember(draft) { mutableStateOf(false) }
    var showDiscardConfirm by remember(draft) { mutableStateOf(false) }
    val err = RuleTemplate.validate(rule.template, rule.deadline)
    val isDirty =
        isParcelRuleDraftDirty(
            rule = rule,
            sample = sample,
            initialRule = draft.rule,
            initialSample = draft.sample,
        )

    fun sampleCode(): String? {
        if (sample.isBlank() || err != null) return null
        val c = RuleTemplate.compile(rule.template)
        return c
            .find(sample)
            ?.groups
            ?.get("code")
            ?.value
            ?.takeIf { it.isNotBlank() }
    }

    MintBottomSheet(
        onDismissRequest = onDismiss,
        needsConfirmOnDismiss = isDirty,
        onDismissConfirmRequest = { showDiscardConfirm = true },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(if (draft.isNew || draft.originBuiltinId != null) R.string.parcel_rule_new_title else R.string.parcel_rule_edit_title),
                style = MaterialTheme.typography.titleMedium,
            )
            FieldText(stringResource(R.string.parcel_rule_name), rule.name, { rule = rule.copy(name = it) })
            FieldText(
                stringResource(R.string.parcel_rule_template),
                rule.template,
                { rule = rule.copy(template = it) },
                singleLine = false,
                minLines = 2,
                supporting = stringResource(R.string.parcel_rule_template_hint),
                isError = err != null,
            )
            FieldText(stringResource(R.string.parcel_rule_company), rule.company.orEmpty(), { rule = rule.copy(company = it.ifBlank { null }) })

            Text(stringResource(R.string.parcel_rule_deadline), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlatOptionGroup(
                options =
                    listOf(
                        DeadlineSpec.None to stringResource(R.string.parcel_deadline_none),
                        DeadlineSpec.AtTime() to stringResource(R.string.parcel_deadline_at),
                        DeadlineSpec.AddHours() to stringResource(R.string.parcel_deadline_hours),
                        DeadlineSpec.Const(rule.deadline.let { (it as? DeadlineSpec.Const)?.hours ?: 18 }) to stringResource(R.string.parcel_deadline_const),
                        DeadlineSpec.Closing() to stringResource(R.string.parcel_deadline_closing),
                    ),
                selected = rule.deadline,
                onSelect = { rule = rule.copy(deadline = it) },
            )
            if (rule.deadline is DeadlineSpec.Const) {
                val c = rule.deadline as DeadlineSpec.Const
                var hoursText by remember(draft.rule.id) { mutableStateOf(c.hours.toString()) }
                FieldText(
                    stringResource(R.string.parcel_deadline_const_hours),
                    hoursText,
                    { raw ->
                        val digits = raw.filter { it.isDigit() }.take(2)
                        hoursText = digits
                        digits.toIntOrNull()?.takeIf { it in 1..96 }?.let { h ->
                            rule = rule.copy(deadline = DeadlineSpec.Const(h))
                        }
                    },
                    number = true,
                )
            }

            FieldText(
                stringResource(R.string.parcel_rule_sample),
                sample,
                { sample = it },
                singleLine = false,
                minLines = 2,
                isError = sample.isNotBlank() && err == null && sampleCode() == null,
                supporting = if (sample.isNotBlank() && err == null) sampleCode()?.let { stringResource(R.string.parcel_rule_sample_ok, it) } ?: stringResource(R.string.parcel_rule_sample_bad) else null,
            )
            err?.let { e ->
                Text(
                    when (e) {
                        is RuleTemplate.Error.Empty -> stringResource(R.string.parcel_rule_err_empty)
                        is RuleTemplate.Error.NoCode -> stringResource(R.string.parcel_rule_err_no_code)
                        is RuleTemplate.Error.Unknown -> stringResource(R.string.parcel_rule_err_unknown, e.name)
                        is RuleTemplate.Error.Duplicate -> stringResource(R.string.parcel_rule_err_dup, e.name)
                        is RuleTemplate.Error.BadCap -> stringResource(R.string.parcel_rule_err_cap, e.name)
                        is RuleTemplate.Error.NoMatch -> stringResource(R.string.parcel_rule_sample_bad)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row {
                if (draft.originBuiltinId == null && !draft.isNew) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.parcel_rule_delete)) }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = {
                        val saved = rule.copy(enabled = true, builtin = false)
                        draft.originBuiltinId?.let { store.setBuiltinEnabled(it, false) }
                        store.upsert(saved)
                        onDismiss()
                    },
                    enabled = err == null && (sample.isBlank() || sampleCode() != null),
                ) { Text(stringResource(R.string.parcel_rule_save)) }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.parcel_rule_delete_confirm_title),
            text =
                stringResource(
                    R.string.parcel_rule_delete_confirm_body,
                    rule.name.ifBlank { rule.template.take(12) },
                ),
            confirm = stringResource(R.string.parcel_rule_delete_confirm_action),
            danger = true,
            onConfirm = {
                actions.feedback(FeedbackEvent.DELETE)
                store.remove(rule.id)
                onDismiss()
            },
            onDismiss = { confirmDelete = false },
        )
    }
    if (showDiscardConfirm) {
        DiscardChangesDialog(
            onConfirm = onDismiss,
            onDismiss = { showDiscardConfirm = false },
        )
    }
}

/** 噪声词编辑 sheet：逗号分隔，保存时全量替换。 */
@Composable
private fun NoiseWordsSheet(
    store: ParcelRuleStore,
    current: List<String>,
    onDismiss: () -> Unit,
) {
    val initialText = remember(current) { current.joinToString("，") }
    var text by remember(current) { mutableStateOf(initialText) }
    var showDiscardConfirm by remember(current) { mutableStateOf(false) }
    val isDirty = isNoiseWordsDraftDirty(text = text, initialText = initialText)

    fun requestDismiss() {
        if (isDirty) {
            showDiscardConfirm = true
        } else {
            onDismiss()
        }
    }

    MintBottomSheet(
        onDismissRequest = onDismiss,
        needsConfirmOnDismiss = isDirty,
        onDismissConfirmRequest = { showDiscardConfirm = true },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.parcel_noise_title), style = MaterialTheme.typography.titleMedium)
            FieldText(
                stringResource(R.string.parcel_noise),
                text,
                { text = it },
                singleLine = false,
                minLines = 2,
                supporting = stringResource(R.string.parcel_noise_desc),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = ::requestDismiss) { Text(stringResource(R.string.cancel)) }
                Button(onClick = {
                    store.setRejects(text.split("，", ","))
                    onDismiss()
                }) { Text(stringResource(R.string.parcel_rule_save)) }
            }
        }
    }

    if (showDiscardConfirm) {
        DiscardChangesDialog(
            onConfirm = onDismiss,
            onDismiss = { showDiscardConfirm = false },
        )
    }
}
