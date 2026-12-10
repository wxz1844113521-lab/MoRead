package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.runtime.*
import kotlinx.coroutines.delay

@Stable
internal class VnChromeState {
    var toolsVisible by mutableStateOf(true)
        private set
    var dialogueVisible by mutableStateOf(true)
        private set
    var interaction by mutableIntStateOf(0)
        private set

    fun revealTools() { toolsVisible = true; interaction++ }
    fun hideTools() { toolsVisible = false }
    fun hideDialogue() { dialogueVisible = false; toolsVisible = false; interaction++ }
    fun restoreDialogue() { dialogueVisible = true; revealTools() }
    fun restoreBeforeExit(): Boolean {
        if (!dialogueVisible) { restoreDialogue(); return true }
        if (!toolsVisible) { revealTools(); return true }
        return false
    }
}

@Composable
internal fun rememberVnChromeState(fullscreen: Boolean, blocked: Boolean): VnChromeState {
    val state = remember { VnChromeState() }
    LaunchedEffect(fullscreen, state.dialogueVisible) {
        if (!fullscreen && state.dialogueVisible && !state.toolsVisible) state.revealTools()
    }
    LaunchedEffect(fullscreen, blocked, state.interaction) {
        if (fullscreen && !blocked && state.toolsVisible) {
            delay(3_200)
            state.hideTools()
        }
    }
    return state
}
