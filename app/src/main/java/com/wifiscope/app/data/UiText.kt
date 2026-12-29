package com.wifiscope.app.data

import androidx.annotation.StringRes

/** Localizable text produced below the UI layer: a string resource plus its format arguments. */
data class UiText(@StringRes val resId: Int, val args: List<Any> = emptyList())
