package io.github.girafic.viewerforpenpot.ui.auth

import android.icu.text.ListFormatter
import android.os.Build
import io.github.girafic.viewerforpenpot.ui.viewer.ReadableWidth
import io.github.girafic.viewerforpenpot.ui.viewer.penpotReadableWidth
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.data.Appearance
import io.github.girafic.viewerforpenpot.model.ServerAddress
import io.github.girafic.viewerforpenpot.model.StoredAccount
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.ServerAuthConfig
import io.github.girafic.viewerforpenpot.net.ServerMessage
import io.github.girafic.viewerforpenpot.net.fetchAuthConfig
import io.github.girafic.viewerforpenpot.ui.components.AccountLabel
import io.github.girafic.viewerforpenpot.ui.components.ButtonRole
import io.github.girafic.viewerforpenpot.ui.components.PenpotButton
import io.github.girafic.viewerforpenpot.ui.components.ButtonText
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotField
import io.github.girafic.viewerforpenpot.ui.components.PenpotPasswordField
import io.github.girafic.viewerforpenpot.ui.components.PenpotLabel
import io.github.girafic.viewerforpenpot.ui.components.PenpotMenuPicker
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.components.PenpotSegmentedPicker
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * A quick pick above the server field, the iOS app's. The dev entries are `localhost`: in the
 * emulator, `adb reverse tcp:3450 tcp:3450` (and 9001, 3449) forwards them to the Mac.
 */
private data class ServerPreset(val label: String, val url: String)

private val serverPresets = listOf(
    ServerPreset("Penpot Cloud", ServerAddress.DEFAULT),
    ServerPreset("Local :9001", "http://localhost:9001"),
    ServerPreset("Dev :3449", "https://localhost:3449"),
    ServerPreset("Dev :3450", "http://localhost:3450"),
)

/**
 * The login form (the iOS app's `LoginView`). [isAddingAccount]: signing in to one more
 * account from Settings, with a way back and an empty form. [server] fills in a server, for a
 * link to one the app has no account on.
 */
@Composable
fun LoginScreen(
    isAddingAccount: Boolean = false,
    server: String? = null,
    onClose: (() -> Unit)? = null,
    onRegister: (server: String, config: ServerAuthConfig) -> Unit = { _, _ -> },
    onRecover: (server: String, email: String) -> Unit = { _, _ -> },
    infoMessage: String? = null,
    /** An email handed back by registration or recovery. */
    email: String? = null,
) {
    val app = ViewerApp.instance
    val appState = app.appState
    val settings = app.settings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    var serverString by rememberSaveable {
        mutableStateOf(server ?: if (isAddingAccount) ServerAddress.DEFAULT else appState.lastServer)
    }
    var email by rememberSaveable { mutableStateOf(email ?: if (isAddingAccount) "" else appState.lastEmail.orEmpty()) }
    var password by rememberSaveable { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // The last login was refused because the account has no password (it signs in with Google,
    // GitHub, …): the message comes with the way to set one.
    var needsPassword by remember { mutableStateOf(false) }
    var authConfig by remember { mutableStateOf(ServerAuthConfig.fallback) }

    val normalized = ServerAddress.normalize(serverString)
    val canSubmit = email.isNotEmpty() && password.isNotEmpty() && normalized != null && !submitting

    // The server's capabilities (registration, demo users), debounced while it's typed.
    LaunchedEffect(normalized) {
        val target = normalized ?: return@LaunchedEffect
        delay(400)
        authConfig = runCatching { appState.clientFor(target).fetchAuthConfig() }.getOrDefault(ServerAuthConfig.fallback)
    }

    fun run(action: suspend () -> Unit) {
        if (submitting) return
        error = null
        needsPassword = false
        // The keyboard would cover the answer, on a phone.
        keyboard?.hide()
        submitting = true
        scope.launch {
            try {
                action()
            } catch (failure: Exception) {
                needsPassword = (failure as? PenpotError.Server)?.serverMessage == ServerMessage.AccountWithoutPassword
                error = context.errorMessage(failure)
            }
            submitting = false
        }
    }

    fun submit() {
        val target = normalized ?: return
        run { appState.login(target, email.trim(), password) }
    }

    val others = appState.accounts.filter { it.id != appState.accountID && appState.isSignedIn(it) }

    PenpotScaffold(
        title = if (isAddingAccount) stringResource(R.string.add_account) else stringResource(R.string.app_title),
        largeTitle = !isAddingAccount,
        onBack = onClose,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .penpotReadableWidth(ReadableWidth.Auth),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PenpotField(
                    serverString, { serverString = it },
                    label = stringResource(R.string.penpot_server),
                    placeholder = ServerAddress.DEFAULT,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (preset in serverPresets) {
                        ServerChip(preset.label, selected = normalized == ServerAddress.normalize(preset.url)) {
                            serverString = preset.url
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PenpotField(
                    email, { email = it }, label = stringResource(R.string.email),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                )
                PenpotPasswordField(
                    password, { password = it }, label = stringResource(R.string.password),
                    imeAction = ImeAction.Go, keyboardActions = KeyboardActions(onGo = { if (canSubmit) submit() }),
                )
            }
            // A login failure is rarely about one field (credentials, server, Cloudflare): a banner.
            error?.let { message ->
                Column {
                    Text(message, style = workSans(TextRole.Callout), color = Penpot.colors.dangerText)
                    if (needsPassword) {
                        PenpotButton(
                            stringResource(R.string.set_a_password),
                            onClick = { normalized?.let { onRecover(it, email) } },
                            role = ButtonRole.Link, enabled = normalized != null && !submitting,
                        )
                    }
                }
            }
            infoMessage?.let { Text(it, style = workSans(TextRole.Callout), color = Penpot.colors.secondaryText) }

            BusyPrimaryButton(stringResource(R.string.log_in), submitting, canSubmit, ::submit)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (authConfig.demoUsersEnabled) {
                    PenpotButton(
                        stringResource(R.string.log_in_as_demo_user),
                        onClick = { normalized?.let { target -> run { appState.loginWithDemoAccount(target) } } },
                        role = ButtonRole.Link, fullWidth = true, enabled = normalized != null && !submitting,
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    PenpotButton(
                        stringResource(R.string.forgot_password),
                        onClick = { normalized?.let { onRecover(it, email) } },
                        role = ButtonRole.Link, enabled = normalized != null && !submitting,
                    )
                    Spacer(Modifier.weight(1f))
                    if (authConfig.registrationEnabled) {
                        PenpotButton(
                            stringResource(R.string.create_account),
                            onClick = { normalized?.let { onRegister(it, authConfig) } },
                            role = ButtonRole.Link, enabled = normalized != null && !submitting,
                        )
                    }
                }
                // Google refuses to sign in inside an app's web view, and Penpot hands a
                // browser's session to no app. Its password recovery gives such an account a
                // password, which is the way in here.
                if (authConfig.signInServices.isNotEmpty() && !needsPassword) {
                    Text(
                        stringResource(
                            R.string.do_you_sign_in_to_penpot_with_x_set_a_password_with_forgot,
                            anyOf(authConfig.signInServices, LocalConfiguration.current.locales[0]),
                        ),
                        style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText,
                    )
                }
            }

            if (!isAddingAccount && others.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PenpotLabel(stringResource(R.string.switch_account))
                    PenpotCard {
                        others.forEachIndexed { index, account ->
                            if (index > 0) PenpotCardDivider()
                            PenpotCardRow(onClick = { scope.launch { appState.switchAccount(account.id) } }) {
                                AccountLabel(account, appState.accounts)
                            }
                        }
                    }
                }
            }

            if (!isAddingAccount) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PenpotLabel(stringResource(R.string.appearance))
                    PenpotSegmentedPicker(
                        settings.appearance, { settings.appearance = it },
                        listOf(
                            Appearance.System to stringResource(R.string.system),
                            Appearance.Light to stringResource(R.string.light),
                            Appearance.Dark to stringResource(R.string.dark),
                        ),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PenpotLabel(stringResource(R.string.language))
                    PenpotCard {
                        PenpotCardRow(trailing = { LanguagePicker() }) { Text(stringResource(R.string.app_language)) }
                    }
                }
            }
        }
    }
}

/** "Google, GitHub or GitLab" in [locale]; before Android 13, which has no "or", with commas. */
private fun anyOf(names: List<String>, locale: Locale): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ListFormatter.getInstance(locale, ListFormatter.Type.OR, ListFormatter.Width.WIDE).format(names)
    } else {
        names.joinToString(", ")
    }

/** "System" and every language of the app, each named in itself. */
@Composable
fun LanguagePicker() {
    val settings = ViewerApp.instance.settings
    val tags = stringArrayResource(R.array.app_languages)
    val options = listOf("" to stringResource(R.string.system)) + tags.map { tag ->
        val locale = Locale.forLanguageTag(tag)
        tag to locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
    }
    PenpotMenuPicker(settings.appLanguage.orEmpty(), options, { settings.setAppLanguage(it.ifEmpty { null }) })
}

/** A server preset: selected while the field matches it. */
@Composable
private fun ServerChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = Penpot.colors
    Text(
        label,
        Modifier
            .border(1.dp, if (selected) colors.accent else colors.secondaryText.copy(alpha = 0.35f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        style = workSans(TextRole.Subheadline, if (selected) FontWeight.SemiBold else FontWeight.Normal),
        color = if (selected) colors.accent else colors.secondaryText,
    )
}
