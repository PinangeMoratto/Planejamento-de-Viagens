package br.com.planejamentoviagens

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun AccountGate(
    model: AccountViewModel,
    planner: @Composable (PlannerViewModel, String, () -> Unit) -> Unit
) {
    val session by model.session.collectAsStateWithLifecycle()
    when (val current = session) {
        AccountSession.Unconfigured -> AccountFrame("Configuração da conta") {
            Text("O serviço de login precisa ser configurado para liberar o acesso.", color = Muted)
        }
        AccountSession.Loading -> Box(
            Modifier.fillMaxSize().background(Paper), contentAlignment = Alignment.Center
        ) { CircularProgressIndicator() }
        AccountSession.StorageError -> AccountFrame("Não foi possível abrir as viagens") {
            Text("Tente novamente para acessar as viagens desta conta.", color = Muted)
            TripAction("Tentar novamente", model::retryStorage)
            TextButton(onClick = model::signOut) { Text("Sair") }
        }
        AccountSession.SignedOut -> AccountForm(model)
        is AccountSession.ClaimTrips -> AccountFrame("Vincular viagens do aparelho") {
            Text(
                "Este aparelho já tem viagens salvas. Vincule-as à conta ${current.account.email} para continuar acessando esses dados neste celular.",
                color = Muted
            )
            TripAction("Vincular viagens", model::claimTrips)
            TextButton(onClick = model::signOut) { Text("Trocar de conta") }
        }
        is AccountSession.Ready -> key(current.account.id) {
            AccountPlanner(current.database) { planner(it, current.account.email, model::signOut) }
        }
    }
}

@Composable
private fun AccountPlanner(database: String, content: @Composable (PlannerViewModel) -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val owner = remember(database) {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }
    DisposableEffect(owner) {
        onDispose { owner.viewModelStore.clear() }
    }
    val model = remember(owner, app) {
        ViewModelProvider(owner, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return PlannerViewModel(app, database) as T
            }
        })[PlannerViewModel::class.java]
    }
    content(model)
}

@Composable
private fun AccountForm(model: AccountViewModel) {
    var mode by rememberSaveable { mutableStateOf(AccountAction.Login) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember(mode) { mutableStateOf("") }
    var confirmation by remember(mode) { mutableStateOf("") }
    val processing by model.busy.collectAsStateWithLifecycle()
    val feedback by model.feedback.collectAsStateWithLifecycle()

    fun changeMode(next: AccountAction) {
        model.clearFeedback()
        mode = next
    }
    BackHandler(enabled = mode != AccountAction.Login && !processing) { changeMode(AccountAction.Login) }
    val matching = password == confirmation
    val canSubmit = email.isNotBlank() && !processing && when (mode) {
        AccountAction.Login -> password.isNotBlank()
        AccountAction.Register -> password.length >= 6 && matching
        AccountAction.Reset -> true
    }

    AccountFrame(mode.title) {
        OutlinedTextField(
            value = email, onValueChange = { email = it }, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp), label = { Text("E-mail") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            singleLine = true, enabled = !processing
        )
        if (mode != AccountAction.Reset) {
            PasswordInput("Senha", password, !processing) { password = it }
        }
        if (mode == AccountAction.Register) {
            Text("Use pelo menos 6 caracteres.", style = MaterialTheme.typography.bodySmall, color = Muted)
            PasswordInput("Confirmar senha", confirmation, !processing) { confirmation = it }
            if (confirmation.isNotEmpty() && !matching) {
                Text("As senhas precisam ser iguais.", color = MaterialTheme.colorScheme.error)
            }
        }
        feedback?.let {
            Text(it.text, color = if (it.error) MaterialTheme.colorScheme.error else Pine)
        }
        Button(
            onClick = { model.submit(mode, email, password) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = canSubmit,
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)
        ) { Text(mode.button, fontWeight = FontWeight.SemiBold) }
        if (processing) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (mode == AccountAction.Login) {
            TextButton(enabled = !processing, onClick = { changeMode(AccountAction.Register) }) {
                Text("Criar uma conta")
            }
            TextButton(enabled = !processing, onClick = { changeMode(AccountAction.Reset) }) {
                Text("Esqueci minha senha")
            }
        } else {
            TextButton(enabled = !processing, onClick = { changeMode(AccountAction.Login) }) {
                Text("Voltar para entrar")
            }
        }
    }
}

@Composable
private fun PasswordInput(label: String, value: String, enabled: Boolean, change: (String) -> Unit) {
    OutlinedTextField(
        value, change, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
        label = { Text(label) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation(), enabled = enabled, singleLine = true
    )
}

@Composable
private fun AccountFrame(title: String, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(containerColor = Paper) { insets ->
        Box(
            Modifier.fillMaxSize().padding(insets).imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(TripGradient)) {
                    RouteArtwork(Modifier.matchParentSize().padding(top = 48.dp))
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Minhas Viagens", color = Mint, fontWeight = FontWeight.SemiBold)
                        Text(title, color = Color.White, style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold)
                    }
                }
                Card(
                    modifier = Modifier.fillMaxWidth(), shape = CardShape,
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                        content = content)
                }
            }
        }
    }
}
