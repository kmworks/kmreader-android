package com.kmworks.kmreader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

internal data class DetailChipItem(
    val text: String,
    val icon: ImageVector,
    val value: String = text,
)

/** Shared DetailChipFlow behavior: +N while collapsed, Show Less after expanding. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CollapsibleDetailChipFlow(
    items: List<DetailChipItem>,
    limit: Int,
    modifier: Modifier = Modifier,
    centered: Boolean = false,
    onClick: (DetailChipItem) -> Unit,
) {
    if (items.isEmpty()) return
    var expanded by remember(items) { mutableStateOf(false) }
    val visible = if (expanded || items.size <= limit) items else items.take(limit)
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(
            8.dp,
            if (centered) Alignment.CenterHorizontally else Alignment.Start,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        visible.forEach { item ->
            MetaChip(
                text = item.text,
                icon = item.icon,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = { onClick(item) },
            )
        }
        if (items.size > limit) {
            if (expanded) {
                DetailExpandToggleButton(expanded = true, onToggle = { expanded = false })
            } else {
                MetaChip(
                    text = "+${items.size - limit}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = { expanded = true },
                )
            }
        }
    }
}
