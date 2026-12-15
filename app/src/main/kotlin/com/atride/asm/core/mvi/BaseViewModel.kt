package com.atride.asm.core.mvi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Base ViewModel implementing the Model-View-Intent pattern.
 *
 * @param State The immutable UI State type implementing [UiState].
 * @param Intent The UI Intent / User action type implementing [UiIntent].
 * @param Effect The one-time UI Effect type implementing [UiEffect].
 */
abstract class BaseViewModel<State : UiState, Intent : UiIntent, Effect : UiEffect>(
    initialState: State
) : ViewModel() {

    private val _uiState = MutableStateFlow(initialState)
    val uiState: StateFlow<State> = _uiState.asStateFlow()

    private val _effect = Channel<Effect>(Channel.BUFFERED)
    val effect = _effect.receiveAsFlow()

    /**
     * Entry point for the UI layer to dispatch intents.
     */
    fun sendIntent(intent: Intent) {
        viewModelScope.launch {
            handleIntent(intent)
        }
    }

    /**
     * Subclasses must override this to handle incoming UI intents.
     */
    protected abstract suspend fun handleIntent(intent: Intent)

    /**
     * Updates the current state using a reducer function.
     */
    protected fun setState(reducer: State.() -> State) {
        _uiState.update(reducer)
    }

    /**
     * Sends a one-off side effect to the UI.
     */
    protected fun sendEffect(effect: Effect) {
        viewModelScope.launch {
            _effect.send(effect)
        }
    }

    /**
     * Current snapshot of the UI state.
     */
    protected val currentState: State
        get() = _uiState.value
}
