package app.goke.ui.screens

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.jxfw.JxfwGrade
import app.goke.core.parcel.ParcelRule
import app.goke.core.parcel.ParcelRuleEngine
import app.goke.core.repair.RepairLocationPreset
import app.goke.data.ParcelRuleConfig
import app.goke.data.ParcelRuleStore
import app.goke.data.Settings
import app.goke.jxfw.JxfwGradesState
import app.goke.ui.Actions
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.campus.RepairProfilesSheet
import app.goke.ui.components.ConfirmDialog
import app.goke.ui.components.ProvideMintModalScope
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi", application = SmokeTestApp::class)
class DestructiveConfirmGrammarTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @Test
    fun parcelRuleDeleteRequiresConfirmationAndPreservesOnCancel() {
        val store = ParcelRuleStore(ctx)
        val customRule = ParcelRule(id = "rule-confirm-test-1", name = "菜鸟驿站", template = "取件码{code}")
        store.upsert(customRule)
        var dismissed = false

        try {
            rule.setContent {
                val nav = rememberNav()
                val scope = rememberCoroutineScope()
                val actions = remember { Actions(app, scope, nav) }
                GokeTheme(Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalActions provides actions,
                        LocalNav provides nav,
                    ) {
                        RuleEditSheet(
                            draft = RuleDraft(rule = customRule, isNew = false),
                            store = store,
                            onDismiss = { dismissed = true },
                        )
                    }
                }
            }
            rule.waitForIdle()

            // Tap delete -> ConfirmDialog opens, rule is still intact
            rule.onNodeWithText(ctx.getString(R.string.parcel_rule_delete)).performScrollTo().performClick()
            rule.waitForIdle()
            rule.onNodeWithText(ctx.getString(R.string.parcel_rule_delete_confirm_title)).assertIsDisplayed()
            assertTrue(
                store.flow.value.user
                    .any { it.id == customRule.id },
            )
            assertFalse(dismissed)

            // Cancel preserves the rule
            rule.onNodeWithText(ctx.getString(R.string.cancel)).performClick()
            rule.waitForIdle()
            assertTrue(
                store.flow.value.user
                    .any { it.id == customRule.id },
            )
            assertFalse(dismissed)

            // Tap delete again and confirm -> removes rule and dismisses sheet
            rule.onNodeWithText(ctx.getString(R.string.parcel_rule_delete)).performScrollTo().performClick()
            rule.waitForIdle()
            rule.onNodeWithText(ctx.getString(R.string.parcel_rule_delete_confirm_action)).performClick()
            rule.waitForIdle()
            assertFalse(
                store.flow.value.user
                    .any { it.id == customRule.id },
            )
            assertTrue(dismissed)
        } finally {
            store.remove(customRule.id)
        }
    }

    @Test
    fun parcelRulesSectionSeparatesBuiltinRestoreFromConfirmedFullReset() {
        val store = ParcelRuleStore(ctx)
        store.restoreDefaults()
        val feedbackEvents = mutableListOf<FeedbackEvent>()
        val customRule1 = ParcelRule(id = "rule-reset-1", name = "菜鸟驿站", template = "取件码{code}")
        val customRule2 = ParcelRule(id = "rule-reset-2", name = "丰巢快递柜", template = "凭{code}取件")
        val builtinId = ParcelRuleEngine.BUILTIN.first().id
        val customRejects = listOf("广告", "营销")

        try {
            rule.setContent {
                val nav = rememberNav()
                val scope = rememberCoroutineScope()
                val actions = remember { Actions(app, scope, nav) }
                GokeTheme(Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalActions provides actions,
                        LocalNav provides nav,
                    ) {
                        ProvideMintModalScope {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                ParcelRulesSection(
                                    store = store,
                                    onFeedback = { feedbackEvents.add(it) },
                                )
                            }
                        }
                    }
                }
            }
            rule.waitForIdle()

            // Default state hides both built-in restore and destructive full reset
            rule.onAllNodesWithText(ctx.getString(R.string.parcel_rules_restore_builtin)).assertCountEquals(0)
            rule.onAllNodesWithText(ctx.getString(R.string.parcel_rules_restore)).assertCountEquals(0)

            // Mutate custom rules, built-in toggle, and noise words
            store.upsert(customRule1)
            store.upsert(customRule2)
            store.setBuiltinEnabled(builtinId, false)
            store.setRejects(customRejects)
            rule.waitForIdle()

            // Built-in restore only re-enables built-ins and preserves custom rules & noise words
            rule
                .onNodeWithText(ctx.getString(R.string.parcel_rules_restore_builtin))
                .performScrollTo()
                .performClick()
            rule.waitForIdle()
            assertTrue(store.value.disabledBuiltins.isEmpty())
            assertEquals(listOf(customRule1, customRule2), store.value.user)
            assertEquals(customRejects, store.value.rejects)
            assertTrue(feedbackEvents.isEmpty())
            rule.onAllNodesWithText(ctx.getString(R.string.parcel_rules_restore_builtin)).assertCountEquals(0)

            // Disable a built-in again so all three impact counts are non-zero
            store.setBuiltinEnabled(builtinId, false)
            rule.waitForIdle()

            // Tap full reset -> ConfirmDialog opens with exact counts; state stays intact
            rule
                .onNodeWithText(ctx.getString(R.string.parcel_rules_restore))
                .performScrollTo()
                .performClick()
            rule.waitForIdle()
            rule.onNodeWithText(ctx.getString(R.string.parcel_rules_reset_confirm_title)).assertIsDisplayed()
            rule
                .onNodeWithText(ctx.getString(R.string.parcel_rules_reset_confirm_body, 2, 1, 2))
                .assertIsDisplayed()
            assertEquals(2, store.value.user.size)
            assertEquals(setOf(builtinId), store.value.disabledBuiltins)
            assertEquals(customRejects, store.value.rejects)
            assertTrue(feedbackEvents.isEmpty())

            // Cancel preserves all state and emits no DELETE feedback
            rule.onNodeWithText(ctx.getString(R.string.cancel)).performClick()
            rule.waitForIdle()
            assertEquals(listOf(customRule1, customRule2), store.value.user)
            assertEquals(setOf(builtinId), store.value.disabledBuiltins)
            assertEquals(customRejects, store.value.rejects)
            assertTrue(feedbackEvents.isEmpty())

            // Confirm full reset -> wipes custom rules, re-enables built-ins, resets noise words, emits feedback & toast
            rule
                .onNodeWithText(ctx.getString(R.string.parcel_rules_restore))
                .performScrollTo()
                .performClick()
            rule.waitForIdle()
            rule.onNodeWithText(ctx.getString(R.string.parcel_rules_reset_confirm_action)).performClick()
            rule.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(ParcelRuleConfig(), store.value)
            assertTrue(store.value.user.isEmpty())
            assertTrue(store.value.disabledBuiltins.isEmpty())
            assertEquals(ParcelRuleEngine.DEFAULT_REJECTS, store.value.rejects)
            assertEquals(listOf(FeedbackEvent.DELETE), feedbackEvents)
            assertEquals(ctx.getString(R.string.parcel_rules_reset_toast), ShadowToast.getTextOfLatestToast())
            rule.onAllNodesWithText(ctx.getString(R.string.parcel_rules_restore_builtin)).assertCountEquals(0)
            rule.onAllNodesWithText(ctx.getString(R.string.parcel_rules_restore)).assertCountEquals(0)
        } finally {
            store.restoreDefaults()
        }
    }

    @Test
    fun gradesSimulatorResetAndPlannedCourseDeleteConfirmAndEmitDeleteFeedback() {
        val feedbackEvents = mutableListOf<FeedbackEvent>()
        val sampleGrades =
            listOf(
                JxfwGrade(
                    term = "202501",
                    code = "CS101",
                    name = "高等数学 A",
                    category = "公共基础课",
                    credit = 4.0,
                    score = "84",
                    gpa = 3.4,
                ),
            )

        rule.setContent {
            GokeTheme(Settings()) {
                GradesContent(
                    loggedIn = true,
                    gradesState = JxfwGradesState(grades = sampleGrades),
                    onBack = {},
                    onOpenJxfw = {},
                    onRefresh = {},
                    onOpenEval = {},
                    onFeedback = { feedbackEvents.add(it) },
                )
            }
        }
        rule.waitForIdle()

        // Enable simulator and add a planned course
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_title)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_add_planned)).performScrollTo().performClick()
        rule.waitForIdle()
        val inputs = rule.onAllNodes(hasSetTextAction())
        val count = inputs.fetchSemanticsNodes().size
        inputs[count - 3].performTextInput("编译原理")
        inputs[count - 2].performTextClearance()
        inputs[count - 2].performTextInput("3")
        inputs[count - 1].performTextClearance()
        inputs[count - 1].performTextInput("92")
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_planned_save)).performClick()
        rule.waitForIdle()

        val plannedRowText = ctx.getString(R.string.grades_sim_planned_name_prefix, "编译原理")
        rule.onNodeWithText(plannedRowText).performScrollTo().assertIsDisplayed()

        // Tap reset -> Cancel keeps planned course and emits no DELETE feedback
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_reset)).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_reset_confirm_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.cancel)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(plannedRowText).performScrollTo().assertIsDisplayed()
        assertTrue(feedbackEvents.isEmpty())

        // Open planned course edit sheet -> tap delete -> Cancel preserves it
        rule.onNodeWithText(plannedRowText).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_planned_delete)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_planned_delete_confirm_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.cancel)).performClick()
        rule.waitForIdle()
        assertTrue(feedbackEvents.isEmpty())

        // Confirm planned course deletion -> removes course and emits FeedbackEvent.DELETE
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_planned_delete)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.grades_sim_planned_delete_confirm_action)).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(plannedRowText).assertCountEquals(0)
        assertEquals(listOf(FeedbackEvent.DELETE), feedbackEvents)
    }

    @Test
    fun repairPresetDeleteRequiresConfirmationAndPreservesOnCancel() {
        val originalSettings = app.settings.value
        val preset =
            RepairLocationPreset(
                id = "preset-1",
                label = "东区西三 302",
                schoolId = "1",
                schoolName = "大学城校区",
                buildingId = "10",
                buildingName = "西三宿舍",
                address = "302室",
            )
        app.settings.update {
            it.copy(
                repairDraftPrefs =
                    it.repairDraftPrefs.copy(
                        presets = listOf(preset),
                        activePresetId = preset.id,
                    ),
            )
        }
        try {
            rule.setContent {
                var pendingDelete by remember { mutableStateOf<RepairLocationPreset?>(null) }
                GokeTheme(Settings()) {
                    RepairProfilesSheet(
                        prefs = app.settings.value.repairDraftPrefs,
                        savedPhone = "13800138000",
                        onDismiss = {},
                        onSelectProfile = {},
                        onAddProfile = {},
                        onEditProfile = {},
                        onDeleteProfile = { pendingDelete = it },
                    )
                    pendingDelete?.let { target ->
                        ConfirmDialog(
                            title = ctx.getString(R.string.repair_preset_delete_confirm_title),
                            text = ctx.getString(R.string.repair_preset_delete_confirm_body, target.label),
                            confirm = ctx.getString(R.string.repair_preset_delete_confirm_action),
                            danger = true,
                            onConfirm = {
                                app.settings.update { cur ->
                                    cur.copy(
                                        repairDraftPrefs =
                                            cur.repairDraftPrefs.copy(
                                                presets = cur.repairDraftPrefs.presets.filterNot { it.id == target.id },
                                            ),
                                    )
                                }
                            },
                            onDismiss = { pendingDelete = null },
                        )
                    }
                }
            }
            rule.waitForIdle()

            // Tap delete icon -> opens ConfirmDialog, preset still exists
            rule.onNodeWithContentDescription(ctx.getString(R.string.repair_preset_delete)).performClick()
            rule.waitForIdle()
            rule.onNodeWithText(ctx.getString(R.string.repair_preset_delete_confirm_title)).assertIsDisplayed()
            assertEquals(1, app.settings.value.repairDraftPrefs.presets.size)

            // Cancel preserves preset
            rule.onNodeWithText(ctx.getString(R.string.cancel)).performClick()
            rule.waitForIdle()
            assertEquals(1, app.settings.value.repairDraftPrefs.presets.size)

            // Confirm removes preset
            rule.onNodeWithContentDescription(ctx.getString(R.string.repair_preset_delete)).performClick()
            rule.waitForIdle()
            rule.onNodeWithText(ctx.getString(R.string.repair_preset_delete_confirm_action)).performClick()
            rule.waitForIdle()
            assertTrue(
                app.settings.value.repairDraftPrefs.presets
                    .isEmpty(),
            )
        } finally {
            app.settings.update { originalSettings }
        }
    }
}
