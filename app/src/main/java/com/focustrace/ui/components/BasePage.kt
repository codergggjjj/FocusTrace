package com.focustrace.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.focustrace.ui.theme.LocalWarmJournal

@Composable
fun PageHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.headlineLarge)
        Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun BasePage(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)) {
        PageHeader(title, subtitle)
        content()
    }
}

@Composable
fun TraceCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.medium,
        border = journalBorder(), elevation = CardDefaults.cardElevation(defaultElevation = journalElevation())) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@Composable
internal fun journalBorder(): BorderStroke? = if (LocalWarmJournal.current)
    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null

@Composable
internal fun journalElevation() = if (LocalWarmJournal.current) 2.dp else 0.dp

@Composable
internal fun TraceSurface(modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.large, content: @Composable () -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surface,
        border = journalBorder(), shadowElevation = journalElevation(), content = content)
}

@Composable
internal fun TraceFilterChip(selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, label: @Composable () -> Unit) {
    val warm = LocalWarmJournal.current
    val colors = MaterialTheme.colorScheme
    FilterChip(selected = selected, onClick = onClick, modifier = modifier, label = label,
        shape = if (warm) CircleShape else FilterChipDefaults.shape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = if (warm) colors.surface else Color.Transparent,
            selectedContainerColor = if (warm) colors.primary else colors.primaryContainer,
            selectedLabelColor = if (warm) colors.onPrimary else colors.onPrimaryContainer),
        border = if (selected) null else journalBorder())
}

@Composable
fun InfoCard(title: String, detail: String) {
    TraceCard {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
}
@Composable
fun <T> StateContent(state: LoadState<T>, content: @Composable (T) -> Unit) {
    when (state) {
        LoadState.Loading -> CircularProgressIndicator()
        is LoadState.Error -> Text(state.message, color = MaterialTheme.colorScheme.error)
        is LoadState.Ready -> content(state.value)
    }
}
