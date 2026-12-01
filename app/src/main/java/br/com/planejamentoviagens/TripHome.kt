package br.com.planejamentoviagens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId

internal val Paper = Color(0xFFF5F7F3)
internal val Ink = Color(0xFF172E2A)
internal val Muted = Color(0xFF526862)
internal val Pine = Color(0xFF165648)
internal val Mint = Color(0xFFD7F0E2)
internal val Gold = Color(0xFFFFD29A)
internal val Edge = Color(0xFFDCE6DE)
internal val CardShape = RoundedCornerShape(22.dp)
internal val TripGradient = Brush.linearGradient(listOf(Color(0xFF102D2A), Color(0xFF1C5949)))

@Composable
internal fun TripList(
    trips: List<Trip>, model: PlannerViewModel, open: (Long) -> Unit,
    email: String, signOut: () -> Unit
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var archived by rememberSaveable { mutableStateOf(false) }
    var showingAccount by rememberSaveable { mutableStateOf(false) }
    val visible = trips.filter { it.archived == archived }

    BoxWithConstraints(Modifier.fillMaxSize().background(Paper)) {
        val side = if (maxWidth < 360.dp) 16.dp else 24.dp
        LazyColumn(
            modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = side, end = side, top = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { TripHero(create = { creating = true }, showAccount = { showingAccount = true }) }
            item { TripTabs(archived) { archived = it } }
            if (visible.isEmpty()) item { EmptyTrips(archived) }
            items(visible, key = { it.id }) { trip -> TripCard(trip) { open(trip.id) } }
        }
    }
    if (creating) TripEditor(null, false, { creating = false }) {
        model.save(it)
        creating = false
    }
    if (showingAccount) AlertDialog(
        onDismissRequest = { showingAccount = false },
        shape = CardShape,
        containerColor = Paper,
        title = { Text("Sua conta") },
        text = { Text(email) },
        confirmButton = { TripAction("Sair", onClick = {
            showingAccount = false
            signOut()
        }) },
        dismissButton = { TextButton(onClick = { showingAccount = false }) { Text("Cancelar") } }
    )
}

@Composable
private fun TripHero(create: () -> Unit, showAccount: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(TripGradient)) {
        RouteArtwork(Modifier.matchParentSize())
        Column(
            Modifier.padding(horizontal = 24.dp, vertical = 25.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).background(Color.White.copy(alpha = .13f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center) { Suitcase(Mint) }
                Button(
                    onClick = showAccount,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Ink),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    ProfileIcon()
                    Spacer(Modifier.width(8.dp))
                    Text("Conta", fontWeight = FontWeight.Bold)
                }
            }
            Text("Minhas viagens", style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, color = Color.White)
            Button(
                onClick = create, modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink),
                contentPadding = PaddingValues(horizontal = 18.dp)
            ) {
                Text("+", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.width(8.dp))
                Text("Nova viagem", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ProfileIcon() {
    Canvas(Modifier.size(20.dp)) {
        val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(Ink, radius = size.width * .16f,
            center = Offset(size.width * .5f, size.height * .29f), style = stroke)
        drawArc(
            color = Ink, startAngle = 180f, sweepAngle = 180f, useCenter = false,
            topLeft = Offset(size.width * .18f, size.height * .55f),
            size = Size(size.width * .64f, size.height * .54f), style = stroke
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TripTabs(archived: Boolean, select: (Boolean) -> Unit) {
    PrimaryTabRow(
        selectedTabIndex = if (archived) 1 else 0,
        containerColor = Paper, contentColor = Pine, divider = {}
    ) {
        listOf("Viagens", "Arquivadas").forEachIndexed { index, label ->
            val selected = archived == (index == 1)
            Tab(
                selected = selected, onClick = { select(index == 1) },
                text = { Text(label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                selectedContentColor = Pine, unselectedContentColor = Muted
            )
        }
    }
}

@Composable
private fun EmptyTrips(archived: Boolean) {
    OutlinedCard(Modifier.fillMaxWidth(), shape = CardShape,
        colors = CardDefaults.outlinedCardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, Edge)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TripIcon()
            Text(if (archived) "Nenhuma viagem arquivada" else "Nenhuma viagem cadastrada",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Ink)
            if (!archived) Text("Adicione um destino e escolha as datas para começar seu roteiro.",
                style = MaterialTheme.typography.bodyMedium, color = Muted)
        }
    }
}

@Composable
private fun TripCard(trip: Trip, open: () -> Unit) {
    val today = LocalDate.now(ZoneId.of(trip.zone)).toString()
    val (status, badgeColor) = when {
        trip.archived -> "Arquivada" to Color(0xFFE9EEEC)
        today < trip.start -> "Futura" to Color(0xFFFFE8C9)
        today > trip.end -> "Concluída" to Color(0xFFE9EEEC)
        else -> "Em andamento" to Mint
    }
    OutlinedCard(onClick = open, modifier = Modifier.fillMaxWidth(), shape = CardShape,
        colors = CardDefaults.outlinedCardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, Edge)) {
        Row(Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TripIcon()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(trip.name, color = Ink, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(trip.destinations, color = Muted, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${displayDate(trip.start)} – ${displayDate(trip.end)}",
                    color = Muted, style = MaterialTheme.typography.bodySmall)
                Surface(color = badgeColor, contentColor = Ink, shape = CircleShape) {
                    Text(status, Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                }
            }
            Canvas(Modifier.size(16.dp)) {
                val tip = Offset(size.width * .65f, size.height * .5f)
                drawLine(Pine, Offset(size.width * .35f, size.height * .2f), tip, 1.8.dp.toPx(), StrokeCap.Round)
                drawLine(Pine, tip, Offset(size.width * .35f, size.height * .8f), 1.8.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun TripIcon() {
    Box(Modifier.size(42.dp).background(Mint, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center) { Suitcase(Pine) }
}

@Composable
internal fun RouteArtwork(modifier: Modifier) {
    Canvas(modifier) {
        val origin = Offset(size.width * .77f, size.height * .81f)
        val destination = Offset(size.width * .91f, size.height * .21f)
        val route = Path().apply {
            moveTo(origin.x, origin.y)
            cubicTo(size.width * 1.07f, size.height * .62f,
                size.width * .81f, size.height * .48f, destination.x, destination.y)
        }
        val grid = Mint.copy(alpha = .14f)
        for (ring in 1..3) {
            drawCircle(grid, radius = size.height * (.16f + ring * .13f),
                center = Offset(size.width, size.height * .28f), style = Stroke(1.dp.toPx()))
        }
        drawPath(route, Mint.copy(alpha = .57f), style = Stroke(
            width = 2.dp.toPx(), cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 7.dp.toPx()))
        ))
        drawCircle(Gold, 4.dp.toPx(), origin)
        drawCircle(Mint, 5.dp.toPx(), destination)
        drawCircle(Mint.copy(alpha = .44f), 10.dp.toPx(), destination, style = Stroke(1.dp.toPx()))
    }
}

@Composable
private fun Suitcase(color: Color) {
    Canvas(Modifier.size(24.dp)) {
        val stroke = Stroke(width = 1.65.dp.toPx())
        val corner = CornerRadius(3.dp.toPx())
        val bodyTop = size.height * .34f
        drawRoundRect(color, Offset(size.width * .34f, size.height * .15f),
            Size(size.width * .32f, size.height * .19f), corner, style = stroke)
        drawRoundRect(color, Offset(size.width * .13f, bodyTop),
            Size(size.width * .74f, size.height * .51f), corner, style = stroke)
        for (strap in listOf(.35f, .65f)) {
            drawLine(color, Offset(size.width * strap, size.height * .43f),
                Offset(size.width * strap, size.height * .76f), stroke.width, StrokeCap.Round)
        }
    }
}
