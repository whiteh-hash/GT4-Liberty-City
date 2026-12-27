package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.components.ConsoleLegendBar
import com.example.ui.components.GtaTitleLockup
import com.example.ui.components.LegendAction
import com.example.ui.components.LegendKey
import com.example.ui.components.LibertyBackdrop
import com.example.ui.components.SubScreenHeader
import com.example.ui.theme.LibertyAmber
import com.example.ui.theme.LibertyTextPrimary
import com.example.ui.theme.LibertyTextSecondary
import com.example.ui.theme.YellowtailFamily

/**
 * Pure editorial AboutScreen matching Referencia B:
 * iconic title lockup on the left, atmospheric copy on the right over the panoramic night bridge.
 */
@Composable
fun AboutScreen(
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    LibertyBackdrop(
        drawableRes = R.drawable.img_harbor_night,
        contentDescription = stringResource(R.string.cd_harbor_night),
        scrimAlphaLeft = 0.65f,
        scrimAlphaRight = 0.25f,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SubScreenHeader(
                title = "Acerca del Port",
                subtitle = null,
                onBack = onBack,
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(0.42f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    GtaTitleLockup(compact = false, heroScale = 1.25f)
                }

                Spacer(Modifier.width(24.dp))

                Column(
                    modifier = Modifier
                        .weight(0.58f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "Una experiencia de Liberty City en Android,\ncon la atmósfera visual y el legado de\nGrand Theft Auto IV.",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 22.sp,
                            lineHeight = 29.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = LibertyTextPrimary,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Liberty City… siempre.",
                        fontFamily = YellowtailFamily,
                        fontSize = 26.sp,
                        color = LibertyAmber,
                    )
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = "Proyecto independiente de diseño e interfaz · Sin afiliación con Rockstar Games ni Take-Two Interactive.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = LibertyTextSecondary,
                    )
                }
            }

            ConsoleLegendBar(
                actions = listOf(
                    LegendAction(LegendKey.CIRCLE, stringResource(R.string.legend_close), testTag = "about_close_button", onClick = onBack),
                ),
            )
        }
    }
}
