package br.com.planejamentoviagens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.math.BigInteger
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Currency
import java.util.Locale

@Composable
fun TripEditor(original: Trip?, lockCurrency: Boolean, close: () -> Unit, save: (Trip) -> Unit) {
    val today = LocalDate.now().toString()
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    var destinations by rememberSaveable { mutableStateOf(original?.destinations.orEmpty()) }
    var destinationQuery by rememberSaveable { mutableStateOf("") }
    val selectedDestinations = remember(destinations) {
        destinations.split("; ").filter(String::isNotBlank)
    }
    var start by rememberSaveable { mutableStateOf(original?.start ?: today) }
    var end by rememberSaveable { mutableStateOf(original?.end ?: today) }
    var zone by rememberSaveable { mutableStateOf(original?.zone ?: ZoneId.systemDefault().id) }
    var currency by rememberSaveable { mutableStateOf(original?.currency ?: deviceCurrency()) }
    var budget by rememberSaveable { mutableStateOf(inputMoney(currency, original?.budget)) }
    val currencies = remember { currencyOptions() }
    val zones by produceState(emptyList<SearchOption>(), start) {
        value = zoneOptions(LocalDate.parse(start))
    }
    val code = currency.trim().uppercase(Locale.ROOT)
    val amount = parseMoney(code, budget)
    val valid = name.isNotBlank() && destinations.isNotBlank() && destinationQuery.isBlank() && start <= end &&
        validZone(zone) && currencyDigits(code) != null && (budget.isBlank() || amount != null)
    Editor(if (original == null) "Nova viagem" else "Editar viagem", valid, close, {
        save(Trip(original?.id ?: 0, name.trim(), destinations.trim(), start, end, zone.trim(), code,
            amount, original?.archived ?: false))
    }) {
        Field("Nome da viagem", name) { name = it }
        DestinationField(
            selected = selectedDestinations,
            query = destinationQuery,
            onQuery = { destinationQuery = it },
            onSelect = { destination ->
                destinations = (selectedDestinations + destination).joinToString("; ")
                destinationQuery = ""
            },
            onRemove = { destination ->
                destinations = selectedDestinations.filterNot { it == destination }.joinToString("; ")
            }
        )
        DateField("Início", start) {
            start = it
            if (end < start) end = start
        }
        DateField("Fim", end) { end = it }
        if (end < start) Text("O fim deve ser na data de início ou depois.", color = MaterialTheme.colorScheme.error)
        CatalogField("Fuso da viagem", zone, zones, select = { zone = it })
        CatalogField("Moeda", currency, currencies, select = { currency = it }, enabled = !lockCurrency)
        if (lockCurrency) Text("Apague as despesas existentes para trocar a moeda.", style = MaterialTheme.typography.bodySmall)
        Field("Limite de gastos", budget, invalid = budget.isNotBlank() && amount == null) { budget = it }
    }
}

@Composable
fun EntryEditor(
    trip: Trip, section: Section, original: Entry?, day: String, reservations: List<Entry>,
    close: () -> Unit, save: (Entry) -> Unit
) {
    val start = original ?: Entry(tripId = trip.id, section = section.name, title = "")
    val itinerary = section == Section.Itinerary
    val reservation = section == Section.Reservations
    val expense = section == Section.Budget
    var title by rememberSaveable { mutableStateOf(start.title) }
    var date by rememberSaveable { mutableStateOf(if (itinerary && !trip.contains(start.date)) day else start.date) }
    var time by rememberSaveable { mutableStateOf(start.time) }
    var zone by rememberSaveable { mutableStateOf(start.zone.ifBlank { trip.zone }) }
    var endDate by rememberSaveable { mutableStateOf(start.endDate) }
    var endTime by rememberSaveable { mutableStateOf(start.endTime) }
    var endZone by rememberSaveable { mutableStateOf(start.endZone.ifBlank { trip.zone }) }
    var location by rememberSaveable { mutableStateOf(start.location) }
    var notes by rememberSaveable { mutableStateOf(start.notes) }
    var duration by rememberSaveable { mutableStateOf(start.durationMinutes?.toString().orEmpty()) }
    var category by rememberSaveable { mutableStateOf(start.category) }
    var confirmation by rememberSaveable { mutableStateOf(start.confirmation) }
    var reservationId by rememberSaveable { mutableStateOf(start.reservationId) }
    var estimate by rememberSaveable { mutableStateOf(inputMoney(trip.currency, start.estimated)) }
    var paid by rememberSaveable { mutableStateOf(inputMoney(trip.currency, start.paid)) }

    val minutes = duration.trim().toIntOrNull()?.takeIf { it > 0 }
    val estimatedAmount = parseMoney(trip.currency, estimate)
    val paidAmount = parseMoney(trip.currency, paid)
    val endValid = endDate.isBlank() || (date.isNotBlank() && time.isNotBlank() && endTime.isNotBlank() &&
        validZone(zone) && validZone(endZone) &&
        !timestamp(endDate, endTime, endZone).isBefore(timestamp(date, time, zone)))
    val valid = title.isNotBlank() &&
        (!itinerary || (trip.contains(date) && (duration.isBlank() || minutes != null))) &&
        (!reservation || (category.isNotBlank() && (date.isBlank() || validZone(zone)) && endValid)) &&
        (!expense || (category.isNotBlank() && (estimatedAmount != null || paidAmount != null) &&
            (estimate.isBlank() || estimatedAmount != null) && (paid.isBlank() || paidAmount != null)))

    Editor(if (original == null) "Adicionar ${section.singular}" else "Editar ${section.singular}", valid, close, {
        save(start.copy(title = title.trim(), date = date, time = time,
            zone = if (reservation && date.isNotBlank()) zone.trim() else "",
            endDate = endDate, endTime = endTime, endZone = if (endDate.isNotBlank()) endZone.trim() else "",
            location = location.trim(), notes = notes.trim(), durationMinutes = minutes,
            category = category.trim(), confirmation = confirmation.trim(), reservationId = reservationId,
            estimated = estimatedAmount, paid = paidAmount))
    }) {
        Field("Nome", title) { title = it }
        if (itinerary) {
            if (original != null && !trip.contains(original.date)) {
                Text("Data anterior · ${displayDate(original.date)}. Escolha um dia da viagem.")
            }
            DateField("Dia da atividade", date, trip.start, trip.end) { date = it }
            TimeField("Horário opcional", time, { time = "" }) { time = it }
            Field("Duração em minutos", duration, invalid = duration.isNotBlank() && minutes == null) { duration = it }
            if (reservations.isNotEmpty()) {
                val selected = reservations.find { it.id == reservationId }
                Choice("Reserva", selected?.title ?: "Sem vínculo",
                    listOf("Sem vínculo" to null) + reservations.map { it.title to it.id }) { reservationId = it }
            }
        }
        if (reservation) {
            Choice("Tipo", category, listOf("Voo", "Hospedagem", "Transporte", "Ingresso", "Outra").map { it to it }) { category = it }
            Field("Código de confirmação", confirmation) { confirmation = it }
            DateField("Partida ou início", date, clear = { date = ""; time = ""; endDate = ""; endTime = "" }) { date = it }
            if (date.isNotBlank()) {
                TimeField("Horário de início", time, { time = "" }) { time = it }
                Field("Fuso de início", zone, invalid = !validZone(zone)) { zone = it }
                DateField("Chegada ou término", endDate, clear = { endDate = ""; endTime = "" }) { endDate = it }
            }
            if (endDate.isNotBlank()) {
                TimeField("Horário de término", endTime, { endTime = "" }) { endTime = it }
                Field("Fuso de término", endZone, invalid = !validZone(endZone)) { endZone = it }
                if (!endValid) Text("Informe os horários e os fusos. O término deve ocorrer após ou no início.")
            }
        }
        if (expense) {
            Choice("Categoria", category, listOf("Alimentação", "Hospedagem", "Transporte", "Passeios", "Compras", "Outros").map { it to it }) { category = it }
            Field("Valor estimado (${trip.currency})", estimate, invalid = estimate.isNotBlank() && estimatedAmount == null) { estimate = it }
            Field("Valor pago (${trip.currency})", paid, invalid = paid.isNotBlank() && paidAmount == null) { paid = it }
        }
        if (section == Section.Checklist) {
            Choice("Categoria opcional", category, listOf("Bagagem", "Documentos", "Antes da partida", "Outros").map { it to it }) { category = it }
        }
        if (itinerary || reservation) Field("Local ou endereço", location) { location = it }
        Field("Observações", notes, singleLine = false) { notes = it }
    }
}

@Composable
private fun Editor(title: String, valid: Boolean, close: () -> Unit, save: () -> Unit, fields: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        shape = CardShape,
        containerColor = Paper,
        titleContentColor = Ink,
        textContentColor = Ink,
        title = { Text(title, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp), content = fields
            )
        },
        confirmButton = { TripAction("Salvar", save, enabled = valid) },
        dismissButton = { TextButton(onClick = close) { Text("Cancelar") } }
    )
}

@Composable
private fun Field(label: String, value: String, enabled: Boolean = true, invalid: Boolean = false,
                  singleLine: Boolean = true, change: (String) -> Unit) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) },
        enabled = enabled, isError = invalid, singleLine = singleLine, maxLines = if (singleLine) 1 else 4,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = androidx.compose.ui.graphics.Color.White,
            unfocusedContainerColor = androidx.compose.ui.graphics.Color.White,
            unfocusedBorderColor = Muted
        ))
}

@Composable
private fun <T> Choice(label: String, current: String, options: List<Pair<String, T>>, pick: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text("$label · ${current.ifBlank { "Selecionar" }}") }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { (name, value) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { pick(value); expanded = false })
            }
        }
    }
}

@Composable
private fun DateField(label: String, value: String, min: String? = null, max: String? = null,
                      clear: (() -> Unit)? = null, pick: (String) -> Unit) {
    val context = LocalContext.current
    Row {
        OutlinedButton(onClick = {
            val initial = (value.ifBlank { min ?: LocalDate.now().toString() }).let(LocalDate::parse)
            val dialog = DatePickerDialog(context, { _, year, month, day ->
                pick(LocalDate.of(year, month + 1, day).toString())
            }, initial.year, initial.monthValue - 1, initial.dayOfMonth)
            val deviceZone = ZoneId.systemDefault()
            min?.let { dialog.datePicker.minDate = LocalDate.parse(it).atStartOfDay(deviceZone).toInstant().toEpochMilli() }
            max?.let { dialog.datePicker.maxDate = LocalDate.parse(it).atStartOfDay(deviceZone).toInstant().toEpochMilli() }
            dialog.show()
        }, modifier = Modifier.weight(1f)) { Text("$label · ${if (value.isBlank()) "Selecionar" else displayDate(value)}") }
        if (clear != null && value.isNotBlank()) TextButton(onClick = clear) { Text("Limpar") }
    }
}

@Composable
private fun TimeField(label: String, value: String, clear: () -> Unit, pick: (String) -> Unit) {
    val context = LocalContext.current
    Row {
        OutlinedButton(onClick = {
            val initial = LocalTime.parse(value.ifBlank { "09:00" })
            TimePickerDialog(context, { _, hour, minute -> pick(LocalTime.of(hour, minute).toString()) },
                initial.hour, initial.minute, true).show()
        }, modifier = Modifier.weight(1f)) { Text("$label · ${value.ifBlank { "Selecionar" }}") }
        if (value.isNotBlank()) TextButton(onClick = clear) { Text("Limpar") }
    }
}

private fun validZone(value: String): Boolean = runCatching { ZoneId.of(value.trim()) }.isSuccess
private fun timestamp(date: String, time: String, zone: String) =
    LocalDate.parse(date).atTime(LocalTime.parse(time)).atZone(ZoneId.of(zone.trim())).toInstant()

private fun currencyDigits(code: String): Int? =
    runCatching { Currency.getInstance(code).defaultFractionDigits }.getOrNull()?.takeIf { it >= 0 }

private fun parseMoney(code: String, value: String): Long? {
    val digits = currencyDigits(code) ?: return null
    val cleaned = value.trim().replace(',', '.')
    if (!Regex("[0-9]+(\\.[0-9]+)?").matches(cleaned)) return null
    return runCatching { cleaned.toBigDecimal().movePointRight(digits).longValueExact() }.getOrNull()
}

private fun inputMoney(code: String, value: Long?): String =
    value?.let { BigDecimal.valueOf(it, currencyDigits(code) ?: 2).toPlainString().replace('.', ',') }.orEmpty()

fun money(code: String, value: Long): String = money(code, value.toBigInteger())

fun money(code: String, value: BigInteger): String {
    val digits = currencyDigits(code) ?: 2
    return NumberFormat.getCurrencyInstance(Locale.forLanguageTag("pt-BR")).apply {
        currency = Currency.getInstance(code)
        minimumFractionDigits = digits
        maximumFractionDigits = digits
    }.format(BigDecimal(value, digits))
}
