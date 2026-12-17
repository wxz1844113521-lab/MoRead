package com.mozhi.reader.feature.illustrationv2

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R

@Composable
internal fun controlOptionLabel(group: String, value: String): String = when (group) {
    "framing" -> when (value) {
        "close_up" -> stringResource(R.string.iv2_option_framing_close_up)
        "upper_body" -> stringResource(R.string.iv2_option_framing_upper_body)
        "full_body" -> stringResource(R.string.iv2_option_framing_full_body)
        "wide_shot" -> stringResource(R.string.iv2_option_framing_wide_shot)
        else -> value
    }
    else -> value
}
