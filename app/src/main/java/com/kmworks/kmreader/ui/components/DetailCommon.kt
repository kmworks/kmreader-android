package com.kmworks.kmreader.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R

/** Shared detail title: selectable text and the same explicit copy action as iOS DetailTitleView. */
@Composable
internal fun DetailTitle(
    title: String,
    centered: Boolean,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    // Keep copy + confirmation synchronous, matching the existing clipboard actions in this project.
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val copied = stringResource(R.string.detail_copied)
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        SelectionContainer {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            )
        }
        IconButton(
            onClick = {
                clipboard.setText(AnnotatedString(title))
                Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.size(32.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = stringResource(R.string.detail_copy_title),
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailing?.invoke()
    }
}

/** One Show More / Show Less control shared by summaries, chip flows, alternate titles and membership. */
@Composable
internal fun DetailExpandToggleButton(
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = onToggle,
        modifier = modifier.height(40.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
    ) {
        Icon(
            imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(stringResource(if (expanded) R.string.detail_show_less else R.string.detail_show_more))
    }
}

/** Empty summaries disappear; long summaries collapse to three lines and can be expanded in place. */
@Composable
internal fun ExpandableDetailSummary(
    summary: String?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    centered: Boolean = false,
) {
    if (summary.isNullOrEmpty()) return
    var expanded by remember(summary) { mutableStateOf(false) }
    var needsExpansion by remember(summary) { mutableStateOf(false) }
    Column(
        modifier = modifier.fillMaxWidth().padding(top = 20.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.book_summary),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            subtitle?.let {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SelectionContainer {
            Text(
                text = summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { layout ->
                    if (!expanded) needsExpansion = layout.hasVisualOverflow
                },
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (expanded || needsExpansion) {
            DetailExpandToggleButton(
                expanded = expanded,
                onToggle = { expanded = !expanded },
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
