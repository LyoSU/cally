// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.ui.legal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.lyo.callrec.R
import kotlinx.coroutines.launch

/**
 * Legal notice for first run and Settings. With [requireAck] only the accept
 * button closes it: back, swipe and scrim taps are blocked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegalDisclaimerSheet(
    requireAck: Boolean,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !requireAck || it != SheetValue.Hidden },
    )
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = if (requireAck) {
            {}
        } else {
            onDismiss
        },
        sheetState = sheetState,
        dragHandle = if (requireAck) {
            null
        } else {
            { BottomSheetDefaults.DragHandle() }
        },
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = !requireAck,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(top = if (requireAck) 16.dp else 0.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Gavel,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.legal_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Text(
                stringResource(R.string.legal_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Tier(
                title = stringResource(R.string.legal_tier1_title),
                summary = stringResource(R.string.legal_tier1_summary),
                accent = MaterialTheme.colorScheme.primary,
            )
            Tier(
                title = stringResource(R.string.legal_tier2_title),
                summary = stringResource(R.string.legal_tier2_summary),
                accent = MaterialTheme.colorScheme.tertiary,
            )
            Tier(
                title = stringResource(R.string.legal_tier3_title),
                summary = stringResource(R.string.legal_tier3_summary),
                accent = MaterialTheme.colorScheme.error,
            )

            Text(
                stringResource(R.string.legal_share),
                style = MaterialTheme.typography.bodyMedium,
            )

            Text(
                stringResource(R.string.legal_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(8.dp))

            Button(
                onClick = {
                    scope.launch {
                        sheetState.hide()
                        if (requireAck) onAccept() else onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        if (requireAck) {
                            R.string.legal_action_accept
                        } else {
                            R.string.legal_action_close
                        },
                    ),
                )
            }
        }
    }
}

@Composable
private fun Tier(title: String, summary: String, accent: Color) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = accent,
        )
        Spacer(Modifier.height(2.dp))
        Text(summary, style = MaterialTheme.typography.bodyMedium)
    }
}
