package br.com.planejamentoviagens

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate

@Entity
data class Trip(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val destinations: String,
    val start: String,
    val end: String,
    val zone: String,
    val currency: String,
    val budget: Long?,
    val archived: Boolean = false
)

enum class Section(val label: String, val singular: String) {
    Overview("Visão geral", ""), Itinerary("Roteiro", "atividade"),
    Reservations("Reservas", "reserva"), Budget("Orçamento", "despesa"),
    Checklist("Checklist", "item")
}

@Entity(foreignKeys = [ForeignKey(
    entity = Trip::class, parentColumns = ["id"], childColumns = ["tripId"],
    onDelete = ForeignKey.CASCADE
)], indices = [Index("tripId")])
data class Entry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val section: String,
    val title: String,
    val date: String = "",
    val time: String = "",
    val zone: String = "",
    val endDate: String = "",
    val endTime: String = "",
    val endZone: String = "",
    val location: String = "",
    val notes: String = "",
    val durationMinutes: Int? = null,
    val category: String = "",
    val confirmation: String = "",
    val reservationId: Long? = null,
    val estimated: Long? = null,
    val paid: Long? = null,
    val checked: Boolean = false,
    val position: Long = 0
)

@Dao
interface TripDao {
    @Query("SELECT EXISTS(SELECT 1 FROM Trip)")
    suspend fun hasTrips(): Boolean

    @Query("SELECT * FROM Trip ORDER BY archived, start, id")
    fun trips(): Flow<List<Trip>>

    @Query("SELECT * FROM Entry ORDER BY position, id")
    fun entries(): Flow<List<Entry>>

    @Upsert suspend fun save(trip: Trip)
    @Upsert suspend fun save(entry: Entry)
    @Upsert suspend fun save(entries: List<Entry>)
    @Delete suspend fun delete(trip: Trip)
    @Delete suspend fun delete(entry: Entry)
    @Query("UPDATE Entry SET reservationId = NULL WHERE reservationId = :id")
    suspend fun unlinkReservation(id: Long)
}

@Database(entities = [Trip::class, Entry::class], version = 1)
abstract class TripDatabase : RoomDatabase() {
    abstract fun trips(): TripDao
}

data class PlannerState(val trips: List<Trip>, val entries: List<Entry>)

class PlannerViewModel(application: Application, databaseName: String) : AndroidViewModel(application) {
    private val database = Room.databaseBuilder(
        application, TripDatabase::class.java, databaseName
    ).build()
    private val dao = database.trips()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    val state: StateFlow<PlannerState?> = combine(dao.trips(), dao.entries(), ::PlannerState)
        .catch { _error.value = "Não foi possível abrir os dados das viagens." }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun clearError() { _error.value = null }
    fun save(trip: Trip) = write { dao.save(trip) }
    fun save(entry: Entry) = write { dao.save(entry) }
    fun delete(trip: Trip) = write { dao.delete(trip) }

    fun delete(entry: Entry) = write {
        database.withTransaction {
            if (entry.section == Section.Reservations.name) dao.unlinkReservation(entry.id)
            dao.delete(entry)
        }
    }

    fun reorder(entries: List<Entry>) = write {
        dao.save(entries.mapIndexed { index, entry -> entry.copy(position = index.toLong()) })
    }

    private fun write(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _error.value = "Não foi possível atualizar a viagem. Tente novamente."
            }
        }
    }

    override fun onCleared() {
        database.close()
        super.onCleared()
    }
}

fun Trip.contains(date: String): Boolean = date >= start && date <= end

fun Trip.firstVisibleDay(): String {
    val today = LocalDate.now(java.time.ZoneId.of(zone)).toString()
    return if (contains(today)) today else start
}

