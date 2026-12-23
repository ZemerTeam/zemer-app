package com.jtech.zemer.viewmodels

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jtech.zemer.R
import com.jtech.zemer.yidscreen.YidScreenAddress
import com.jtech.zemer.yidscreen.YidScreenLink
import com.jtech.zemer.yidscreen.YidScreenPairResult
import com.jtech.zemer.yidscreen.YidScreenPairingState
import com.jtech.zemer.yidscreen.YidScreenStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class YidScreenUiState(
    val loading: Boolean = true,
    /** The paired home's name (it may be blank), or null when not paired. */
    val home: String? = null,
    val status: YidScreenStatus = YidScreenStatus.CONNECTING,
    val connecting: Boolean = false,
    @StringRes val error: Int? = null,
)

@HiltViewModel
class YidScreenViewModel @Inject constructor(private val link: YidScreenLink) : ViewModel() {
    private data class Form(val connecting: Boolean = false, @StringRes val error: Int? = null)

    private val form = MutableStateFlow(Form())

    val state: StateFlow<YidScreenUiState> = combine(link.pairing, link.status, form) { pairing, status, form ->
        YidScreenUiState(
            loading = pairing is YidScreenPairingState.Loading,
            home = (pairing as? YidScreenPairingState.Paired)?.pairing?.home,
            status = status,
            connecting = form.connecting,
            error = form.error ?: R.string.yidscreen_removed.takeIf { (pairing as? YidScreenPairingState.None)?.removed == true },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), YidScreenUiState())

    fun connect(address: String, code: String, onPaired: () -> Unit) {
        if (form.value.connecting) return
        val normalized = YidScreenAddress.normalize(address)
        if (normalized == null) {
            form.value = Form(error = R.string.yidscreen_error_address)
            return
        }
        form.value = Form(connecting = true)
        viewModelScope.launch {
            val result = link.pair(normalized, code)
            form.value = Form(error = errorFor(result))
            if (result == YidScreenPairResult.PAIRED) onPaired()
        }
    }

    fun disconnect() = link.unpair()

    @StringRes
    private fun errorFor(result: YidScreenPairResult): Int? = when (result) {
        YidScreenPairResult.PAIRED -> null
        YidScreenPairResult.WRONG_CODE -> R.string.yidscreen_error_code
        YidScreenPairResult.TOO_MANY_TRIES -> R.string.yidscreen_error_tries
        YidScreenPairResult.NOT_REACHED -> R.string.yidscreen_error_unreachable
        YidScreenPairResult.NOT_YID_SCREEN -> R.string.yidscreen_error_other
    }
}
