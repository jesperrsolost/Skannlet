package com.jrs.skannlet.app

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow

@Composable
internal fun withUserActivity(action: () -> Unit): () -> Unit {
    val recordActivity = LocalUserActivity.current
    return {
        recordActivity()
        action()
    }
}

@Composable
internal fun rememberUserScrollState(): ScrollState =
    rememberScrollState().also { ObserveUserScroll(it) }

@Composable
internal fun rememberUserListState(): LazyListState =
    rememberLazyListState().also { ObserveUserScroll(it) }

@Composable
private fun ObserveUserScroll(state: ScrollableState) {
    val recordActivity = LocalUserActivity.current
    LaunchedEffect(state, recordActivity) {
        snapshotFlow { state.isScrollInProgress }.collect { scrolling ->
            if (scrolling) recordActivity()
        }
    }
}
