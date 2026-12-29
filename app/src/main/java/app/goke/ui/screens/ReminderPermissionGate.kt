package app.goke.ui.screens

import app.goke.data.Settings

internal enum class ReminderToggle(
    val requiresDnd: Boolean = false,
) {
    REMIND_COURSE,
    REMIND_EXAM,
    REMIND_TASK,
    REMIND_EVENT,
    LIVE_CLASS,
    DAILY_DIGEST,
    EVENING_DIGEST,
    QUICK_ADD_NOTIF,
    AUTO_MUTE(requiresDnd = true),
}

internal enum class PendingPermissionStage {
    NONE,
    AWAITING_RUNTIME_PROMPT,
    NEEDS_SETTINGS_RECOVERY,
    AWAITING_SETTINGS_RETURN,
}

internal data class ReminderPermissionSnapshot(
    val canPostNotifications: Boolean,
    val areNotificationsEnabled: Boolean,
    val dndAccessGranted: Boolean,
) {
    val notificationsReady: Boolean
        get() = canPostNotifications && areNotificationsEnabled
}

internal data class ReminderPermissionUiState(
    val notificationsReady: Boolean = true,
    val dndAccessGranted: Boolean = true,
    val pendingToggle: ReminderToggle? = null,
    val pendingStage: PendingPermissionStage = PendingPermissionStage.NONE,
    val showNotificationRecoveryBanner: Boolean = false,
    val showDndRecoveryBanner: Boolean = false,
) {
    fun shouldShowNotificationCard(hasEnabledReminder: Boolean): Boolean = !notificationsReady && (hasEnabledReminder || showNotificationRecoveryBanner)

    fun shouldShowDndCard(autoMuteEnabled: Boolean): Boolean = !dndAccessGranted && (autoMuteEnabled || showDndRecoveryBanner)
}

internal sealed interface ReminderToggleAction {
    data class CommitToggle(
        val toggle: ReminderToggle,
        val enabled: Boolean,
    ) : ReminderToggleAction

    data object RequestPostNotifications : ReminderToggleAction

    data object OpenNotificationSettings : ReminderToggleAction

    data object OpenDndSettings : ReminderToggleAction

    data object None : ReminderToggleAction
}

internal data class ReminderPermissionTransition(
    val state: ReminderPermissionUiState,
    val action: ReminderToggleAction = ReminderToggleAction.None,
)

internal object ReminderPermissionGate {
    private const val ANDROID_13_API = 33

    fun initialState(snapshot: ReminderPermissionSnapshot): ReminderPermissionUiState =
        ReminderPermissionUiState(
            notificationsReady = snapshot.notificationsReady,
            dndAccessGranted = snapshot.dndAccessGranted,
        )

    fun hasAnyReminderEnabled(settings: Settings): Boolean =
        settings.remindCourse ||
            settings.remindExam ||
            settings.remindTask ||
            settings.remindEvent ||
            settings.liveClassEnabled ||
            settings.dailyDigest ||
            settings.eveningDigest ||
            settings.quickAddNotif

    fun applyToggle(
        settings: Settings,
        toggle: ReminderToggle,
        enabled: Boolean,
    ): Settings =
        when (toggle) {
            ReminderToggle.REMIND_COURSE -> settings.copy(remindCourse = enabled)
            ReminderToggle.REMIND_EXAM -> settings.copy(remindExam = enabled)
            ReminderToggle.REMIND_TASK -> settings.copy(remindTask = enabled)
            ReminderToggle.REMIND_EVENT -> settings.copy(remindEvent = enabled)
            ReminderToggle.LIVE_CLASS -> settings.copy(liveClassEnabled = enabled)
            ReminderToggle.DAILY_DIGEST -> settings.copy(dailyDigest = enabled)
            ReminderToggle.EVENING_DIGEST -> settings.copy(eveningDigest = enabled)
            ReminderToggle.QUICK_ADD_NOTIF -> settings.copy(quickAddNotif = enabled)
            ReminderToggle.AUTO_MUTE -> settings.copy(autoMute = enabled)
        }

    fun onToggleRequested(
        state: ReminderPermissionUiState,
        toggle: ReminderToggle,
        targetEnabled: Boolean,
        snapshot: ReminderPermissionSnapshot,
        sdkInt: Int,
    ): ReminderPermissionTransition {
        val synced = syncSnapshot(state, snapshot)
        if (!targetEnabled) {
            val nextState =
                if (synced.pendingToggle == toggle) {
                    synced.copy(pendingToggle = null, pendingStage = PendingPermissionStage.NONE)
                } else {
                    synced
                }
            return ReminderPermissionTransition(
                state = nextState,
                action = ReminderToggleAction.CommitToggle(toggle, enabled = false),
            )
        }

        if (toggle.requiresDnd) {
            return if (snapshot.dndAccessGranted) {
                ReminderPermissionTransition(
                    state =
                        synced.copy(
                            pendingToggle = if (synced.pendingToggle == toggle) null else synced.pendingToggle,
                            pendingStage =
                                if (synced.pendingToggle == toggle) PendingPermissionStage.NONE else synced.pendingStage,
                            showDndRecoveryBanner = false,
                        ),
                    action = ReminderToggleAction.CommitToggle(toggle, enabled = true),
                )
            } else {
                ReminderPermissionTransition(
                    state =
                        synced.copy(
                            pendingToggle = toggle,
                            pendingStage = PendingPermissionStage.AWAITING_SETTINGS_RETURN,
                        ),
                    action = ReminderToggleAction.OpenDndSettings,
                )
            }
        }

        if (snapshot.notificationsReady) {
            return ReminderPermissionTransition(
                state =
                    synced.copy(
                        pendingToggle = if (synced.pendingToggle == toggle) null else synced.pendingToggle,
                        pendingStage =
                            if (synced.pendingToggle == toggle) PendingPermissionStage.NONE else synced.pendingStage,
                        showNotificationRecoveryBanner = false,
                    ),
                action = ReminderToggleAction.CommitToggle(toggle, enabled = true),
            )
        }

        return if (sdkInt >= ANDROID_13_API && !snapshot.canPostNotifications) {
            ReminderPermissionTransition(
                state =
                    synced.copy(
                        pendingToggle = toggle,
                        pendingStage = PendingPermissionStage.AWAITING_RUNTIME_PROMPT,
                    ),
                action = ReminderToggleAction.RequestPostNotifications,
            )
        } else {
            ReminderPermissionTransition(
                state =
                    synced.copy(
                        pendingToggle = toggle,
                        pendingStage = PendingPermissionStage.NEEDS_SETTINGS_RECOVERY,
                        showNotificationRecoveryBanner = true,
                    ),
                action = ReminderToggleAction.None,
            )
        }
    }

    fun onNotificationPermissionResult(
        state: ReminderPermissionUiState,
        granted: Boolean,
        snapshot: ReminderPermissionSnapshot,
    ): ReminderPermissionTransition {
        val synced = syncSnapshot(state, snapshot)
        val pending = synced.pendingToggle?.takeIf { !it.requiresDnd }
        if (granted && snapshot.notificationsReady) {
            val nextState =
                synced.copy(
                    pendingToggle = if (pending != null) null else synced.pendingToggle,
                    pendingStage = if (pending != null) PendingPermissionStage.NONE else synced.pendingStage,
                    showNotificationRecoveryBanner = false,
                )
            val action =
                if (pending != null) {
                    ReminderToggleAction.CommitToggle(pending, enabled = true)
                } else {
                    ReminderToggleAction.None
                }
            return ReminderPermissionTransition(state = nextState, action = action)
        }

        return ReminderPermissionTransition(
            state =
                synced.copy(
                    pendingToggle = pending ?: synced.pendingToggle,
                    pendingStage =
                        if (pending != null) PendingPermissionStage.NEEDS_SETTINGS_RECOVERY else synced.pendingStage,
                    showNotificationRecoveryBanner = true,
                ),
            action = ReminderToggleAction.None,
        )
    }

    fun onOpenNotificationSettings(state: ReminderPermissionUiState): ReminderPermissionTransition {
        val nextState =
            if (state.pendingToggle != null && !state.pendingToggle.requiresDnd) {
                state.copy(pendingStage = PendingPermissionStage.AWAITING_SETTINGS_RETURN)
            } else {
                state
            }
        return ReminderPermissionTransition(
            state = nextState,
            action = ReminderToggleAction.OpenNotificationSettings,
        )
    }

    fun onOpenDndSettings(
        state: ReminderPermissionUiState,
        autoMuteEnabled: Boolean,
    ): ReminderPermissionTransition {
        val nextState =
            if (!autoMuteEnabled) {
                state.copy(
                    pendingToggle = ReminderToggle.AUTO_MUTE,
                    pendingStage = PendingPermissionStage.AWAITING_SETTINGS_RETURN,
                )
            } else {
                state
            }
        return ReminderPermissionTransition(
            state = nextState,
            action = ReminderToggleAction.OpenDndSettings,
        )
    }

    fun onResume(
        state: ReminderPermissionUiState,
        snapshot: ReminderPermissionSnapshot,
    ): ReminderPermissionTransition {
        val synced = syncSnapshot(state, snapshot)
        val pending = synced.pendingToggle ?: return ReminderPermissionTransition(state = synced)

        if (!pending.requiresDnd && snapshot.notificationsReady) {
            return ReminderPermissionTransition(
                state =
                    synced.copy(
                        pendingToggle = null,
                        pendingStage = PendingPermissionStage.NONE,
                        showNotificationRecoveryBanner = false,
                    ),
                action = ReminderToggleAction.CommitToggle(pending, enabled = true),
            )
        }

        if (pending.requiresDnd && snapshot.dndAccessGranted) {
            return ReminderPermissionTransition(
                state =
                    synced.copy(
                        pendingToggle = null,
                        pendingStage = PendingPermissionStage.NONE,
                        showDndRecoveryBanner = false,
                    ),
                action = ReminderToggleAction.CommitToggle(pending, enabled = true),
            )
        }

        if (synced.pendingStage == PendingPermissionStage.AWAITING_SETTINGS_RETURN) {
            return ReminderPermissionTransition(
                state =
                    synced.copy(
                        pendingToggle = null,
                        pendingStage = PendingPermissionStage.NONE,
                        showNotificationRecoveryBanner =
                            if (!pending.requiresDnd) true else synced.showNotificationRecoveryBanner,
                        showDndRecoveryBanner =
                            if (pending.requiresDnd) true else synced.showDndRecoveryBanner,
                    ),
                action = ReminderToggleAction.None,
            )
        }

        return ReminderPermissionTransition(state = synced)
    }

    private fun syncSnapshot(
        state: ReminderPermissionUiState,
        snapshot: ReminderPermissionSnapshot,
    ): ReminderPermissionUiState =
        state.copy(
            notificationsReady = snapshot.notificationsReady,
            dndAccessGranted = snapshot.dndAccessGranted,
            showNotificationRecoveryBanner =
                if (snapshot.notificationsReady) false else state.showNotificationRecoveryBanner,
            showDndRecoveryBanner =
                if (snapshot.dndAccessGranted) false else state.showDndRecoveryBanner,
        )
}
