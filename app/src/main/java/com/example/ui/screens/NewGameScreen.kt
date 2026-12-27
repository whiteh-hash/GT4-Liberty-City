package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.components.ConsoleLegendBar
import com.example.ui.components.GlassPanel
import com.example.ui.components.LegendAction
import com.example.ui.components.LegendKey
import com.example.ui.components.LibertyBackdrop
import com.example.ui.components.SubScreenHeader
import com.example.ui.theme.BarlowCondensedFamily
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyTextOnAmber
import com.example.ui.theme.LibertyTextPrimary
import com.example.ui.theme.LibertyTextSecondary

@Composable
fun NewGameScreen(
    onStartCampaign: () -> Unit,
    onOpenSettings: () -> Unit,
    gameContentStatus: String?,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    LibertyBackdrop(
        drawableRes = R.drawable.img_liberty_hero,
        contentDescription = stringResource(R.string.cd_hero_background),
        scrimAlphaLeft = 0.72f,
        scrimAlphaRight = 0.0f,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SubScreenHeader(
                title = "Nueva Partida",
                subtitle = null,
                onBack = onBack,
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            ) {
                GlassPanel(
                    modifier = Modifier
                        .widthIn(min = 290.dp, max = 420.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "HISTORIA PRINCIPAL",
                            style = MaterialTheme.typography.headlineMedium,
                            color = LibertyAmber,
                        )
                        Text(
                            text = "Comienza una nueva historia en Liberty City. Se creará una ranura inicial en tu almacenamiento local para guardar tu progreso.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = LibertyTextSecondary,
                        )
                        if (gameContentStatus != null) {
                            // C-3b: inspección real de GTA4_GAME_DIR, sin promesas.
                            Text(
                                text = gameContentStatus,
                                style = MaterialTheme.typography.bodySmall,
                                color = LibertyTextSecondary,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = onStartCampaign,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LibertyAmber,
                                contentColor = LibertyTextOnAmber,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("new_game_create_button"),
                        ) {
                            Text(
                                text = "Crear Ranura Inicial",
                                fontFamily = BarlowCondensedFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                            )
                        }
                        OutlinedButton(
                            onClick = onOpenSettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .testTag("new_game_settings_button"),
                        ) {
                            Text("Configuración", color = LibertyTextPrimary, fontFamily = BarlowCondensedFamily, fontSize = 16.sp)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
            }

            ConsoleLegendBar(
                actions = listOf(
                    LegendAction(LegendKey.CROSS, "Crear Ranura", testTag = "new_game_legend_start", onClick = onStartCampaign),
                    LegendAction(LegendKey.CIRCLE, stringResource(R.string.legend_back), testTag = "new_game_back_button", onClick = onBack),
                ),
            )
        }
    }
}
