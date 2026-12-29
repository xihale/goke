package app.goke.ui.screens

import app.goke.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPermissionGateTest {
    private val reminderToggles =
        listOf(
            ReminderToggle.REMIND_COURSE,
            ReminderToggle.REMIND_EXAM,
            ReminderToggle.REMIND_TASK,
            ReminderToggle.REMIND_EVENT,
            ReminderToggle.LIVE_CLASS,
            ReminderToggle.DAILY_DIGEST,
            ReminderToggle.EVENING_DIGEST,
            ReminderToggle.QUICK_ADD_NOTIF,
        )

    @Test
    fun allEightReminderSwitchesGateOnApi33WhenPostNotificationsDenied() {
        val blocked =
            ReminderPermissionSnapshot(
                canPostNotifications = false,
                areNotificationsEnabled = false,
                dndAccessGranted = true,
            )
        for (toggle in reminderToggles) {
            val transition =
                ReminderPermissionGate.onToggleRequested(
                    state = ReminderPermissionGate.initialState(blocked),
                    toggle = toggle,
                    targetEnabled = true,
                    snapshot = blocked,
                    sdkInt = 33,
                )
            assertEquals(ReminderToggleAction.RequestPostNotifications, transition.action)
            assertEquals(toggle, transition.state.pendingToggle)
            assertEquals(PendingPermissionStage.AWAITING_RUNTIME_PROMPT, transition.state.pendingStage)
        }
    }

    @Test
    fun allEightReminderSwitchesShowSettingsFallbackBelowApi33WhenNotificationsBlocked() {
        val blocked =
            ReminderPermissionSnapshot(
                canPostNotifications = true,
                areNotificationsEnabled = false,
                dndAccessGranted = true,
            )
        for (toggle in reminderToggles) {
            val transition =
                ReminderPermissionGate.onToggleRequested(
                    state = ReminderPermissionGate.initialState(blocked),
                    toggle = toggle,
                    targetEnabled = true,
                    snapshot = blocked,
                    sdkInt = 32,
                )
            assertEquals(ReminderToggleAction.None, transition.action)
            assertEquals(toggle, transition.state.pendingToggle)
            assertEquals(PendingPermissionStage.NEEDS_SETTINGS_RECOVERY, transition.state.pendingStage)
            assertTrue(transition.state.showNotificationRecoveryBanner)
            assertTrue(transition.state.shouldShowNotificationCard(hasEnabledReminder = false))
        }
    }

    @Test
    fun api33WithCanPostTrueButAreNotificationsEnabledFalseShowsSettingsFallback() {
        val blocked =
            ReminderPermissionSnapshot(
                canPostNotifications = true,
                areNotificationsEnabled = false,
                dndAccessGranted = true,
            )
        val transition =
            ReminderPermissionGate.onToggleRequested(
                state = ReminderPermissionGate.initialState(blocked),
                toggle = ReminderToggle.REMIND_COURSE,
                targetEnabled = true,
                snapshot = blocked,
                sdkInt = 34,
            )
        assertEquals(ReminderToggleAction.None, transition.action)
        assertEquals(ReminderToggle.REMIND_COURSE, transition.state.pendingToggle)
        assertEquals(PendingPermissionStage.NEEDS_SETTINGS_RECOVERY, transition.state.pendingStage)
        assertTrue(transition.state.showNotificationRecoveryBanner)
    }

    @Test
    fun turningAnyToggleOffSucceedsImmediatelyWithoutPermissions() {
        val allBlocked =
            ReminderPermissionSnapshot(
                canPostNotifications = false,
                areNotificationsEnabled = false,
                dndAccessGranted = false,
            )
        for (toggle in ReminderToggle.entries) {
            val transition =
                ReminderPermissionGate.onToggleRequested(
                    state =
                        ReminderPermissionUiState(
                            notificationsReady = false,
                            dndAccessGranted = false,
                            pendingToggle = toggle,
                            pendingStage = PendingPermissionStage.NEEDS_SETTINGS_RECOVERY,
                        ),
                    toggle = toggle,
                    targetEnabled = false,
                    snapshot = allBlocked,
                    sdkInt = 35,
                )
            assertEquals(ReminderToggleAction.CommitToggle(toggle, enabled = false), transition.action)
            assertNull(transition.state.pendingToggle)
            assertEquals(PendingPermissionStage.NONE, transition.state.pendingStage)
        }
    }

    @Test
    fun runtimePermissionGrantedCommitsPendingReminderToggleAndClearsBanner() {
        val blocked =
            ReminderPermissionSnapshot(
                canPostNotifications = false,
                areNotificationsEnabled = false,
                dndAccessGranted = true,
            )
        val requested =
            ReminderPermissionGate.onToggleRequested(
                state = ReminderPermissionGate.initialState(blocked),
                toggle = ReminderToggle.DAILY_DIGEST,
                targetEnabled = true,
                snapshot = blocked,
                sdkInt = 33,
            )
        val grantedSnapshot =
            ReminderPermissionSnapshot(
                canPostNotifications = true,
                areNotificationsEnabled = true,
                dndAccessGranted = true,
            )
        val result =
            ReminderPermissionGate.onNotificationPermissionResult(
                state = requested.state,
                granted = true,
                snapshot = grantedSnapshot,
            )
        assertEquals(
            ReminderToggleAction.CommitToggle(ReminderToggle.DAILY_DIGEST, enabled = true),
            result.action,
        )
        assertNull(result.state.pendingToggle)
        assertEquals(PendingPermissionStage.NONE, result.state.pendingStage)
        assertFalse(result.state.showNotificationRecoveryBanner)
        assertFalse(result.state.shouldShowNotificationCard(hasEnabledReminder = true))
    }

    @Test
    fun runtimePermissionDeniedShowsBannerAndReturningFromSettingsWithAccessCommitsPendingToggle() {
        val blocked =
            ReminderPermissionSnapshot(
                canPostNotifications = false,
                areNotificationsEnabled = false,
                dndAccessGranted = true,
            )
        val requested =
            ReminderPermissionGate.onToggleRequested(
                state = ReminderPermissionGate.initialState(blocked),
                toggle = ReminderToggle.LIVE_CLASS,
                targetEnabled = true,
                snapshot = blocked,
                sdkInt = 35,
            )
        // ON_RESUME fired while dialog is closing must not discard pending toggle before callback.
        val midResume = ReminderPermissionGate.onResume(requested.state, blocked)
        assertEquals(ReminderToggleAction.None, midResume.action)
        assertEquals(ReminderToggle.LIVE_CLASS, midResume.state.pendingToggle)

        val denied =
            ReminderPermissionGate.onNotificationPermissionResult(
                state = midResume.state,
                granted = false,
                snapshot = blocked,
            )
        assertEquals(ReminderToggleAction.None, denied.action)
        assertEquals(ReminderToggle.LIVE_CLASS, denied.state.pendingToggle)
        assertEquals(PendingPermissionStage.NEEDS_SETTINGS_RECOVERY, denied.state.pendingStage)
        assertTrue(denied.state.showNotificationRecoveryBanner)

        val openSettings = ReminderPermissionGate.onOpenNotificationSettings(denied.state)
        assertEquals(ReminderToggleAction.OpenNotificationSettings, openSettings.action)
        assertEquals(PendingPermissionStage.AWAITING_SETTINGS_RETURN, openSettings.state.pendingStage)

        val enabledSnapshot =
            ReminderPermissionSnapshot(
                canPostNotifications = true,
                areNotificationsEnabled = true,
                dndAccessGranted = true,
            )
        val resumed = ReminderPermissionGate.onResume(openSettings.state, enabledSnapshot)
        assertEquals(
            ReminderToggleAction.CommitToggle(ReminderToggle.LIVE_CLASS, enabled = true),
            resumed.action,
        )
        assertNull(resumed.state.pendingToggle)
        assertEquals(PendingPermissionStage.NONE, resumed.state.pendingStage)
        assertFalse(resumed.state.showNotificationRecoveryBanner)
    }

    @Test
    fun returningFromNotificationSettingsWithoutGrantClearsPendingAndKeepsRecoveryBanner() {
        val blocked =
            ReminderPermissionSnapshot(
                canPostNotifications = true,
                areNotificationsEnabled = false,
                dndAccessGranted = true,
            )
        val requested =
            ReminderPermissionGate.onToggleRequested(
                state = ReminderPermissionGate.initialState(blocked),
                toggle = ReminderToggle.QUICK_ADD_NOTIF,
                targetEnabled = true,
                snapshot = blocked,
                sdkInt = 31,
            )
        val opened = ReminderPermissionGate.onOpenNotificationSettings(requested.state)
        val resumed = ReminderPermissionGate.onResume(opened.state, blocked)
        assertEquals(ReminderToggleAction.None, resumed.action)
        assertNull(resumed.state.pendingToggle)
        assertEquals(PendingPermissionStage.NONE, resumed.state.pendingStage)
        assertTrue(resumed.state.showNotificationRecoveryBanner)
        assertTrue(resumed.state.shouldShowNotificationCard(hasEnabledReminder = false))
    }

    @Test
    fun autoMuteWithoutDndOpensSettingsAndCommitsOnResumeOnlyWhenGranted() {
        val dndDenied =
            ReminderPermissionSnapshot(
                canPostNotifications = true,
                areNotificationsEnabled = true,
                dndAccessGranted = false,
            )
        val requested =
            ReminderPermissionGate.onToggleRequested(
                state = ReminderPermissionGate.initialState(dndDenied),
                toggle = ReminderToggle.AUTO_MUTE,
                targetEnabled = true,
                snapshot = dndDenied,
                sdkInt = 35,
            )
        assertEquals(ReminderToggleAction.OpenDndSettings, requested.action)
        assertEquals(ReminderToggle.AUTO_MUTE, requested.state.pendingToggle)
        assertEquals(PendingPermissionStage.AWAITING_SETTINGS_RETURN, requested.state.pendingStage)

        // Return without granting DND access -> autoMute stays off, pending clears, retry banner shows.
        val resumedDenied = ReminderPermissionGate.onResume(requested.state, dndDenied)
        assertEquals(ReminderToggleAction.None, resumedDenied.action)
        assertNull(resumedDenied.state.pendingToggle)
        assertTrue(resumedDenied.state.showDndRecoveryBanner)
        assertTrue(resumedDenied.state.shouldShowDndCard(autoMuteEnabled = false))

        // Tap retry button in DND banner -> opens DND settings with pending AUTO_MUTE.
        val retry = ReminderPermissionGate.onOpenDndSettings(resumedDenied.state, autoMuteEnabled = false)
        assertEquals(ReminderToggleAction.OpenDndSettings, retry.action)
        assertEquals(ReminderToggle.AUTO_MUTE, retry.state.pendingToggle)

        // Return with DND access granted -> commits autoMute = true and hides banner.
        val dndGranted = dndDenied.copy(dndAccessGranted = true)
        val resumedGranted = ReminderPermissionGate.onResume(retry.state, dndGranted)
        assertEquals(
            ReminderToggleAction.CommitToggle(ReminderToggle.AUTO_MUTE, enabled = true),
            resumedGranted.action,
        )
        assertNull(resumedGranted.state.pendingToggle)
        assertFalse(resumedGranted.state.showDndRecoveryBanner)
        assertFalse(resumedGranted.state.shouldShowDndCard(autoMuteEnabled = true))
    }

    @Test
    fun revokedPermissionsOutsideAppExposeRecoveryCardsOnResume() {
        val allGranted =
            ReminderPermissionSnapshot(
                canPostNotifications = true,
                areNotificationsEnabled = true,
                dndAccessGranted = true,
            )
        val initial = ReminderPermissionGate.initialState(allGranted)
        assertFalse(initial.shouldShowNotificationCard(hasEnabledReminder = true))
        assertFalse(initial.shouldShowDndCard(autoMuteEnabled = true))

        val revoked =
            ReminderPermissionSnapshot(
                canPostNotifications = true,
                areNotificationsEnabled = false,
                dndAccessGranted = false,
            )
        val resumedRevoked = ReminderPermissionGate.onResume(initial, revoked)
        assertEquals(ReminderToggleAction.None, resumedRevoked.action)
        assertTrue(resumedRevoked.state.shouldShowNotificationCard(hasEnabledReminder = true))
        assertFalse(resumedRevoked.state.shouldShowNotificationCard(hasEnabledReminder = false))
        assertTrue(resumedRevoked.state.shouldShowDndCard(autoMuteEnabled = true))
        assertFalse(resumedRevoked.state.shouldShowDndCard(autoMuteEnabled = false))

        val restored = ReminderPermissionGate.onResume(resumedRevoked.state, allGranted)
        assertFalse(restored.state.shouldShowNotificationCard(hasEnabledReminder = true))
        assertFalse(restored.state.shouldShowDndCard(autoMuteEnabled = true))
    }

    @Test
    fun applyToggleAndHasAnyReminderEnabledCoverAllSwitches() {
        val base =
            Settings(
                remindCourse = false,
                remindExam = false,
                remindTask = false,
                remindEvent = false,
                liveClassEnabled = false,
                dailyDigest = false,
                eveningDigest = false,
                quickAddNotif = false,
                autoMute = false,
            )
        assertFalse(ReminderPermissionGate.hasAnyReminderEnabled(base))

        for (toggle in reminderToggles) {
            val enabled = ReminderPermissionGate.applyToggle(base, toggle, enabled = true)
            assertTrue("Expected hasAnyReminderEnabled=true for $toggle", ReminderPermissionGate.hasAnyReminderEnabled(enabled))
            val disabled = ReminderPermissionGate.applyToggle(enabled, toggle, enabled = false)
            assertEquals(base, disabled)
        }

        val autoMuteOn = ReminderPermissionGate.applyToggle(base, ReminderToggle.AUTO_MUTE, enabled = true)
        assertTrue(autoMuteOn.autoMute)
        assertFalse(ReminderPermissionGate.hasAnyReminderEnabled(autoMuteOn))
    }
}
