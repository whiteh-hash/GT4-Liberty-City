package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.MainMenuItem
import com.example.ui.components.BottomEmblemBadge
import com.example.ui.components.GtaTitleLockup
import com.example.ui.components.LibertyBackdrop
import com.example.ui.theme.BarlowCondensedFamily
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyBarScrim
import com.example.ui.theme.LibertyBorderSubtle
import com.example.ui.theme.LibertyTextMuted
import com.example.ui.theme.LibertyTextOnAmber
import com.example.ui.theme.LibertyTextPrimary
import com.example.ui.theme.LibertyTextSecondary

private data class MenuEntry(
    val item: MainMenuItem,
    val labelRes: Int,
    val icon: ImageVector,
    val testTag: String,
)

private val mainMenuEntries = listOf(
    MenuEntry(MainMenuItem.CONTINUE_GAME, R.string.menu_continue, Icons.Filled.PlayArrow, "menu_continue"),
    MenuEntry(MainMenuItem.NEW_GAME, R.string.menu_new_game, Icons.Filled.Add, "menu_new_game"),
    MenuEntry(MainMenuItem.SETTINGS, R.string.menu_settings, Icons.Filled.Settings, "menu_settings"),
    MenuEntry(MainMenuItem.PERFORMANCE, R.string.menu_performance, Icons.Filled.BarChart, "menu_performance"),
    MenuEntry(MainMenuItem.CONTROLS, R.string.menu_controls, Icons.Filled.SportsEsports, "menu_controls"),
    MenuEntry(MainMenuItem.DIAGNOSTICS, R.string.menu_diagnostics, Icons.Filled.BugReport, "menu_diagnostics"),
    MenuEntry(MainMenuItem.ABOUT, R.string.menu_about, Icons.Filled.Info, "menu_about"),
    MenuEntry(MainMenuItem.DATA_MANAGER, R.string.menu_data_manager, Icons.Filled.Storage, "menu_data_manager"),
    MenuEntry(MainMenuItem.EXIT, R.string.menu_exit, Icons.AutoMirrored.Filled.ExitToApp, "menu_exit"),
)

@Composable
fun MainMenuScreen(
    selectedItem: MainMenuItem,
    vulkanSupported: Boolean,
    onActivateItem: (MainMenuItem) -> Unit,
) {
    LibertyBackdrop(
        drawableRes = R.drawable.img_liberty_hero,
        contentDescription = stringResource(R.string.cd_hero_background),
        scrimAlphaLeft = 0.68f,
        scrimAlphaRight = 0.0f,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val h = maxHeight
            val bottomBarHeight = if (h < 440.dp) 36.dp else 44.dp
            val topPad = if (h < 440.dp) 8.dp else 18.dp
            val titleScale = when {
                h < 380.dp -> 0.80f
                h < 450.dp -> 0.94f
                else -> 1.15f
            }
            val approxTitleBlock = (88f * titleScale).dp
            val availableForMenu = (h - bottomBarHeight - topPad - approxTitleBlock - 14.dp).coerceAtLeast(180.dp)
            val rowHeight = (availableForMenu / mainMenuEntries.size).coerceIn(28.dp, 46.dp)
            val labelSize = when {
                rowHeight < 33.dp -> 16.sp
                rowHeight < 40.dp -> 18.sp
                else -> 21.sp
            }
            val iconSize = when {
                rowHeight < 33.dp -> 16.dp
                rowHeight < 40.dp -> 18.dp
                else -> 21.sp.value.dp
            }

            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 26.dp, end = 22.dp, top = topPad, bottom = 6.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(min = 215.dp, max = 285.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        GtaTitleLockup(compact = false, heroScale = titleScale)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            mainMenuEntries.forEach { entry ->
                                MainMenuRow(
                                    label = stringResource(entry.labelRes),
                                    icon = entry.icon,
                                    selected = entry.item == selectedItem,
                                    rowHeight = rowHeight,
                                    labelSize = labelSize,
                                    iconSize = iconSize,
                                    testTag = entry.testTag,
                                    onClick = { onActivateItem(entry.item) },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = LibertyBarScrim,
                    border = BorderStroke(0.5.dp, LibertyBorderSubtle),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .height(bottomBarHeight)
                            .padding(horizontal = 26.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BottomEmblemBadge(modifier = Modifier.size(if (h < 440.dp) 22.dp else 28.dp))
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(20.dp)
                                .background(LibertyBorderSubtle),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.bottom_attribution_title),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                            color = LibertyTextPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.bottom_attribution_sub),
                            style = MaterialTheme.typography.labelSmall,
                            color = LibertyTextMuted,
                        )
                        Spacer(Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(18.dp)
                                .background(LibertyBorderSubtle),
                        )
                        Spacer(Modifier.width(12.dp))
                        Icon(
                            imageVector = Icons.Filled.Smartphone,
                            contentDescription = "Pantalla horizontal",
                            tint = LibertyTextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Icon(
                            imageVector = Icons.Filled.SignalCellularAlt,
                            contentDescription = if (vulkanSupported) "Vulkan disponible" else "Estado gráfico",
                            tint = if (vulkanSupported) LibertyTextPrimary else LibertyTextMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MainMenuRow(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    rowHeight: Dp,
    labelSize: TextUnit,
    iconSize: Dp,
    testTag: String,
    onClick: () -> Unit,
) {
    val bgBrush = if (selected) {
        Brush.horizontalGradient(
            listOf(LibertyAmber, LibertyAmber.copy(alpha = 0.94f), Color(0xFFDDA104)),
        )
    } else {
        Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
    }
    val contentColor = if (selected) LibertyTextOnAmber else LibertyTextPrimary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .clip(RoundedCornerShape(2.dp))
            .background(bgBrush)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) LibertyTextOnAmber else LibertyTextPrimary.copy(alpha = 0.95f),
            modifier = Modifier.size(iconSize),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = TextStyle(
                fontFamily = BarlowCondensedFamily,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = labelSize,
                letterSpacing = 0.35.sp,
                color = contentColor,
                shadow = if (selected) null else Shadow(Color.Black.copy(0.92f), Offset(1f, 1.5f), 4f),
            ),
            maxLines = 1,
        )
    }
}
