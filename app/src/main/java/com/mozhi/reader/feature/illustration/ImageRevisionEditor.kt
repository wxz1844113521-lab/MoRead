package com.mozhi.reader.feature.illustration

import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R

@Composable
internal fun RedrawStrength(strength: Float, onChange: (Float) -> Unit) {
    Text(stringResource(R.string.image_redraw_strength, (strength * 100).toInt()))
    Slider(value = strength, onValueChange = onChange, valueRange = 0f..1f)
}
