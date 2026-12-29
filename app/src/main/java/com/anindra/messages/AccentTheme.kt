package com.anindra.messages

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private data class Palette(val ink: Color, val tint: Color, val deep: Color, val icon: Int)
private val palettes = listOf(
    Palette(Color(0xFF0B57D0), Color.Unspecified, Color.Unspecified, R.drawable.ic_launcher_foreground),
    Palette(Color(0xFF0061A4), Color(0xFFCCE5FF), Color(0xFF003459), R.drawable.studio_ocean),
    Palette(Color(0xFF386A20), Color(0xFFC7F4AB), Color(0xFF153807), R.drawable.studio_forest),
    Palette(Color(0xFF006A6A), Color(0xFF9DF3EF), Color(0xFF003737), R.drawable.studio_teal),
    Palette(Color(0xFF6750A4), Color(0xFFE9DDFF), Color(0xFF381E72), R.drawable.studio_lavender),
    Palette(Color(0xFF984061), Color(0xFFFFD9E4), Color(0xFF601333), R.drawable.studio_rose),
    Palette(Color(0xFF9C432E), Color(0xFFFFDBD0), Color(0xFF5D1907), R.drawable.studio_sunset)
)

private val LocalAccent = compositionLocalOf<MutableState<Int>> { error("Missing accent theme") }

@Composable
internal fun AccentTheme(base: ColorScheme, dark: Boolean, highContrast: Boolean = false,
                         content: @Composable (ColorScheme) -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(context) { LauncherAccent.watch(context) }
    val selected = remember { mutableStateOf(LauncherAccent.current(context)) }
    val palette = palettes[selected.value]
    val scheme = if (selected.value == 0 || highContrast) base else {
        val primary = if (dark) palette.tint else palette.ink
        val onPrimary = if (dark) palette.deep else Color.White
        val surface = if (dark) palette.deep else palette.tint
        val text = if (dark) palette.tint else palette.deep
        base.copy(
            primary = primary, onPrimary = onPrimary, primaryContainer = surface, onPrimaryContainer = text,
            secondary = primary, onSecondary = onPrimary, secondaryContainer = surface, onSecondaryContainer = text,
            inversePrimary = if (dark) palette.ink else palette.tint, surfaceTint = primary
        )
    }
    CompositionLocalProvider(LocalAccent provides selected) { content(scheme) }
}

@Composable
internal fun AccentPicker() {
    val context = LocalContext.current
    val selected = LocalAccent.current
    val names = stringArrayResource(R.array.launcher_accent_names)
    val title = stringResource(R.string.launcher_accent_title)
    var open by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = true }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(names[selected.value], style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AccentIcon(palettes[selected.value], Modifier.size(56.dp))
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                names.forEachIndexed { index, name ->
                    val checked = index == selected.value
                    Row(Modifier.fillMaxWidth().selectable(checked, role = Role.RadioButton, onClick = {
                        LauncherAccent.select(context, index)
                        selected.value = index
                        open = false
                    }).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        AccentIcon(palettes[index], Modifier.size(52.dp))
                        Text(name, Modifier.weight(1f))
                        RadioButton(selected = checked, onClick = null)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.cancel)) } }
    )
}

@Composable
private fun AccentIcon(palette: Palette, modifier: Modifier) {
    Image(
        painter = painterResource(palette.icon),
        contentDescription = null,
        modifier = modifier.padding(6.dp).clip(CircleShape).background(palette.ink)
    )
}
