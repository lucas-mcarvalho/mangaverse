package com.mangaverse.desktop.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.Modifier

/** Em arquivo à parte porque a versão com arrasto tem o mesmo nome. */
internal fun Modifier.foundationHorizontal(state: ScrollState): Modifier = this.horizontalScroll(state, enabled = true)
