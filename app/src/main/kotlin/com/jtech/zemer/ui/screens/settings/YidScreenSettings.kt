package com.jtech.zemer.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.jtech.zemer.LocalPlayerAwareWindowInsets
import com.jtech.zemer.R
import com.jtech.zemer.constants.YidScreenAllowControlKey
import com.jtech.zemer.constants.YidScreenPausedKey
import com.jtech.zemer.constants.YidScreenWifiOnlyKey
import com.jtech.zemer.ui.component.AppBarTitle
import com.jtech.zemer.ui.component.BackTopAppBar
import com.jtech.zemer.ui.component.ConfirmDialog
import com.jtech.zemer.ui.component.InlineErrorPanel
import com.jtech.zemer.ui.component.OnboardingPrimaryButton
import com.jtech.zemer.ui.component.PreferenceEntry
import com.jtech.zemer.ui.component.RequestInitialDpadFocus
import com.jtech.zemer.ui.component.SettingsCardGroup
import com.jtech.zemer.ui.component.SettingsScreenTopSpacing
import com.jtech.zemer.ui.component.SwitchPreference
import com.jtech.zemer.ui.component.ZemerLoadingSection
import com.jtech.zemer.ui.utils.resetHeightOffset
import com.jtech.zemer.ui.utils.typed
import com.jtech.zemer.utils.rememberPreference
import com.jtech.zemer.viewmodels.YidScreenUiState
import com.jtech.zemer.viewmodels.YidScreenViewModel
import com.jtech.zemer.yidscreen.YidScreenAddress
import com.jtech.zemer.yidscreen.YidScreenStatus
import kotlinx.coroutines.launch

/**
 * Pairs this phone with a YidScreen home. A pairing link only fills the form in ([linkAddress], [linkCode]):
 * any web page can open one, so nothing connects until the user has seen the address and pressed Connect.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YidScreenSettings(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    linkAddress: String,
    linkCode: String,
    viewModel: YidScreenViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()
    // A link opened while already paired shows the form, to connect to the new home instead.
    var linkOpen by rememberSaveable(linkAddress, linkCode) { mutableStateOf(linkAddress.isNotEmpty()) }
    val showHome = state.home != null && !linkOpen
    val firstFocus = remember { FocusRequester() }
    RequestInitialDpadFocus(firstFocus, enabled = !state.loading, keys = arrayOf(showHome))

    Column(
        modifier = Modifier
            .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
            .verticalScroll(scrollState),
    ) {
        Spacer(Modifier.height(SettingsScreenTopSpacing))
        if (state.loading) {
            ZemerLoadingSection()
        } else {
            if (showHome) {
                PairedHome(state, firstFocus, onDisconnect = viewModel::disconnect)
            } else {
                PairForm(
                    state = state,
                    firstFocus = firstFocus,
                    linkAddress = linkAddress,
                    linkCode = linkCode,
                    onConnect = { address, code ->
                        viewModel.connect(address, code) {
                            linkOpen = false
                            // The connected home takes the form's place, at the top.
                            coroutineScope.launch {
                                scrollState.scrollTo(0)
                                scrollBehavior.state.resetHeightOffset()
                            }
                        }
                    },
                )
            }
        }
    }

    BackTopAppBar(
        title = { AppBarTitle(stringResource(R.string.yidscreen)) },
        navController = navController,
        scrollBehavior = scrollBehavior,
    )
}

@Composable
private fun PairForm(
    state: YidScreenUiState,
    firstFocus: FocusRequester,
    linkAddress: String,
    linkCode: String,
    onConnect: (address: String, code: String) -> Unit,
) {
    var address by rememberSaveable(linkAddress, linkCode) { mutableStateOf(linkAddress) }
    var code by rememberSaveable(linkAddress, linkCode) { mutableStateOf(YidScreenAddress.code(linkCode)) }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        Text(stringResource(R.string.yidscreen_intro))
        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            label = { Text(stringResource(R.string.yidscreen_address)) },
            textStyle = LocalTextStyle.current.typed(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().focusRequester(firstFocus),
        )
        OutlinedTextField(
            value = code,
            onValueChange = { code = YidScreenAddress.code(it) },
            label = { Text(stringResource(R.string.yidscreen_code)) },
            textStyle = LocalTextStyle.current.typed(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
        // Above the button: below it, the mini player hides the error on a small screen.
        state.error?.let { InlineErrorPanel(stringResource(it)) }
        OnboardingPrimaryButton(
            text = stringResource(R.string.yidscreen_connect),
            onClick = { onConnect(address, code) },
            enabled = address.isNotBlank() && code.length == YidScreenAddress.CODE_LENGTH,
            loading = state.connecting,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PairedHome(state: YidScreenUiState, firstFocus: FocusRequester, onDisconnect: () -> Unit) {
    val (allowControl, onAllowControlChange) = rememberPreference(YidScreenAllowControlKey, defaultValue = true)
    val (wifiOnly, onWifiOnlyChange) = rememberPreference(YidScreenWifiOnlyKey, defaultValue = true)
    val (paused, onPausedChange) = rememberPreference(YidScreenPausedKey, defaultValue = false)
    var confirmDisconnect by remember { mutableStateOf(false) }

    if (confirmDisconnect) {
        ConfirmDialog(
            text = stringResource(R.string.yidscreen_disconnect_confirm),
            onDismiss = { confirmDisconnect = false },
            onConfirm = {
                confirmDisconnect = false
                onDisconnect()
            },
        )
    }

    SettingsCardGroup(
        rows = listOf(
            {
                PreferenceEntry(
                    modifier = Modifier.focusRequester(firstFocus),
                    title = { Text(state.home.orEmpty().ifBlank { stringResource(R.string.yidscreen) }) },
                    description = stringResource(statusText(state.status)),
                    icon = { Icon(painterResource(R.drawable.home_outlined), null) },
                )
            },
            {
                SwitchPreference(
                    title = { Text(stringResource(R.string.yidscreen_allow_control)) },
                    icon = { Icon(painterResource(R.drawable.play), null) },
                    checked = allowControl,
                    onCheckedChange = onAllowControlChange,
                )
            },
            {
                SwitchPreference(
                    title = { Text(stringResource(R.string.yidscreen_wifi_only)) },
                    icon = { Icon(painterResource(R.drawable.wifi), null) },
                    checked = wifiOnly,
                    onCheckedChange = onWifiOnlyChange,
                )
            },
            {
                SwitchPreference(
                    title = { Text(stringResource(R.string.yidscreen_pause)) },
                    icon = { Icon(painterResource(R.drawable.pause), null) },
                    checked = paused,
                    onCheckedChange = onPausedChange,
                )
            },
            {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.yidscreen_disconnect)) },
                    icon = { Icon(painterResource(R.drawable.close), null) },
                    onClick = { confirmDisconnect = true },
                )
            },
        ),
    )
}

@StringRes
private fun statusText(status: YidScreenStatus): Int = when (status) {
    YidScreenStatus.CONNECTING -> R.string.yidscreen_status_connecting
    YidScreenStatus.CONNECTED -> R.string.yidscreen_status_connected
    YidScreenStatus.UNREACHABLE -> R.string.yidscreen_status_unreachable
    YidScreenStatus.RESTING -> R.string.yidscreen_status_resting
    YidScreenStatus.WAITING_FOR_WIFI -> R.string.yidscreen_status_wifi
    YidScreenStatus.OFFLINE -> R.string.yidscreen_status_offline
    YidScreenStatus.PAUSED -> R.string.yidscreen_status_paused
}
