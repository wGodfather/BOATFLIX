package com.nuvio.app.features.profiles

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.ui.NuvioStatusModal
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.profile_delete_title
import nuvio.composeapp.generated.resources.profile_label_number
import nuvio.composeapp.generated.resources.settings_account_guest_exit
import nuvio.composeapp.generated.resources.v151_set_pin_forgot_first_profile
import nuvio.composeapp.generated.resources.v151_set_pin_forgot_profile
import nuvio.composeapp.generated.resources.v151_set_pin_forgot_title
import org.jetbrains.compose.resources.stringResource

/** The first profile cannot be deleted on its own; see [ProfileRepository.createProfile]. */
internal fun canDeleteProfileAlone(profileIndex: Int): Boolean = profileIndex > 1

/**
 * The way out for a forgotten PIN without an account. It never opens what the PIN protects: it says that the
 * profile's data has to go, and deletes it only after a second, explicit confirmation.
 */
@Composable
internal fun ForgotPinDialog(
    profile: NuvioProfile,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var isDeleting by remember { mutableStateOf(false) }
    val deletesProfileOnly = canDeleteProfileAlone(profile.profileIndex)
    val name = profile.name.ifBlank { stringResource(Res.string.profile_label_number, profile.profileIndex) }

    NuvioStatusModal(
        title = stringResource(Res.string.v151_set_pin_forgot_title),
        message = if (deletesProfileOnly) {
            stringResource(Res.string.v151_set_pin_forgot_profile, name)
        } else {
            stringResource(Res.string.v151_set_pin_forgot_first_profile, name)
        },
        isVisible = true,
        isBusy = isDeleting,
        confirmText = if (deletesProfileOnly) {
            stringResource(Res.string.profile_delete_title)
        } else {
            stringResource(Res.string.settings_account_guest_exit)
        },
        dismissText = stringResource(Res.string.action_cancel),
        isDestructive = true,
        onConfirm = {
            isDeleting = true
            scope.launch {
                if (deletesProfileOnly) {
                    ProfileRepository.deleteProfile(profile.profileIndex)
                } else {
                    AuthRepository.signOut()
                }
                onDismiss()
            }
        },
        onDismiss = onDismiss,
    )
}
