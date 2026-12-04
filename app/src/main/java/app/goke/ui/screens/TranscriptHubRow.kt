package app.goke.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.goke.R
import app.goke.ui.FeedbackEvent
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Route
import app.goke.ui.components.NavRow
import app.goke.ui.icons.Notes
import kotlinx.coroutines.launch

/**
 * 「我的」里的「成绩单直查」：只一行标题、无说明。
 *
 * 点击即向教务申请一次成绩单（只发起、不提交），结果并入本地成绩缓存后跳到「成绩与绩点」页展示。
 */
@Composable
internal fun TranscriptNavRow() {
    val app = LocalApp.current
    val actions = LocalActions.current
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    NavRow(
        title = stringResource(R.string.me_hub_transcript_title),
        icon = Icons.Rounded.Notes,
    ) {
        nav.push(Route.Grades)
        scope.launch {
            app.jxfw
                .refreshGradesViaTranscript()
                .onSuccess { actions.feedback(FeedbackEvent.SUCCESS) }
                .onFailure { actions.toast(ctx.getString(R.string.transcript_failed_toast)) }
        }
    }
}
