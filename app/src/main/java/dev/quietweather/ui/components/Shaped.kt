package dev.quietweather.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import dev.quietweather.model.Condition
import dev.quietweather.ui.theme.WeatherColors
import dev.quietweather.ui.theme.rememberWeatherColors

@Composable
fun ShapedIcon(
    @DrawableRes icon: Int,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    shape: RoundedPolygon = MaterialShapes.Cookie6Sided,
    size: Dp = 40.dp,
    contentDescription: String? = null,
) {
    Box(
        modifier.size(size).clip(shape.toShape()).background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription, Modifier.size(size * 0.55f), tint = content)
    }
}

@Composable
fun ShapedConditionIcon(
    condition: Condition,
    isDay: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    colors: WeatherColors = rememberWeatherColors(condition, isDay),
) {
    Box(
        modifier.size(size).clip(conditionShape(condition, isDay).toShape()).background(colors.container),
        contentAlignment = Alignment.Center,
    ) {
        ConditionIcon(
            condition,
            isDay,
            Modifier.size(size * 0.55f),
            tint = colors.base,
            contentDescription = stringResource(conditionLabel(condition)),
            accentTint = colors.accent,
        )
    }
}
