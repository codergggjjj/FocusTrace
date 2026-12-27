package com.focustrace

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.focustrace.data.repository.BackupPreview
import com.focustrace.data.repository.BackupRecoveryState
import com.focustrace.data.repository.SafetyBackup
import com.focustrace.ui.settings.BackupRecoveryDialog
import com.focustrace.ui.settings.BackupDialog
import com.focustrace.ui.theme.FocusTraceTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BackupRecoveryUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun recoveryActionRequiresExplicitConfirmationAndInvalidCheckpointCannotRestore() {
        val state = mutableStateOf<BackupRecoveryState>(BackupRecoveryState.Pending("first",
            SafetyBackup(0, BackupPreview(1600000000000L, 3, 10, 1, false))))
        var keep: String? = null
        var restore: String? = null
        compose.setContent {
            FocusTraceTheme {
                BackupRecoveryDialog(state.value, false, null, { keep = it }, { restore = it }, {}, {})
            }
        }
        compose.onNodeWithTag("recovery-restore").performScrollTo().performClick()
        compose.runOnIdle { assertNull(restore) }
        compose.onNodeWithTag("recovery-confirm").performClick()
        compose.runOnIdle { assertEquals("first", restore) }
        compose.runOnIdle { state.value = BackupRecoveryState.Pending("second", null) }
        compose.onNodeWithTag("recovery-restore").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("recovery-keep").performClick()
        compose.runOnIdle { assertNull(keep) }
        compose.onNodeWithTag("recovery-confirm").performClick()
        compose.runOnIdle { assertEquals("second", keep) }
    }

    @Test fun protectedSlotsAndMalformedReceiptNeedExplicitKeepButReadFailureDoesNotOfferIt() {
        val state = mutableStateOf<BackupRecoveryState>(BackupRecoveryState.Pending("protected",
            SafetyBackup(0, BackupPreview(1600000000000L, 3, 10, 1, false)), 1))
        var keep: String? = null
        compose.setContent {
            FocusTraceTheme {
                BackupRecoveryDialog(state.value, false, null, { keep = it }, { error("must not restore") }, {}, {})
            }
        }
        compose.onNodeWithTag("recovery-restore").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { state.value = BackupRecoveryState.Malformed("malformed:sample") }
        compose.onNodeWithTag("recovery-restore").assertDoesNotExist()
        compose.onNodeWithTag("recovery-keep").performScrollTo().performClick()
        compose.runOnIdle { assertNull(keep) }
        compose.onNodeWithTag("recovery-confirm").performClick()
        compose.runOnIdle { assertEquals("malformed:sample", keep) }
        compose.runOnIdle { state.value = BackupRecoveryState.ReadFailed }
        compose.onNodeWithTag("recovery-keep").assertDoesNotExist()
        compose.onNodeWithTag("recovery-confirm").assertDoesNotExist()
    }

    @Test fun verifiedSafetyExportRemainsAvailableWhileRestoreIsBlocked() {
        val copy = SafetyBackup(0, BackupPreview(1600000000000L, 3, 10, 1, false), "1".repeat(64))
        val unavailable = SafetyBackup(1, copy.preview)
        var selected: SafetyBackup? = null
        compose.setContent {
            FocusTraceTheme {
                BackupDialog(preview = null, busy = false, message = null,
                    safetyBackups = listOf(copy, unavailable), onSafetyBackup = { error("must not restore") },
                    onExport = {}, onImport = {}, onRestore = {}, onCancelImport = {}, onDismiss = {},
                    recoveryPending = true, onExportSafety = { selected = it })
            }
        }
        compose.onNodeWithTag("backup-safety-0").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("backup-safety-export-0").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(copy, selected) }
        compose.onNodeWithTag("backup-safety-export-1").performScrollTo().assertIsNotEnabled()
    }
}
