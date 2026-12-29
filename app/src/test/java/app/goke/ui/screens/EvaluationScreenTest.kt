package app.goke.ui.screens

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.campus.JxfwAdapter
import app.goke.core.jxfw.EvalBatchResult
import app.goke.core.jxfw.EvalForm
import app.goke.core.jxfw.EvalItem
import app.goke.core.jxfw.EvalOption
import app.goke.core.jxfw.EvalPreset
import app.goke.core.jxfw.EvalQuestion
import app.goke.data.Settings
import app.goke.jxfw.JxfwEvalBatchFailure
import app.goke.jxfw.JxfwEvalBatchPhase
import app.goke.jxfw.JxfwEvaluationState
import app.goke.jxfw.JxfwState
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.Tab
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h1200dp-xxhdpi", application = SmokeTestApp::class)
class EvaluationScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun sampleItem(
        pdm: String,
        courseName: String,
        evaluated: Boolean = false,
    ): EvalItem =
        EvalItem(
            pdm = pdm,
            wjdm = "102225",
            term = "202601",
            targetType = "1",
            evalType = "1",
            targetId = "t$pdm",
            targetCode = "t$pdm",
            teacherName = "老师$pdm",
            coursePlatformId = "c$pdm",
            courseName = courseName,
            linkCode = "01",
            linkName = "理论教学",
            scheduleType = "0",
            requireImpression = false,
            minScoreForReason = 60,
            maxScoreForReason = null,
            impressionRatio = "50",
            impressionLabel = "",
            hasComment = true,
            commentLabel = "意见：",
            questionnaireType = "2",
            surveyIndicator = "0",
            evaluatedCount = 5,
            evaluated = evaluated,
        )

    private fun withFakeJxfw(
        fake: JxfwAdapter,
        block: () -> Unit,
    ) {
        app.setJxfwForTest(fake)
        try {
            block()
        } finally {
            app.setJxfwForTest(null)
        }
    }

    @Test
    fun `shouldTriggerBatchSuccessFeedback gates on submitted gt 0 and failed eq 0`() {
        assertTrue(shouldTriggerBatchSuccessFeedback(EvalBatchResult(submitted = 2, failed = 0)))
        assertFalse(shouldTriggerBatchSuccessFeedback(EvalBatchResult(submitted = 0, failed = 0)))
        assertFalse(shouldTriggerBatchSuccessFeedback(EvalBatchResult(submitted = 2, failed = 1)))
        assertFalse(shouldTriggerBatchSuccessFeedback(EvalBatchResult(submitted = 0, failed = 3)))
    }

    @Test
    fun `EvalSummaryCard renders phase specific progress strings for prefetching and submitting`() {
        val items = listOf(sampleItem("1", "高等数学"), sampleItem("2", "线性代数"))
        var evalState by
            mutableStateOf(
                JxfwEvaluationState(
                    term = "202601",
                    items = items,
                    batchPhase = JxfwEvalBatchPhase.PREFETCHING,
                    batchDone = 1,
                    batchTotal = 2,
                ),
            )

        rule.setContent {
            GokeTheme(Settings()) {
                EvaluationContent(
                    loggedIn = true,
                    evalState = evalState,
                    preset = EvalPreset.EXCELLENT,
                    onPresetChange = {},
                    onBack = {},
                    onOpenJxfw = {},
                    onRefresh = {},
                    onRequestBatch = {},
                    onOpenItem = {},
                    onStartCaptcha = {},
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.eval_batch_prefetch_progress, 1, 2)).assertIsDisplayed()

        rule.runOnIdle {
            evalState =
                evalState.copy(
                    batchPhase = JxfwEvalBatchPhase.SUBMITTING,
                    batchDone = 2,
                    batchTotal = 2,
                )
        }
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.eval_batch_progress, 2, 2)).assertIsDisplayed()
    }

    @Test
    fun `EvaluationContent renders persistent failure card with tap to open and dismiss`() {
        val failedItem = sampleItem("201", "离散数学")
        val okItem = sampleItem("202", "数据结构", evaluated = true)
        var openedItem: EvalItem? = null
        var dismissed = 0

        rule.setContent {
            GokeTheme(Settings()) {
                EvaluationContent(
                    loggedIn = true,
                    evalState =
                        JxfwEvaluationState(
                            term = "202601",
                            items = listOf(failedItem, okItem),
                            batchFailures =
                                listOf(
                                    JxfwEvalBatchFailure(
                                        pdm = "201",
                                        courseName = "离散数学",
                                        message = "暂未到评教时间",
                                    ),
                                ),
                        ),
                    preset = EvalPreset.EXCELLENT,
                    onPresetChange = {},
                    onBack = {},
                    onOpenJxfw = {},
                    onRefresh = {},
                    onRequestBatch = {},
                    onOpenItem = { openedItem = it },
                    onStartCaptcha = {},
                    onDismissBatchFailures = { dismissed++ },
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.eval_batch_failures_title, 1)).assertIsDisplayed()
        rule.onNodeWithText("暂未到评教时间").assertIsDisplayed()

        rule.onNodeWithText("暂未到评教时间").performClick()
        rule.waitForIdle()
        assertEquals(failedItem, openedItem)

        rule.onNodeWithText(ctx.getString(R.string.eval_batch_failures_dismiss)).performClick()
        rule.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun `EvalBatchFailuresCard maps raw exceptions while preserving clean Chinese portal rejections`() {
        val item1 = sampleItem("211", "离散数学")
        val item2 = sampleItem("212", "操作系统")
        val item3 = sampleItem("213", "计算机网络")

        rule.setContent {
            GokeTheme(Settings()) {
                EvaluationContent(
                    loggedIn = true,
                    evalState =
                        JxfwEvaluationState(
                            term = "202601",
                            items = listOf(item1, item2, item3),
                            batchFailures =
                                listOf(
                                    JxfwEvalBatchFailure(
                                        pdm = "211",
                                        courseName = "离散数学",
                                        message = "还未到结课时间!",
                                    ),
                                    JxfwEvalBatchFailure(
                                        pdm = "212",
                                        courseName = "操作系统",
                                        message = "java.net.SocketTimeoutException: Read timed out",
                                    ),
                                    JxfwEvalBatchFailure(
                                        pdm = "213",
                                        courseName = "计算机网络",
                                        message = "Unable to resolve host \"jxfw.gdut.edu.cn\"",
                                    ),
                                ),
                        ),
                    preset = EvalPreset.EXCELLENT,
                    onPresetChange = {},
                    onBack = {},
                    onOpenJxfw = {},
                    onRefresh = {},
                    onRequestBatch = {},
                    onOpenItem = {},
                    onStartCaptcha = {},
                    onDismissBatchFailures = {},
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("还未到结课时间!").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.error_banner_timeout)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.error_banner_network)).assertIsDisplayed()
        rule.onAllNodesWithText("SocketTimeoutException", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("Unable to resolve host", substring = true).assertCountEquals(0)
    }

    @Test
    fun `EvaluationScreen omits success feedback on partial failure and triggers it on full success`() {
        val item = sampleItem("301", "大学物理")
        val jxfwFlow = MutableStateFlow(JxfwState(username = "3125000001", term = "202601"))
        val evalFlow =
            MutableStateFlow(
                JxfwEvaluationState(
                    term = "202601",
                    items = listOf(item),
                    fetchedAt = 1L,
                ),
            )
        var nextBatchResult =
            EvalBatchResult(
                submitted = 0,
                failed = 1,
                errors = listOf("大学物理" to "提交失败"),
            )
        val fake =
            object : JxfwAdapter by app.jxfw {
                override val isSupported: Boolean = true
                override val state: StateFlow<JxfwState> = jxfwFlow.asStateFlow()
                override val evalState: StateFlow<JxfwEvaluationState> = evalFlow.asStateFlow()

                override suspend fun loadEvaluationForm(item: EvalItem): Result<EvalForm> =
                    Result.success(
                        EvalForm(
                            item = item,
                            questions =
                                listOf(
                                    EvalQuestion(
                                        id = "q1",
                                        number = "1",
                                        title = "教学清晰",
                                        type = "1",
                                        weight = 100.0,
                                        options = listOf(EvalOption("o1", "q1", 1, "完全做到", 100)),
                                    ),
                                ),
                        ),
                    )

                override suspend fun submitAllEvaluations(
                    preset: EvalPreset,
                    comment: String,
                ): Result<EvalBatchResult> {
                    if (nextBatchResult.failed > 0) {
                        evalFlow.value =
                            evalFlow.value.copy(
                                batchFailures =
                                    listOf(JxfwEvalBatchFailure(item.pdm, item.courseName, "提交失败")),
                            )
                    } else {
                        evalFlow.value =
                            evalFlow.value.copy(
                                batchFailures = emptyList(),
                            )
                    }
                    return Result.success(nextBatchResult)
                }

                override fun clearEvalBatchFailures() {
                    evalFlow.value = evalFlow.value.copy(batchFailures = emptyList())
                }
            }

        var feedbackCalls = 0
        withFakeJxfw(fake) {
            val nav = Nav(initialTab = Tab.ME)
            val actions =
                Actions(app, app.scope, nav, viewProvider = {
                    feedbackCalls++
                    null
                })

            rule.setContent {
                GokeTheme(Settings()) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalNav provides nav,
                        LocalActions provides actions,
                    ) {
                        EvaluationScreen(onBack = {})
                    }
                }
            }
            rule.waitForIdle()

            // 部分/全部失败时不触发 SUCCESS 反馈，并展示持久失败卡片
            rule.onNodeWithText(ctx.getString(R.string.eval_batch_action)).performClick()
            rule.waitForIdle()
            rule.onNodeWithText(ctx.getString(R.string.eval_submit)).performClick()
            rule.waitForIdle()
            assertEquals(0, feedbackCalls)
            rule.onNodeWithText("提交失败").assertIsDisplayed()

            // 全部成功时触发 SUCCESS 反馈并清空失败卡片
            nextBatchResult = EvalBatchResult(submitted = 1, failed = 0)
            rule.onNodeWithText(ctx.getString(R.string.eval_batch_action)).performClick()
            rule.waitForIdle()
            rule.onNodeWithText(ctx.getString(R.string.eval_submit)).performClick()
            rule.waitForIdle()
            assertEquals(1, feedbackCalls)
            rule.onAllNodesWithText("提交失败").assertCountEquals(0)
        }
    }
}
