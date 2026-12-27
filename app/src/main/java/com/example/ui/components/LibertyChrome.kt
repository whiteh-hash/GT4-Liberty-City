package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.BarlowCondensedFamily
import com.example.ui.theme.LegendCircleRed
import com.example.ui.theme.LegendCrossBlue
import com.example.ui.theme.LegendSquarePink
import com.example.ui.theme.LegendTriangleGreen
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyBarScrim
import com.example.ui.theme.LibertyBorderAmber
import com.example.ui.theme.LibertyBorderSubtle
import com.example.ui.theme.LibertyObsidian
import com.example.ui.theme.LibertyPanelElevated
import com.example.ui.theme.LibertyPanelGlass
import com.example.ui.theme.LibertyPanelSurface
import com.example.ui.theme.LibertyTextMuted
import com.example.ui.theme.LibertyTextOnAmber
import com.example.ui.theme.LibertyTextPrimary
import com.example.ui.theme.LibertyTextSecondary
import com.example.ui.theme.OswaldFamily
import com.example.ui.theme.YellowtailFamily

@Composable
fun LibertyBackdrop(
    @DrawableRes drawableRes: Int,
    contentDescription: String,
    scrimAlphaLeft: Float = 0.80f,
    scrimAlphaRight: Float = 0.16f,
    content: @Composable () -> Unit,
) {
    val previewPainter = if (LocalInspectionMode.current) painterResource(drawableRes) else null
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LibertyObsidian),
    ) {
        AsyncImage(
            model = drawableRes,
            contentDescription = contentDescription,
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to LibertyObsidian.copy(alpha = scrimAlphaLeft),
                        0.38f to LibertyObsidian.copy(alpha = scrimAlphaLeft * 0.68f),
                        0.68f to LibertyObsidian.copy(alpha = scrimAlphaRight * 0.9f),
                        1.0f to LibertyObsidian.copy(alpha = scrimAlphaRight),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to LibertyObsidian.copy(alpha = 0.36f),
                        0.20f to Color.Transparent,
                        0.82f to Color.Transparent,
                        1.0f to LibertyObsidian.copy(alpha = 0.58f),
                    ),
                ),
        )
        content()
    }
}

/**
 * Commercial-grade outlined text helper matching classic console title lockups:
 * thick black rounded outer stroke underneath crisp fill.
 */
@Composable
private fun OutlinedTitleWord(
    text: String,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    fontFamily: FontFamily,
    fontWeight: FontWeight = FontWeight.Bold,
    fillBrush: Brush? = null,
    fillColor: Color = LibertyTextPrimary,
    strokeWidth: Float = 10f,
    letterSpacing: TextUnit = (-0.8).sp,
    modifier: Modifier = Modifier,
) {
    val shadow = Shadow(
        color = Color.Black.copy(alpha = 0.85f),
        offset = Offset(2f, 4f),
        blurRadius = 8f,
    )
    Box(modifier = modifier) {
        Text(
            text = text,
            style = TextStyle(
                fontFamily = fontFamily,
                fontWeight = fontWeight,
                fontSize = fontSize,
                lineHeight = lineHeight,
                letterSpacing = letterSpacing,
                color = Color(0xFF0A0B0D),
                drawStyle = Stroke(width = strokeWidth, join = StrokeJoin.Round),
                shadow = shadow,
            ),
            maxLines = 1,
        )
        Text(
            text = text,
            style = if (fillBrush != null) {
                TextStyle(
                    fontFamily = fontFamily,
                    fontWeight = fontWeight,
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    letterSpacing = letterSpacing,
                    brush = fillBrush,
                )
            } else {
                TextStyle(
                    fontFamily = fontFamily,
                    fontWeight = fontWeight,
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    letterSpacing = letterSpacing,
                    color = fillColor,
                )
            },
            maxLines = 1,
        )
    }
}

/**
 * Sculpted title lockup matching Referencia A & B:
 * bold black-outlined white "grand / theft / auto" paired with metallic silver-white
 * serif Roman "IV" and flowing italic "Liberty City" script underneath.
 */
@Composable
fun GtaTitleLockup(
    compact: Boolean = false,
    heroScale: Float = 1f,
    modifier: Modifier = Modifier,
) {
    val baseWord = (if (compact) 17f else 28f) * heroScale
    val mainSize: TextUnit = baseWord.sp
    val lineH: TextUnit = (baseWord * 0.86f).sp
    val ivSize: TextUnit = ((if (compact) 31f else 54f) * heroScale).sp
    val scriptSize: TextUnit = ((if (compact) 14f else 23f) * heroScale).sp
    val strokeW = (if (compact) 7f else 11f) * heroScale

    val ivMetalBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFFFBFBFB),
            Color(0xFFCFCFD4),
            Color(0xFF7B808A),
            Color(0xFFE7E7EC),
        ),
    )

    Column(modifier = modifier) {
        OutlinedTitleWord(
            text = stringResource(R.string.title_grand_theft),
            fontSize = mainSize,
            lineHeight = lineH,
            fontFamily = OswaldFamily,
            strokeWidth = strokeW,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.offset(y = (if (compact) -3f else -6f).dp * heroScale),
        ) {
            OutlinedTitleWord(
                text = stringResource(R.string.title_auto),
                fontSize = mainSize,
                lineHeight = lineH,
                fontFamily = OswaldFamily,
                strokeWidth = strokeW,
            )
            Spacer(Modifier.width((if (compact) 5f else 7f).dp * heroScale))
            // Sculpted metallic Roman numeral IV (no cheap box border!)
            OutlinedTitleWord(
                text = stringResource(R.string.title_numeral),
                fontSize = ivSize,
                lineHeight = ivSize,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Black,
                fillBrush = ivMetalBrush,
                strokeWidth = strokeW * 1.15f,
                letterSpacing = (-1.2).sp,
                modifier = Modifier.offset(y = (if (compact) 1f else 2f).dp * heroScale),
            )
        }
        OutlinedTitleWord(
            text = stringResource(R.string.title_subtitle),
            fontSize = scriptSize,
            lineHeight = scriptSize,
            fontFamily = YellowtailFamily,
            fontWeight = FontWeight.Normal,
            fillColor = Color(0xFFF8F5EC),
            strokeWidth = strokeW * 0.55f,
            letterSpacing = 0.2.sp,
            modifier = Modifier.offset(
                x = (if (compact) 2f else 4f).dp * heroScale,
                y = (if (compact) -7f else -13f).dp * heroScale,
            ),
        )
    }
}

@Composable
fun SubScreenHeader(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.horizontalGradient(
                    listOf(
                        LibertyObsidian.copy(alpha = 0.90f),
                        LibertyObsidian.copy(alpha = 0.50f),
                        Color.Transparent,
                    ),
                ),
            )
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GtaTitleLockup(
            compact = true,
            heroScale = 0.95f,
            modifier = Modifier
                .clickable(onClick = onBack)
                .semantics { contentDescription = "Volver" },
        )
        Spacer(Modifier.width(16.dp))
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(30.dp)
                .background(LibertyBorderAmber.copy(alpha = 0.55f)),
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Bold,
                    shadow = Shadow(Color.Black.copy(0.8f), Offset(1f, 2f), 4f),
                ),
                color = LibertyTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = LibertyTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

data class LegendAction(
    val key: LegendKey,
    val label: String,
    val enabled: Boolean = true,
    val testTag: String = "",
    val onClick: () -> Unit,
)

enum class LegendKey(val glyph: String, val tint: Color) {
    CROSS("×", LegendCrossBlue),
    CIRCLE("○", LegendCircleRed),
    TRIANGLE("△", LegendTriangleGreen),
    SQUARE("□", LegendSquarePink),
}

@Composable
fun ConsoleLegendBar(
    actions: List<LegendAction>,
    rightContent: (@Composable () -> Unit)? = null,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = LibertyBarScrim,
        border = BorderStroke(0.5.dp, LibertyBorderSubtle),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 4.dp)
                .height(36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Subtle independent monogram badge
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(LibertyObsidian)
                    .border(1.dp, LibertyTextSecondary.copy(alpha = 0.6f), RoundedCornerShape(3.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "IV",
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Black,
                    fontSize = 11.sp,
                    color = LibertyTextPrimary,
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(18.dp)
                    .background(LibertyBorderSubtle),
            )
            Spacer(Modifier.width(10.dp))

            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                actions.forEach { action ->
                    val alpha = if (action.enabled) 1f else 0.40f
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .clickable(enabled = action.enabled, onClick = action.onClick)
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                            .then(if (action.testTag.isNotEmpty()) Modifier.testTag(action.testTag) else Modifier),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(19.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF22262E))
                                .border(1.2.dp, action.key.tint.copy(alpha = alpha), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = action.key.glyph,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = action.key.tint.copy(alpha = alpha),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = action.label,
                            fontFamily = BarlowCondensedFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            color = LibertyTextPrimary.copy(alpha = alpha),
                            maxLines = 1,
                        )
                    }
                }
            }
            if (rightContent != null) {
                Spacer(Modifier.width(8.dp))
                rightContent()
            }
        }
    }
}

@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    borderColor: Color = LibertyBorderSubtle,
    backgroundColor: Color = LibertyPanelGlass,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier,
        color = backgroundColor,
        shape = RoundedCornerShape(3.dp),
        border = BorderStroke(0.8.dp, borderColor),
        content = content,
    )
}

/**
 * Crisp single-line console option row matching Referencia B:
 * bright amber highlight bar when selected, subtle right-side status dot (no text clutter).
 */
@Composable
fun SettingOptionRow(
    label: String,
    valueText: String,
    selected: Boolean,
    dotColor: Color? = null,
    rowHeight: Dp = 36.dp,
    onSelect: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    testTagPrefix: String,
) {
    val bg = if (selected) LibertyAmber else Color.Transparent
    val labelColor = if (selected) LibertyTextOnAmber else LibertyTextPrimary
    val valueColor = if (selected) LibertyTextOnAmber else LibertyTextPrimary
    val arrowColor = if (selected) LibertyTextOnAmber else LibertyTextSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .clip(RoundedCornerShape(2.dp))
            .background(bg)
            .clickable(onClick = onSelect)
            .padding(start = 12.dp, end = 6.dp)
            .testTag("${testTagPrefix}_row"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (selected) LibertyTextOnAmber.copy(alpha = 0.65f) else dotColor),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = label,
            fontFamily = BarlowCondensedFamily,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontSize = 17.sp,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(2.dp))
                .clickable {
                    onSelect()
                    onPrev()
                }
                .testTag("${testTagPrefix}_prev"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.cd_previous_option),
                tint = arrowColor,
                modifier = Modifier.size(18.dp),
            )
        }
        Box(
            modifier = Modifier.width(126.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = valueText,
                fontFamily = BarlowCondensedFamily,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = 16.sp,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("${testTagPrefix}_value"),
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(2.dp))
                .clickable {
                    onSelect()
                    onNext()
                }
                .testTag("${testTagPrefix}_next"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.cd_next_option),
                tint = arrowColor,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.18f),
        shape = RoundedCornerShape(3.dp),
        border = BorderStroke(0.8.dp, color.copy(alpha = 0.65f)),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            maxLines = 1,
        )
    }
}

@Composable
fun LibertyDialog(
    title: String,
    body: String,
    confirmText: String,
    dismissText: String? = "Cancelar",
    isDestructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LibertyPanelElevated,
        titleContentColor = LibertyTextPrimary,
        textContentColor = LibertyTextSecondary,
        shape = RoundedCornerShape(5.dp),
        title = {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.headlineMedium,
                color = if (isDestructive) LegendCircleRed else LibertyAmber,
            )
        },
        text = {
            Text(
                text = body,
                style = MaterialTheme.typography.bodyLarge,
                color = LibertyTextPrimary,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDestructive) LegendCircleRed else LibertyAmber,
                    contentColor = if (isDestructive) LibertyTextPrimary else LibertyTextOnAmber,
                ),
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .testTag("dialog_confirm_button"),
            ) {
                Text(confirmText, fontFamily = BarlowCondensedFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        },
        dismissButton = dismissText?.let { label ->
            {
                OutlinedButton(
                    onClick = onDismiss,
                    border = BorderStroke(1.dp, LibertyBorderSubtle),
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("dialog_dismiss_button"),
                ) {
                    Text(label, color = LibertyTextSecondary, fontFamily = BarlowCondensedFamily, fontSize = 15.sp)
                }
            }
        },
    )
}

@Composable
fun BottomEmblemBadge(modifier: Modifier = Modifier) {
    val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.ic_emblem_iv) else null
    AsyncImage(
        model = R.drawable.ic_emblem_iv,
        contentDescription = stringResource(R.string.cd_emblem),
        placeholder = previewPainter,
        error = previewPainter,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(28.dp)
            .clip(RoundedCornerShape(3.dp))
            .border(1.dp, LibertyBorderAmber, RoundedCornerShape(3.dp)),
    )
}

@Composable
fun EmptyStateNotice(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = LibertyAmber,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = LibertyTextMuted,
        )
    }
}
