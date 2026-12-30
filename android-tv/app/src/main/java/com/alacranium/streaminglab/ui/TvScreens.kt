package com.alacranium.streaminglab.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alacranium.streaminglab.BuildConfig
import com.alacranium.streaminglab.data.EventItem
import com.alacranium.streaminglab.data.EventOption
import com.alacranium.streaminglab.data.HomePayload
import com.alacranium.streaminglab.data.LeagueRail
import com.alacranium.streaminglab.data.signalKindLabel
import com.alacranium.streaminglab.ui.theme.LabColors

@Composable
fun StreamingLabTvRoot(
    state: TvUiState,
    onSelectTab: (TvTab) -> Unit,
    onRefresh: () -> Unit,
    onOpenEvent: (EventItem) -> Unit,
    onCloseEvent: () -> Unit,
    onPlayOption: (EventItem, EventOption) -> Unit,
    onClosePlayer: () -> Unit,
    onChangeServerUrl: (String) -> Unit
) {
    if (state.playback != null) {
        val request = state.playback
        if (request.resolved.type.equals("iframe", ignoreCase = true)) {
            IframePlayerScreen(request = request, onClose = onClosePlayer)
        } else {
            FullscreenPlayerScreen(request = request, onClose = onClosePlayer)
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(LabColors.SurfaceRaised.copy(alpha = 0.45f), LabColors.Bg),
                    radius = 1200f
                )
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 20.dp)
        ) {
            LeanbackSidebar(
                activeTab = state.activeTab,
                onSelectTab = onSelectTab,
                onRefresh = onRefresh
            )

            Spacer(Modifier.width(24.dp))

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                when {
                    state.selectedEvent != null -> EventDetailScreen(
                        event = state.selectedEvent,
                        onPlayOption = onPlayOption,
                        onBack = onCloseEvent
                    )
                    state.activeTab == TvTab.SETTINGS -> SettingsTvScreen(
                        state = state,
                        onChangeServerUrl = onChangeServerUrl,
                        onRefresh = onRefresh
                    )
                    state.loading && state.home == null -> LoadingState("Cargando Streaming Lab...")
                    state.error != null && state.home == null -> ErrorState(state.error, onRefresh)
                    state.activeTab == TvTab.HOME && state.home != null -> HomeTvScreen(
                        home = state.home,
                        onOpenEvent = onOpenEvent,
                        onRefresh = onRefresh
                    )
                    state.activeTab == TvTab.AGENDA && state.home != null -> AgendaTvScreen(
                        home = state.home,
                        onOpenEvent = onOpenEvent,
                        onRefresh = onRefresh
                    )
                    else -> LoadingState("Cargando Streaming Lab...")
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(36.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.End
        ) {
            if (state.actionError != null) {
                ActionErrorToast(state.actionError)
            }
            if (state.tuningMessage != null) {
                TuningToast(state.tuningMessage)
            }
        }
    }
}

@Composable
private fun LeanbackSidebar(
    activeTab: TvTab,
    onSelectTab: (TvTab) -> Unit,
    onRefresh: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(196.dp)
            .fillMaxHeight()
            .background(LabColors.NavBg.copy(alpha = 0.92f), RoundedCornerShape(20.dp))
            .border(1.dp, LabColors.Border, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            Text(
                text = "STREAMING",
                color = LabColors.Ink,
                fontSize = 19.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp
            )
            Text(
                text = "LAB · TV",
                color = LabColors.Primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.2.sp
            )
        }

        Spacer(Modifier.height(6.dp))

        SidebarItem(Icons.Default.Home, TvTab.HOME.label, activeTab == TvTab.HOME) { onSelectTab(TvTab.HOME) }
        SidebarItem(Icons.Default.LiveTv, TvTab.AGENDA.label, activeTab == TvTab.AGENDA) { onSelectTab(TvTab.AGENDA) }
        SidebarItem(Icons.Default.Settings, TvTab.SETTINGS.label, activeTab == TvTab.SETTINGS) { onSelectTab(TvTab.SETTINGS) }

        Spacer(Modifier.weight(1f))

        SidebarItem(Icons.Default.Refresh, "Actualizar", false, onClick = onRefresh)
    }
}

@Composable
private fun SidebarItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    TvFocusableCard(
        onClick = onClick,
        backgroundColor = if (selected) LabColors.Primary.copy(alpha = 0.22f) else Color.Transparent,
        cornerRadius = 12.dp,
        scaleOnFocus = 1.03f,
        modifier = Modifier.fillMaxWidth()
    ) { focused ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = when {
                    focused -> LabColors.Accent
                    selected -> LabColors.Primary
                    else -> LabColors.InkMuted
                },
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = label,
                color = if (focused || selected) LabColors.Ink else LabColors.InkMuted,
                fontSize = 15.sp,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HomeTvScreen(
    home: HomePayload,
    onOpenEvent: (EventItem) -> Unit,
    onRefresh: () -> Unit
) {
    val heroFocus = remember { FocusRequester() }
    val emptyFocus = remember { FocusRequester() }

    LaunchedEffect(home.featured, home.events.size) {
        withFrameNanos { }
        runCatching {
            if (home.featured != null) heroFocus.requestFocus() else emptyFocus.requestFocus()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        if (home.featured != null) {
            item {
                FeaturedEventBanner(
                    event = home.featured,
                    totalEvents = home.events.size,
                    optionCount = home.optionCount,
                    sourceLabel = home.sourceLabel,
                    loadTimeMs = home.loadTimeMs,
                    modifier = Modifier.focusRequester(heroFocus),
                    onClick = { onOpenEvent(home.featured) }
                )
            }
        } else {
            item {
                EmptyState(
                    title = "No hay eventos por ahora",
                    message = "La agenda está vacía en este momento. Actualiza en unos minutos para ver nuevos eventos.",
                    actionLabel = "Actualizar",
                    onAction = onRefresh,
                    modifier = Modifier.focusRequester(emptyFocus)
                )
            }
        }

        items(home.rails, key = { it.slug + it.name }) { rail ->
            EventRail(rail = rail, onOpenEvent = onOpenEvent)
        }
    }
}

@Composable
private fun FeaturedEventBanner(
    event: EventItem,
    totalEvents: Int,
    optionCount: Int,
    sourceLabel: String,
    loadTimeMs: Long,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    TvFocusableCard(
        onClick = onClick,
        backgroundColor = LabColors.Surface,
        cornerRadius = 20.dp,
        scaleOnFocus = 1.015f,
        modifier = modifier.fillMaxWidth()
    ) { focused ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(LabColors.SurfaceRaised, LabColors.Surface)
                    )
                )
                .padding(24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            EventHeroVisual(
                event = event,
                modifier = Modifier
                    .width(236.dp)
                    .height(148.dp)
            )

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LivePill()
                    Text(
                        text = "Destacado · ${event.league.ifBlank { "En vivo" }}",
                        color = LabColors.Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = event.title,
                    color = LabColors.Ink,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 31.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Hoy · ${event.time.ifBlank { "En vivo" }} · ${event.options.size} señales disponibles",
                    color = LabColors.InkMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "Elige una señal para abrir el reproductor en vivo. El servidor resuelve DASH + ClearKey, HLS o iframe.",
                    color = LabColors.InkMuted.copy(alpha = 0.8f),
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$totalEvents eventos · $optionCount señales · $sourceLabel · ${loadTimeMs} ms",
                    color = LabColors.InkMuted.copy(alpha = 0.65f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier
                    .background(
                        if (focused) LabColors.Accent else LabColors.Primary,
                        RoundedCornerShape(999.dp)
                    )
                    .padding(horizontal = 20.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = if (focused) LabColors.AccentInk else LabColors.PrimaryInk
                )
                Text(
                    text = "Elegir señal",
                    color = if (focused) LabColors.AccentInk else LabColors.PrimaryInk,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

@Composable
private fun EventHeroVisual(
    event: EventItem,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(LabColors.SurfaceRaised, LabColors.Bg, LabColors.NavBg)
                ),
                shape
            )
            .border(1.dp, LabColors.Border, shape)
    ) {
        Text(
            text = "SL",
            color = LabColors.Ink.copy(alpha = 0.08f),
            fontSize = 74.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp)
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LivePill()
            Text(
                text = event.time.ifBlank { "En vivo" },
                color = LabColors.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = event.league.ifBlank { "En vivo" }.uppercase(),
            color = LabColors.InkMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp)
        )
        Text(
            text = "${event.options.size} señales",
            color = LabColors.Accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
        )
    }
}

@Composable
private fun EventRail(
    rail: LeagueRail,
    onOpenEvent: (EventItem) -> Unit
) {
    Column {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionTitle(rail.name)
            Text(
                text = "${rail.events.size} ${if (rail.events.size == 1) "evento" else "eventos"}",
                color = LabColors.InkMuted,
                fontSize = 13.sp,
                modifier = Modifier.padding(bottom = 2.dp)
            )
        }
        Spacer(Modifier.height(10.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
        ) {
            itemsIndexed(rail.events, key = { index, ev -> "${rail.slug}-$index-${ev.title}" }) { _, ev ->
                EventCard(ev, onClick = { onOpenEvent(ev) })
            }
        }
    }
}

@Composable
private fun EventCard(
    event: EventItem,
    onClick: () -> Unit
) {
    TvFocusableCard(
        onClick = onClick,
        backgroundColor = LabColors.Surface,
        cornerRadius = 14.dp,
        modifier = Modifier.width(286.dp)
    ) { _ ->
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp)
                    .background(
                        Brush.linearGradient(
                            listOf(LabColors.SurfaceRaised, LabColors.NavBg)
                        )
                    )
            ) {
                Text(
                    text = "SL",
                    color = LabColors.Ink.copy(alpha = 0.08f),
                    fontSize = 58.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 10.dp)
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LivePill()
                    Text(
                        text = event.time.ifBlank { "En vivo" },
                        color = LabColors.Accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = event.league.ifBlank { "En vivo" },
                    color = LabColors.InkMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp)
                )
            }
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = event.title,
                    color = LabColors.Ink,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 21.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${event.options.size} ${if (event.options.size == 1) "señal" else "señales"}",
                        color = LabColors.Accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val labels = event.options.take(2).joinToString(" · ") { it.displayLabel() }
                    if (labels.isNotBlank()) {
                        Text(
                            text = labels,
                            color = LabColors.InkMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AgendaTvScreen(
    home: HomePayload,
    onOpenEvent: (EventItem) -> Unit,
    onRefresh: () -> Unit
) {
    var selectedLeague by remember { mutableStateOf<String?>(null) }
    val counts = remember(home.rails) {
        home.rails.associate { it.name to it.events.size }
    }
    val leagues = remember(home.rails) { home.rails.map { it.name } }
    val filteredRails = remember(home.rails, selectedLeague) {
        if (selectedLeague == null) home.rails else home.rails.filter { it.name == selectedLeague }
    }
    val filterFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { filterFocus.requestFocus() }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SectionTitle("Agenda en vivo")
                Text(
                    text = "Todos los eventos agrupados por competición. Filtra con el control remoto y elige una señal.",
                    color = LabColors.InkMuted,
                    fontSize = 14.sp
                )
            }
        }

        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
            ) {
                item {
                    LeagueChip(
                        label = "Todas (${home.events.size})",
                        selected = selectedLeague == null,
                        modifier = Modifier.focusRequester(filterFocus),
                        onClick = { selectedLeague = null }
                    )
                }
                items(leagues, key = { it }) { league ->
                    LeagueChip(
                        label = "$league (${counts[league] ?: 0})",
                        selected = selectedLeague == league,
                        onClick = { selectedLeague = league }
                    )
                }
            }
        }

        if (home.events.isEmpty()) {
            item {
                EmptyState(
                    title = "No hay eventos por ahora",
                    message = "La agenda está vacía en este momento. Actualiza en unos minutos para ver nuevos eventos.",
                    actionLabel = "Actualizar",
                    onAction = onRefresh
                )
            }
        } else if (filteredRails.isEmpty()) {
            item {
                EmptyState(
                    title = "Sin eventos en esta competición",
                    message = "Elige otra competición o vuelve a Todas para ver la agenda completa.",
                    actionLabel = "Ver todas",
                    onAction = { selectedLeague = null }
                )
            }
        } else {
            items(filteredRails, key = { it.slug + it.name }) { rail ->
                EventRail(rail = rail, onOpenEvent = onOpenEvent)
            }
        }
    }
}

@Composable
private fun LeagueChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    TvFocusableCard(
        onClick = onClick,
        backgroundColor = if (selected) LabColors.Primary else LabColors.SurfaceRaised,
        cornerRadius = 999.dp,
        scaleOnFocus = 1.03f,
        modifier = modifier
    ) {
        Text(
            text = label,
            color = if (selected) LabColors.PrimaryInk else LabColors.Ink,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun EventDetailScreen(
    event: EventItem,
    onPlayOption: (EventItem, EventOption) -> Unit,
    onBack: () -> Unit
) {
    val firstSignalFocus = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }

    LaunchedEffect(event) {
        withFrameNanos { }
        runCatching {
            if (event.options.isNotEmpty()) firstSignalFocus.requestFocus() else backFocus.requestFocus()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.Top
            ) {
                EventHeroVisual(
                    event = event,
                    modifier = Modifier
                        .width(360.dp)
                        .height(206.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TvFocusableCard(
                        onClick = onBack,
                        backgroundColor = LabColors.SurfaceRaised,
                        cornerRadius = 10.dp,
                        scaleOnFocus = 1.03f,
                        modifier = if (event.options.isEmpty()) Modifier.focusRequester(backFocus) else Modifier
                    ) {
                        Text(
                            text = "← Volver",
                            color = LabColors.Ink,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LivePill()
                        Text(
                            text = event.league.ifBlank { "En vivo" },
                            color = LabColors.Accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = event.title,
                        color = LabColors.Ink,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 32.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Hoy · ${event.time.ifBlank { "En vivo" }} · ${event.options.size} señales disponibles",
                        color = LabColors.InkMuted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Selecciona una señal para abrirla a pantalla completa. El servidor resuelve DASH + ClearKey, HLS o iframe.",
                        color = LabColors.InkMuted.copy(alpha = 0.85f),
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        item {
            Column {
                SectionTitle("Señales disponibles (${event.options.size})")
                Spacer(Modifier.height(10.dp))
                if (event.options.isEmpty()) {
                    Text(
                        text = "No hay señales disponibles para este evento.",
                        color = LabColors.InkMuted,
                        fontSize = 14.sp
                    )
                } else {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                    ) {
                        itemsIndexed(
                            event.options,
                            key = { index, option -> "${event.title}-$index-${option.url}" }
                        ) { index, option ->
                            SignalCard(
                                option = option,
                                modifier = if (index == 0) Modifier.focusRequester(firstSignalFocus) else Modifier,
                                onClick = { onPlayOption(event, option) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SignalCard(
    option: EventOption,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    TvFocusableCard(
        onClick = onClick,
        backgroundColor = LabColors.Surface,
        cornerRadius = 14.dp,
        modifier = modifier.width(286.dp)
    ) { focused ->
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .background(
                            if (focused) LabColors.Accent else LabColors.Primary,
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = if (focused) LabColors.AccentInk else LabColors.PrimaryInk,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = option.label,
                        color = LabColors.Ink,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = signalKindLabel(option.kind),
                        color = LabColors.Accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Text(
                text = option.url,
                color = LabColors.InkMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "OK para reproducir",
                color = if (focused) LabColors.Accent else LabColors.InkMuted.copy(alpha = 0.75f),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun SettingsTvScreen(
    state: TvUiState,
    onChangeServerUrl: (String) -> Unit,
    onRefresh: () -> Unit
) {
    var draftUrl by remember(state.serverUrl) { mutableStateOf(state.serverUrl) }
    val saveFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { saveFocus.requestFocus() }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SectionTitle("Ajustes del servidor")
                Text(
                    text = "Streaming Lab TV consume la API JSON del servidor Go. Usa producción o la IP local de tu red para el televisor.",
                    color = LabColors.InkMuted,
                    fontSize = 14.sp
                )
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LabColors.Surface, RoundedCornerShape(14.dp))
                    .border(1.dp, LabColors.Border, RoundedCornerShape(14.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "URL del servidor Streaming Lab",
                    color = LabColors.Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = draftUrl,
                    onValueChange = { draftUrl = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = LabColors.Ink,
                        unfocusedTextColor = LabColors.Ink,
                        focusedBorderColor = LabColors.Accent,
                        unfocusedBorderColor = LabColors.Border
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvFocusableCard(
                        onClick = { onChangeServerUrl(draftUrl) },
                        backgroundColor = LabColors.Primary,
                        cornerRadius = 10.dp,
                        scaleOnFocus = 1.03f,
                        modifier = Modifier.focusRequester(saveFocus)
                    ) {
                        Text(
                            text = "Guardar URL",
                            color = LabColors.PrimaryInk,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                    TvFocusableCard(
                        onClick = {
                            draftUrl = BuildConfig.DEFAULT_SERVER_URL
                            onChangeServerUrl(BuildConfig.DEFAULT_SERVER_URL)
                        },
                        backgroundColor = LabColors.SurfaceRaised,
                        cornerRadius = 10.dp,
                        scaleOnFocus = 1.03f
                    ) {
                        Text(
                            text = "Restaurar streaming.alacranium.com",
                            color = LabColors.Ink,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                    TvFocusableCard(
                        onClick = onRefresh,
                        backgroundColor = LabColors.SurfaceRaised,
                        cornerRadius = 10.dp,
                        scaleOnFocus = 1.03f
                    ) {
                        Text(
                            text = "Recargar ahora",
                            color = LabColors.Accent,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }

        item {
            val home = state.home
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LabColors.Surface, RoundedCornerShape(14.dp))
                    .border(1.dp, LabColors.Border, RoundedCornerShape(14.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Telemetría de la sesión",
                    color = LabColors.Accent,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Servidor activo: ${home?.sourceLabel ?: state.serverUrl}",
                    color = LabColors.Ink,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Eventos cargados: ${home?.events?.size ?: 0} · Señales: ${home?.optionCount ?: 0} · Competiciones: ${home?.rails?.size ?: 0}",
                    color = LabColors.InkMuted,
                    fontSize = 13.sp
                )
                Text(
                    text = "Tiempo de carga: ${home?.loadTimeMs ?: 0} ms · Estado: ${if (home?.cacheHit == true) "Caché" else if (home == null) "Sin datos" else "En vivo"}",
                    color = LabColors.InkMuted,
                    fontSize = 13.sp
                )
                Text(
                    text = "Fuente: ${home?.sourceUrl ?: "—"} · Reproductor: AndroidX Media3 (HLS / DASH ClearKey / WebView)",
                    color = LabColors.InkMuted,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun EmptyState(
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(LabColors.Surface, RoundedCornerShape(16.dp))
            .border(1.dp, LabColors.Border, RoundedCornerShape(16.dp))
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = title,
            color = LabColors.Accent,
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = message,
            color = LabColors.InkMuted,
            fontSize = 14.sp
        )
        TvFocusableCard(
            onClick = onAction,
            backgroundColor = LabColors.Primary,
            cornerRadius = 999.dp,
            scaleOnFocus = 1.03f,
            modifier = modifier
        ) {
            Text(
                text = actionLabel,
                color = LabColors.PrimaryInk,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 11.dp)
            )
        }
    }
}

@Composable
private fun ActionErrorToast(message: String) {
    Row(
        modifier = Modifier
            .widthIn(max = 540.dp)
            .background(LabColors.Surface, RoundedCornerShape(12.dp))
            .border(2.dp, LabColors.LiveRed, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "!",
            color = LabColors.LiveRed,
            fontSize = 18.sp,
            fontWeight = FontWeight.Black
        )
        Text(
            text = message,
            color = LabColors.Ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TuningToast(message: String) {
    Row(
        modifier = Modifier
            .background(LabColors.SurfaceRaised, RoundedCornerShape(999.dp))
            .border(2.dp, LabColors.Accent, RoundedCornerShape(999.dp))
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = LabColors.Accent,
            strokeWidth = 2.dp
        )
        Text(
            text = message,
            color = LabColors.Ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun TvFocusableCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backgroundColor: Color = LabColors.Surface,
    cornerRadius: Dp = 14.dp,
    scaleOnFocus: Float = 1.04f,
    content: @Composable (Boolean) -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) scaleOnFocus else 1f, label = "tvFocusScale")
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .scale(scale)
            .clip(shape)
            .background(backgroundColor, shape)
            .border(
                border = BorderStroke(
                    width = if (focused) 3.dp else 1.dp,
                    color = if (focused) LabColors.Accent else LabColors.Border
                ),
                shape = shape
            )
            .focusable(interactionSource = interactionSource)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        content(focused)
    }
}

@Composable
private fun LivePill() {
    Row(
        modifier = Modifier
            .background(LabColors.LiveRed, RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(6.dp).background(Color.White, CircleShape))
        Spacer(Modifier.width(5.dp))
        Text(
            text = "EN VIVO",
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        color = LabColors.Ink,
        fontSize = 21.sp,
        fontWeight = FontWeight.ExtraBold
    )
}

@Composable
private fun LoadingState(message: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CircularProgressIndicator(color = LabColors.Accent, strokeWidth = 4.dp)
            Text(message, color = LabColors.InkMuted, fontSize = 16.sp)
        }
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    val retryFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { retryFocus.requestFocus() }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .background(LabColors.Surface, RoundedCornerShape(16.dp))
                .border(1.dp, LabColors.LiveRed, RoundedCornerShape(16.dp))
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Error de conexión",
                color = LabColors.Accent,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Text(message, color = LabColors.Ink, fontSize = 15.sp)
            TvFocusableCard(
                onClick = onRetry,
                backgroundColor = LabColors.Primary,
                cornerRadius = 999.dp,
                scaleOnFocus = 1.03f,
                modifier = Modifier.focusRequester(retryFocus)
            ) {
                Text(
                    text = "Reintentar",
                    color = LabColors.PrimaryInk,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                )
            }
        }
    }
}
