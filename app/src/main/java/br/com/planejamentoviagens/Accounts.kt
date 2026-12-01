package br.com.planejamentoviagens

import android.app.Application
import android.content.Context
import android.util.Patterns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

internal const val legacyTripDatabase = "viagens.db"
private const val legacyOwnerKey = "proprietario_das_viagens_anteriores"

internal sealed interface AccountSession {
    data object Unconfigured : AccountSession
    data object SignedOut : AccountSession
    data object Loading : AccountSession
    data object StorageError : AccountSession
    data class ClaimTrips(val account: TravelAccount) : AccountSession
    data class Ready(val account: TravelAccount, val database: String) : AccountSession
}

internal data class TravelAccount(val id: String, val email: String)

internal enum class AccountAction(val title: String, val button: String) {
    Login("Entre na sua conta", "Entrar"),
    Register("Crie sua conta", "Criar conta"),
    Reset("Recupere sua senha", "Enviar link")
}

internal data class AccountFeedback(val text: String, val error: Boolean)

class AccountViewModel(application: Application) : AndroidViewModel(application) {
    private val auth = FirebaseApp.getApps(application).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
        ?.let { FirebaseAuth.getInstance(it).apply { setLanguageCode("pt-BR") } }
    private val ownership = application.getSharedPreferences("trip_account_ownership", Context.MODE_PRIVATE)
    private val _session = MutableStateFlow<AccountSession>(
        if (auth == null) AccountSession.Unconfigured else AccountSession.Loading
    )
    internal val session = _session.asStateFlow()

    private val _busy = MutableStateFlow(false)
    internal val busy = _busy.asStateFlow()
    private val _feedback = MutableStateFlow<AccountFeedback?>(null)
    internal val feedback = _feedback.asStateFlow()
    private var resolving: Job? = null
    private val authListener = FirebaseAuth.AuthStateListener { resolve(it.currentUser) }

    init {
        auth?.addAuthStateListener(authListener)
    }

    internal fun clearFeedback() {
        _feedback.value = null
    }

    internal fun submit(action: AccountAction, enteredEmail: String, password: String) {
        val auth = auth ?: return
        if (_busy.value || _session.value != AccountSession.SignedOut) return
        val email = enteredEmail.trim()
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            _feedback.value = AccountFeedback("Informe um e-mail válido.", error = true)
            return
        }
        _feedback.value = null
        _busy.value = true
        val task: Task<*> = when (action) {
            AccountAction.Login -> auth.signInWithEmailAndPassword(email, password)
            AccountAction.Register -> auth.createUserWithEmailAndPassword(email, password)
            AccountAction.Reset -> auth.sendPasswordResetEmail(email)
        }
        task.addOnCompleteListener { result ->
            _busy.value = false
            val cause = result.exception
            if (action == AccountAction.Reset && (result.isSuccessful || cause is FirebaseAuthInvalidUserException)) {
                _feedback.value = AccountFeedback(
                    "Se houver uma conta com esse e-mail, você receberá um link para redefinir sua senha.",
                    error = false
                )
            } else if (!result.isSuccessful) {
                val message = when (cause) {
                    is FirebaseNetworkException -> "Confira sua conexão e tente novamente."
                    is FirebaseTooManyRequestsException -> "Muitas tentativas. Aguarde alguns minutos e tente novamente."
                    is FirebaseAuthWeakPasswordException -> "Escolha uma senha mais forte e tente novamente."
                    else -> when (action) {
                        AccountAction.Login -> "E-mail ou senha inválidos, ou conta indisponível."
                        AccountAction.Register -> "Não foi possível criar a conta. Se já tiver cadastro, tente entrar ou recuperar a senha."
                        AccountAction.Reset -> "Não foi possível solicitar a recuperação. Tente novamente."
                    }
                }
                _feedback.value = AccountFeedback(message, error = true)
            }
        }
    }

    internal fun signOut() {
        clearFeedback()
        auth?.signOut()
    }

    internal fun retryStorage() {
        resolve(auth?.currentUser)
    }

    internal fun claimTrips() {
        val pending = _session.value as? AccountSession.ClaimTrips ?: return
        val user = auth?.currentUser ?: return
        if (accountFor(user).id != pending.account.id || resolving?.isActive == true) return
        _session.value = AccountSession.Loading
        resolving = viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                ownership.edit().putString(legacyOwnerKey, pending.account.id).commit()
            }
            _session.value = if (saved) AccountSession.Ready(pending.account, legacyTripDatabase)
                else AccountSession.StorageError
        }
    }

    private fun resolve(user: FirebaseUser?) {
        resolving?.cancel()
        if (user == null) {
            _session.value = AccountSession.SignedOut
            return
        }
        val account = accountFor(user)
        _session.value = AccountSession.Loading
        resolving = viewModelScope.launch {
            _session.value = try {
                withContext(Dispatchers.IO) {
                    val owner = ownership.getString(legacyOwnerKey, null)
                    when {
                        account.id == owner -> AccountSession.Ready(account, legacyTripDatabase)
                        owner == null && hasLegacyTrips() -> AccountSession.ClaimTrips(account)
                        else -> AccountSession.Ready(account, "viagens-${account.id}.db")
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                AccountSession.StorageError
            }
        }
    }

    private fun accountFor(user: FirebaseUser): TravelAccount {
        val project = auth?.app?.options?.projectId.orEmpty()
        val hash = MessageDigest.getInstance("SHA-256")
            .digest("$project:${user.uid}".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return TravelAccount(hash, user.email.orEmpty())
    }

    private suspend fun hasLegacyTrips(): Boolean {
        val app = getApplication<Application>()
        if (!app.getDatabasePath(legacyTripDatabase).exists()) return false
        val database = Room.databaseBuilder(app, TripDatabase::class.java, legacyTripDatabase).build()
        return try {
            database.trips().hasTrips()
        } finally {
            database.close()
        }
    }

    override fun onCleared() {
        auth?.removeAuthStateListener(authListener)
        super.onCleared()
    }
}
