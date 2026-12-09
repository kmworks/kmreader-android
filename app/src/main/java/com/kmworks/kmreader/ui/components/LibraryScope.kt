package com.kmworks.kmreader.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.api.model.LibraryDto
import com.kmworks.kmreader.core.settings.AppSettingsStore
import dev.chrisbanes.haze.HazeState

/**
 * Library scope string (pinned/all/library:{id}) → server libraryIds filter list.
 * Mirrors iOS LibraryBrowseScope.resolvedIds: all → no filter; empty pinned → no filter.
 */
fun resolveLibraryScopeIds(scope: String, pinnedIds: Set<String>): List<String>? = when {
    scope == AppSettingsStore.SCOPE_ALL -> null
    scope.startsWith("library:") -> listOf(scope.removePrefix("library:"))
    else -> pinnedIds.toList().takeIf { it.isNotEmpty() }
}

/**
 * A persisted single-library scope whose library disappeared falls back to "all libraries" (mirrors the
 * iOS browse fallback; an empty list is ignored because the library list may not have answered yet).
 */
fun normalizeLibraryScope(scope: String, libraries: List<LibraryDto>): String {
    if (libraries.isEmpty() || !scope.startsWith("library:")) return scope
    val id = scope.removePrefix("library:")
    return if (libraries.any { it.id == id }) scope else AppSettingsStore.SCOPE_ALL
}

/** Icon-only scope button, with the same state mapping as the iOS LibraryScopeMenu. */
fun libraryScopeIcon(scope: String, pinnedIds: Set<String>, libraryCount: Int): ImageVector = when {
    scope == AppSettingsStore.SCOPE_PINNED && pinnedIds.size == 1 && libraryCount > 1 -> Icons.Filled.FilterList
    scope == AppSettingsStore.SCOPE_PINNED && pinnedIds.isNotEmpty() && pinnedIds.size < libraryCount -> Icons.Filled.Checklist
    scope == AppSettingsStore.SCOPE_PINNED || scope == AppSettingsStore.SCOPE_ALL -> Icons.Filled.Menu
    else -> Icons.Filled.FilterList
}

/** Which user action owns the current query's loading affordance. */
enum class QueryLoadingAction { Query, Scope, Filter }

class QueryLoadingController {
    var action by mutableStateOf<QueryLoadingAction?>(null)
}

/** Clears only the completed action, leaving an unrelated refresh/pull-to-refresh to the content indicator. */
@Composable
fun rememberQueryLoadingController(loading: Boolean): QueryLoadingController {
    val controller = remember { QueryLoadingController() }
    LaunchedEffect(loading) {
        if (!loading) controller.action = null
    }
    return controller
}

fun QueryLoadingController.isLoading(action: QueryLoadingAction, loading: Boolean): Boolean =
    this.action == action && loading

/** Shared scope button: the toolbar slot stays fixed while real query progress replaces the scope icon. */
@Composable
fun LibraryScopeButton(
    scope: String,
    pinnedIds: Set<String>,
    libraryCount: Int,
    contentDescription: String,
    loading: Boolean,
    hazeState: HazeState?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    crossfadeLabel: String = "libraryScopeIcon",
) {
    val description = contentDescription
    val loadingDescription = stringResource(R.string.common_loading)
    GlassActionButton(onClick = onClick, hazeState = hazeState, modifier = modifier, enabled = enabled) {
        if (loading) {
            // The view model's real reload state replaces the scope glyph without shifting the toolbar.
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp).semantics {
                    this.contentDescription = "$description, $loadingDescription"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                strokeWidth = 2.dp,
            )
        } else {
            Crossfade(
                targetState = libraryScopeIcon(scope, pinnedIds, libraryCount),
                label = crossfadeLabel,
            ) { icon ->
                Icon(icon, contentDescription = contentDescription)
            }
        }
    }
}

/** Display name of a library scope (mirrors the iOS LibraryScopeMenu labels). */
@Composable
fun libraryScopeLabel(scope: String, libraries: List<LibraryDto>): String = when {
    scope == AppSettingsStore.SCOPE_PINNED -> stringResource(R.string.library_scope_pinned)
    scope.startsWith("library:") -> {
        val id = scope.removePrefix("library:")
        libraries.firstOrNull { it.id == id }?.name ?: stringResource(R.string.library_scope_single)
    }
    else -> stringResource(R.string.common_all_libraries)
}

/** Pin-editing sheet (mirrors iOS LibraryPickerSheet: check the libraries to pin; the "Pinned" scope takes effect after saving). */@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryPinSheet(
    libraries: List<LibraryDto>,
    pinnedIds: Set<String>,
    onSave: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var selection by remember { mutableStateOf(pinnedIds) }
    AppModalDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                // Many libraries can exceed the screen; scrollable and height-capped so the sheet stays in bounds
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Text(
                stringResource(R.string.library_pin_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            Text(
                stringResource(R.string.library_pin_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            libraries.forEach { library ->
                val checked = library.id in selection
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            selection = if (checked) selection - library.id else selection + library.id
                        }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.MenuBook,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        library.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp),
                    )
                    if (checked) {
                        Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.library_scope_pinned))
                    }
                }
            }
            TextButton(
                onClick = { onSave(selection) },
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(vertical = 8.dp),
            ) {
                Text(stringResource(R.string.common_done))
            }
        }
    }
}
