package me.uq.filenest

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Requests that the complete focused input field is brought into the visible
 * viewport after the IME starts opening.
 *
 * Screen containers should also apply imePadding() and remain scrollable.
 */
@Composable
fun Modifier.bringFocusedFieldIntoView(): Modifier {
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()

    return this
        .bringIntoViewRequester(requester)
        .onFocusChanged { focusState ->
            if (focusState.isFocused) {
                scope.launch {
                    delay(200)
                    requester.bringIntoView()
                }
            }
        }
}
