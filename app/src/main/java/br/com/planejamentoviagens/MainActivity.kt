package br.com.planejamentoviagens

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val account by viewModels<AccountViewModel>()
    private val updates by viewModels<AppUpdateViewModel>()

    override fun onStart() {
        super.onStart()
        updates.checkForUpdate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Pine, primaryContainer = Mint, onPrimaryContainer = Ink,
                secondaryContainer = Gold, onSecondaryContainer = Ink,
                background = Paper, onBackground = Ink, surface = Color.White, onSurface = Ink,
                onSurfaceVariant = Muted, outline = Muted, outlineVariant = Edge
            )) {
                AccountGate(account) { planner, email, signOut -> Planner(planner, email, signOut) }
                val update by updates.available.collectAsStateWithLifecycle()
                update?.let { AppUpdatePrompt(it, updates::dismiss) }
            }
        }
    }
}

@Composable
private fun Planner(model: PlannerViewModel, email: String, signOut: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
    LaunchedEffect(error) {
        error?.let {
            snackbars.showSnackbar(it)
            model.clearError()
        }
    }
    val navigation = rememberNavController()
    Scaffold(snackbarHost = { SnackbarHost(snackbars) }) { padding ->
        NavHost(navigation, "trips", Modifier.padding(padding).fillMaxSize()) {
            composable("trips") {
                val snapshot = state
                if (snapshot == null) Loading() else TripList(
                    snapshot.trips, model, { navigation.navigate("trip/$it") }, email, signOut
                )
            }
            composable("trip/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { route ->
                val snapshot = state
                val trip = snapshot?.trips?.find { it.id == route.arguments?.getLong("id") }
                when {
                    snapshot == null -> Loading()
                    trip == null -> LaunchedEffect(route) {
                        if (navigation.currentBackStackEntry == route) navigation.popBackStack()
                    }
                    else -> TripDetails(trip, snapshot.entries.filter { it.tripId == trip.id }, model) {
                        navigation.popBackStack()
                    }
                }
            }
        }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun TripDetails(trip: Trip, entries: List<Entry>, model: PlannerViewModel, back: () -> Unit) {
    var sectionName by rememberSaveable(trip.id) { mutableStateOf(Section.Overview.name) }
    val section = Section.valueOf(sectionName)
    var day by rememberSaveable(trip.id, trip.start, trip.end) { mutableStateOf(trip.firstVisibleDay()) }
    var editingTrip by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmTripDeletion by rememberSaveable(trip.id) { mutableStateOf(false) }
    val reservations = entries.filter { it.section == Section.Reservations.name }
    val expenses = entries.filter { it.section == Section.Budget.name }
    val activities = entries.filter { it.section == Section.Itinerary.name }
    val checklist = entries.filter { it.section == Section.Checklist.name }
    val outside = activities.filterNot { trip.contains(it.date) }
    val visible = when (section) {
        Section.Itinerary -> activities.filter { it.date == day }
        else -> entries.filter { it.section == section.name }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Paper)) {
        val pageWidth = maxWidth.coerceAtMost(640.dp)
        Column(Modifier.align(Alignment.TopCenter).width(pageWidth).fillMaxHeight()) {
            TripDetailsHeader(trip, back) { editingTrip = true }
            TripSectionTabs(section) { sectionName = it.name }
            key(sectionName) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (section == Section.Overview) {
                        item {
                            Panel {
                                val now = java.time.ZonedDateTime.now(ZoneId.of(trip.zone))
                                val next = activities.filter { activity ->
                                    trip.contains(activity.date) && (
                                        activity.date > now.toLocalDate().toString() ||
                                            activity.date == now.toLocalDate().toString() &&
                                            (activity.time.isBlank() || LocalTime.parse(activity.time) >= now.toLocalTime())
                                        )
                                }.minWithOrNull(compareBy<Entry> { it.date }.thenBy { it.time.ifBlank { "24:00" } }.thenBy { it.position })
                                CardTitle("Próxima atividade")
                                if (next == null) {
                                    Text("Nenhuma atividade futura", color = Muted)
                                } else {
                                    Text(next.title, fontWeight = FontWeight.SemiBold)
                                    Text(listOf(displayDate(next.date), next.time).filter(String::isNotBlank).joinToString(" · "), color = Muted)
                                }
                                if (next != null) {
                                    TextButton(onClick = { day = next.date; sectionName = Section.Itinerary.name }) { Text("Ver no roteiro") }
                                }
                            }
                        }
                        item { BudgetPanel(trip, expenses) }
                        item {
                            Panel {
                                CardTitle("Pendências")
                                Text(checklistSummary(checklist), color = Muted)
                                if (outside.isNotEmpty()) {
                                    Text(if (outside.size == 1) "1 atividade para remanejar" else "${outside.size} atividades para remanejar", color = Pine)
                                }
                                TextButton(onClick = { model.save(trip.copy(archived = !trip.archived)) }) {
                                    Text(if (trip.archived) "Desarquivar viagem" else "Arquivar viagem")
                                }
                                TextButton(onClick = { confirmTripDeletion = true }) {
                                    Text("Excluir viagem", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    } else {
                        if (section == Section.Itinerary) item {
                            val current = LocalDate.parse(day)
                            Panel {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween) {
                                    TextButton(onClick = { day = current.minusDays(1).toString() }, enabled = day > trip.start) { Text("‹ Anterior") }
                                    Text(displayDate(day), fontWeight = FontWeight.SemiBold)
                                    TextButton(onClick = { day = current.plusDays(1).toString() }, enabled = day < trip.end) { Text("Próximo ›") }
                                }
                            }
                        }
                        if (section == Section.Budget) item { BudgetPanel(trip, expenses) }
                        if (section == Section.Checklist && checklist.isNotEmpty()) item {
                            Panel {
                                CardTitle(checklistSummary(checklist))
                                LinearProgressIndicator(
                                    progress = { checklist.count { it.checked }.toFloat() / checklist.size },
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                    color = Pine, trackColor = Mint
                                )
                            }
                        }
                        item { TripAction("+  Adicionar ${section.singular}", onClick = { editingId = 0L }) }
                        if (visible.isEmpty()) item { Panel { Text(emptySection(section), color = Muted) } }
                        if (section == Section.Itinerary) {
                            listOf("Com horário" to visible.filter { it.time.isNotBlank() },
                                "Sem horário" to visible.filter { it.time.isBlank() },
                                "Para remanejar" to outside).forEach { (label, group) ->
                                if (group.isNotEmpty()) item { CardTitle(label) }
                                items(group, key = { it.id }) { entry ->
                                    val index = group.indexOf(entry)
                                    EntryPanel(entry, trip, reservations, { editingId = entry.id }, { deletingId = entry.id },
                                        { model.save(entry.copy(checked = !entry.checked)) },
                                        if (label == "Para remanejar") null else { offset ->
                                            val updated = group.toMutableList()
                                            val other = index + offset
                                            updated[index] = updated[other]
                                            updated[other] = entry
                                            model.reorder(updated)
                                        }, index > 0, index < group.lastIndex)
                                }
                            }
                        } else items(visible, key = { it.id }) { entry ->
                            EntryPanel(entry, trip, reservations, { editingId = entry.id }, { deletingId = entry.id },
                                { model.save(entry.copy(checked = !entry.checked)) })
                        }
                    }
                }
            }
        }
    }

    if (confirmTripDeletion) {
        AlertDialog(
            onDismissRequest = { confirmTripDeletion = false },
            shape = CardShape,
            containerColor = Paper,
            title = { CardTitle("Excluir viagem?") },
            text = {
                Text("Deseja excluir o planejamento de “${trip.name}”? O roteiro, as reservas, as despesas e o checklist serão apagados permanentemente.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmTripDeletion = false
                    model.delete(trip)
                }) { Text("Excluir viagem", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmTripDeletion = false }) { Text("Cancelar") }
            }
        )
    }

    if (editingTrip) TripEditor(trip, expenses.isNotEmpty(), { editingTrip = false }) {
        model.save(it)
        editingTrip = false
    }
    editingId?.let { id ->
        val entry = entries.find { it.id == id }
        if (id == 0L || entry != null) EntryEditor(trip, section, entry, day, reservations, { editingId = null }) {
            model.save(it.copy(position = if (it.id == 0L || entry == null || it.date != entry.date || it.time.isBlank() != entry.time.isBlank()) {
                (entries.maxOfOrNull { saved -> saved.position } ?: -1) + 1
            } else it.position))
            editingId = null
        }
    }
    entries.find { it.id == deletingId }?.let { entry ->
        AlertDialog(onDismissRequest = { deletingId = null }, shape = CardShape, containerColor = Paper,
            title = { CardTitle("Excluir registro?") },
            text = { Text(entry.title) },
            confirmButton = { TextButton(onClick = { model.delete(entry); deletingId = null }) {
                Text("Excluir", color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { TextButton(onClick = { deletingId = null }) { Text("Cancelar") } })
    }
}

@Composable
private fun EntryPanel(
    entry: Entry, trip: Trip, reservations: List<Entry>, edit: () -> Unit, delete: () -> Unit,
    toggle: () -> Unit, move: ((Int) -> Unit)? = null, up: Boolean = false, down: Boolean = false
) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (entry.section == Section.Checklist.name) Checkbox(entry.checked, { toggle() })
            Text(entry.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                textDecoration = if (entry.checked) TextDecoration.LineThrough else null)
        }
        if (entry.category.isNotBlank()) {
            Surface(color = Mint, contentColor = Pine, shape = CircleShape) {
                Text(entry.category, Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
        }
        if (entry.date.isNotBlank()) Text(listOf(displayDate(entry.date), entry.time, entry.zone).filter(String::isNotBlank).joinToString(" · "))
        if (entry.endDate.isNotBlank()) Text("Chegada ou término · ${displayDate(entry.endDate)} · ${entry.endTime} · ${entry.endZone}")
        entry.durationMinutes?.let { Text("$it min") }
        if (entry.location.isNotBlank()) Text(entry.location)
        if (entry.confirmation.isNotBlank()) Text("Confirmação · ${entry.confirmation}")
        reservations.find { it.id == entry.reservationId }?.let {
            Text(listOf("Reserva · ${it.title}", it.confirmation, it.location).filter(String::isNotBlank).joinToString(" · "))
        }
        entry.estimated?.let { Text("Estimado · ${money(trip.currency, it)}") }
        entry.paid?.let { Text("Pago · ${money(trip.currency, it)}") }
        if (entry.notes.isNotBlank()) Text(entry.notes)
        Row {
            TextButton(onClick = edit) { Text("Editar") }
            TextButton(onClick = delete) { Text("Excluir", color = MaterialTheme.colorScheme.error) }
        }
        if (move != null && (up || down)) Row {
            TextButton(onClick = { move(-1) }, enabled = up) { Text("Subir") }
            TextButton(onClick = { move(1) }, enabled = down) { Text("Descer") }
        }
    }
}

@Composable
private fun BudgetPanel(trip: Trip, expenses: List<Entry>) {
    val paid = expenses.fold(java.math.BigInteger.ZERO) { total, entry -> total + (entry.paid ?: 0).toBigInteger() }
    val projected = expenses.fold(java.math.BigInteger.ZERO) { total, entry ->
        total + (entry.paid ?: entry.estimated ?: 0).toBigInteger()
    }
    Panel {
        CardTitle("Orçamento")
        BudgetLine("Limite", trip.budget?.let { money(trip.currency, it) } ?: "A definir")
        BudgetLine("Gasto", money(trip.currency, paid))
        BudgetLine("Total projetado", money(trip.currency, projected))
        trip.budget?.let {
            val balance = it.toBigInteger() - projected
            val background = if (balance.signum() >= 0) Mint else Gold
            Surface(color = background, shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("Saldo projetado", style = MaterialTheme.typography.labelMedium, color = Ink)
                    Text(money(trip.currency, balance), style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, color = Ink)
                }
            }
        }
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth(), shape = CardShape, border = BorderStroke(1.dp, Edge),
        colors = CardDefaults.outlinedCardColors(containerColor = Color.White, contentColor = Ink)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun TripDetailsHeader(trip: Trip, back: () -> Unit, edit: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)
        .clip(RoundedCornerShape(28.dp)).background(TripGradient)) {
        RouteArtwork(Modifier.matchParentSize().padding(top = 48.dp))
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 5.dp, bottom = 18.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = back, colors = ButtonDefaults.textButtonColors(contentColor = Mint)) {
                    Text("‹ Viagens")
                }
                TextButton(onClick = edit, colors = ButtonDefaults.textButtonColors(contentColor = Gold)) {
                    Text("Editar viagem")
                }
            }
            Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(trip.name, style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(trip.destinations, color = Mint, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${displayDate(trip.start)} – ${displayDate(trip.end)}",
                    style = MaterialTheme.typography.labelMedium, color = Mint)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TripSectionTabs(section: Section, select: (Section) -> Unit) {
    PrimaryScrollableTabRow(
        selectedTabIndex = section.ordinal, containerColor = Paper,
        contentColor = Pine, edgePadding = 12.dp, divider = {}
    ) {
        Section.entries.forEach { tab ->
            Tab(selected = section == tab, onClick = { select(tab) },
                text = { Text(tab.label, fontWeight = if (section == tab) FontWeight.Bold else FontWeight.Medium) },
                selectedContentColor = Pine, unselectedContentColor = Muted)
        }
    }
}

@Composable
internal fun TripAction(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)) {
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun CardTitle(label: String) {
    Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Ink)
}

@Composable
private fun BudgetLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, color = Muted, modifier = Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

private fun checklistSummary(items: List<Entry>): String {
    val pending = items.count { !it.checked }
    return when {
        items.isEmpty() -> "Nenhum item no checklist"
        pending == 0 -> "Checklist concluído"
        pending == 1 -> "1 item pendente no checklist"
        else -> "$pending itens pendentes no checklist"
    }
}

private fun emptySection(section: Section): String = when (section) {
    Section.Itinerary -> "Nenhuma atividade para este dia."
    Section.Reservations -> "Nenhuma reserva cadastrada."
    Section.Budget -> "Nenhuma despesa lançada."
    Section.Checklist -> "Nenhum item no checklist."
    Section.Overview -> ""
}

private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.forLanguageTag("pt-BR"))
fun displayDate(value: String): String = LocalDate.parse(value).format(dateFormat)

