package io.github.leekin2.xhyperisland.compose.component

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.theme.LocalTopBarGlassEnabled
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.SearchBarDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.SearchBoxClear
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** False while another tab or page covers this one; a covered page must not take the back button. */
internal val LocalPageActive = compositionLocalOf { true }

@Composable
internal fun PageSearchField(
    label: String,
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val backdrop = if (LocalTopBarGlassEnabled.current) uiGlassBackdrop() else null
    val keyboardController = LocalSoftwareKeyboardController.current
    var expanded by remember { mutableStateOf(false) }

    val focusManager = LocalFocusManager.current
    fun close() {
        expanded = false
        onQueryChange("")
        focusManager.clearFocus()
    }
    // The library's SearchBar also takes back while another page covers this one.
    BackHandler(enabled = LocalPageActive.current && (expanded || query.isNotEmpty()), onBack = ::close)

    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        InputField(
            query = query,
            onQueryChange = onQueryChange,
            onSearch = { keyboardController?.hide() },
            expanded = expanded,
            onExpandedChange = { expanded = it },
            label = label,
            color = Color.Transparent,
            // The library's own icons carry untranslated English descriptions.
            leadingIcon = {
                Icon(
                    imageVector = MiuixIcons.Symbol.Search.imageVector,
                    contentDescription = null,
                    modifier = Modifier.padding(start = 16.dp, end = 10.dp).size(18.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .clickable(interactionSource = null, indication = null, role = Role.Button) {
                                onQueryChange("")
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.SearchBoxClear.imageVector,
                            contentDescription = stringResource(R.string.clear),
                            modifier = Modifier.size(20.dp),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                }
            },
            modifier = Modifier.weight(1f).glassPill(
                backdrop = backdrop,
                cornerRadius = SearchBarDefaults.InputFieldMinHeight / 2,
            ),
        )
        AnimatedVisibility(
            visible = expanded || query.isNotEmpty(),
            enter = expandHorizontally() + fadeIn(),
            exit = shrinkHorizontally() + fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .padding(start = 4.dp, end = 8.dp)
                    .sizeIn(minWidth = 48.dp, minHeight = SearchBarDefaults.InputFieldMinHeight)
                    .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = ::close),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Text(stringResource(R.string.cancel), color = MiuixTheme.colorScheme.primary, maxLines = 1)
            }
        }
    }
}
