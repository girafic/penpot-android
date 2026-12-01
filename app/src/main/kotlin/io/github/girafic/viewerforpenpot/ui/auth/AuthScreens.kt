package io.github.girafic.viewerforpenpot.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.net.AuthToken
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.ServerAuthConfig
import io.github.girafic.viewerforpenpot.net.prepareRegister
import io.github.girafic.viewerforpenpot.net.recoverProfile
import io.github.girafic.viewerforpenpot.net.registerProfile
import io.github.girafic.viewerforpenpot.net.requestProfileRecovery
import io.github.girafic.viewerforpenpot.net.verifyToken
import io.github.girafic.viewerforpenpot.ui.components.ButtonRole
import io.github.girafic.viewerforpenpot.ui.components.ButtonSize
import io.github.girafic.viewerforpenpot.ui.components.ButtonText
import io.github.girafic.viewerforpenpot.ui.components.PenpotButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotField
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.components.PenpotSwitch
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The signed-out screens: login, and over it registration or password recovery. */
@Composable
fun AuthFlow() {
    var register by remember { mutableStateOf<Pair<String, ServerAuthConfig>?>(null) }
    var recover by remember { mutableStateOf<Pair<String, String>?>(null) }
    var info by rememberSaveable { mutableStateOf<String?>(null) }
    var prefillEmail by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    when {
        register != null -> {
            val (server, config) = register!!
            BackHandler { register = null }
            RegisterScreen(server, config, onClose = { register = null }, onLogin = { email ->
                prefillEmail = email
                register = null
            })
        }
        recover != null -> {
            val (server, email) = recover!!
            BackHandler { recover = null }
            RecoveryScreen(server, email, onClose = { recover = null }, onPasswordChanged = { email ->
                prefillEmail = email
                info = context.getString(R.string.password_changed_log_in_with_your_new_password)
                recover = null
            })
        }
        else -> androidx.compose.runtime.key(prefillEmail) {
            LoginScreen(
                onRegister = { server, config -> register = server to config },
                onRecover = { server, email -> recover = server to email },
                infoMessage = info,
                email = prefillEmail,
            )
        }
    }
}

private const val RESEND_INTERVAL_MILLIS = 15 * 60 * 1000L

/**
 * Registration (`prepare-register-profile` → `register-profile`). Servers without email
 * verification hand back a session at once; the SaaS mails a link: then the user pastes it,
 * resends it (throttled by the server) or logs in after opening it in a browser.
 */
@Composable
fun RegisterScreen(server: String, config: ServerAuthConfig, onClose: () -> Unit, onLogin: (String) -> Unit) {
    val appState = ViewerApp.instance.appState
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var fullname by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var acceptedTerms by rememberSaveable { mutableStateOf(false) }
    var newsletter by rememberSaveable { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var emailExists by remember { mutableStateOf(false) }
    // Cloudflare challenged the request: the website is the honest way through.
    var blockedByServer by remember { mutableStateOf(false) }
    // The check-email phase: the prepare token, and when the server lets it be resent.
    var prepareToken by rememberSaveable { mutableStateOf<String?>(null) }
    var resendAt by rememberSaveable { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var pasteText by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(resendAt) {
        while (System.currentTimeMillis() < resendAt) {
            now = System.currentTimeMillis()
            delay(1000)
        }
        now = System.currentTimeMillis()
    }

    val name = fullname.trim()
    val passwordError = when {
        password.isEmpty() -> null
        password.length < 8 -> stringResource(R.string.at_least_8_characters)
        password.equals(email, ignoreCase = true) -> stringResource(R.string.the_password_can_t_be_your_email_address)
        else -> null
    }
    val canSubmit = name.isNotEmpty() && "@" in email && password.length >= 8 &&
        !password.equals(email, ignoreCase = true) && (!config.requiresTermsCheckbox || acceptedTerms) && !submitting

    fun handle(failure: Throwable) {
        val penpot = failure as? PenpotError
        error = when {
            penpot?.isUnknownCommand == true -> context.getString(R.string.this_server_doesn_t_support_in_app_registration)
            penpot?.serverErrorCode == "email-already-exists" -> {
                emailExists = true
                context.getString(R.string.an_account_with_this_email_already_exists)
            }
            penpot?.serverErrorCode == "registration-disabled" -> context.getString(R.string.this_server_does_not_allow_new_registrations)
            penpot?.serverErrorCode == "email-domain-is-not-allowed" -> context.getString(R.string.this_email_domain_is_not_allowed_on_this_server)
            penpot?.serverErrorCode == "email-as-password" -> context.getString(R.string.the_password_can_t_be_your_email_address)
            penpot?.serverErrorCode in setOf("email-has-permanent-bounces", "email-has-complaints") ->
                context.getString(R.string.this_email_address_can_t_receive_our_messages)
            penpot is PenpotError.Forbidden -> {
                blockedByServer = true
                context.getString(R.string.the_server_blocked_this_request_please_try_again_or_use_the)
            }
            else -> context.errorMessage(failure)
        }
    }

    fun busy(action: suspend () -> Unit) {
        if (submitting) return
        submitting = true
        error = null
        scope.launch {
            try {
                action()
            } catch (failure: Exception) {
                handle(failure)
            }
            submitting = false
        }
    }

    fun submit() = busy {
        emailExists = false
        blockedByServer = false
        val cookies = ViewerApp.instance.cookies
        cookies.clear(server)
        val client = appState.clientFor(server)
        val token = client.prepareRegister(name, email.trim(), password)
        val result = client.registerProfile(token, newsletter)
        if (result.profile != null || result.invitationToken != null) {
            // The whole profile: the server set the session cookie right here.
            appState.completeRegistration(server, email.trim(), result.profile, client)
        } else {
            prepareToken = token
            resendAt = System.currentTimeMillis() + RESEND_INTERVAL_MILLIS
        }
    }

    PenpotScaffold(
        title = stringResource(if (prepareToken == null) R.string.create_your_account else R.string.check_your_email),
        onBack = onClose,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (prepareToken == null) {
                PenpotField(fullname, { fullname = it }, label = stringResource(R.string.full_name))
                PenpotField(
                    email, { email = it }, label = stringResource(R.string.email),
                    error = if (emailExists) stringResource(R.string.an_account_with_this_email_already_exists) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
                )
                PenpotField(
                    password, { password = it }, label = stringResource(R.string.password), error = passwordError,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                if (config.requiresTermsCheckbox) {
                    PenpotCard {
                        PenpotSwitch(acceptedTerms, { acceptedTerms = it }, Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Text(stringResource(R.string.i_accept_the_terms_of_service_and_privacy_policy), style = workSans(TextRole.Footnote))
                        }
                        PenpotCardDivider()
                        PenpotCardRow {
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                config.termsURL?.let { url ->
                                    PenpotButton(stringResource(R.string.terms_of_service), { uri.openUri(url) }, role = ButtonRole.Link)
                                }
                                config.privacyURL?.let { url ->
                                    PenpotButton(stringResource(R.string.privacy_policy), { uri.openUri(url) }, role = ButtonRole.Link)
                                }
                            }
                        }
                    }
                }
                if (config.offersNewsletter) {
                    PenpotCard {
                        PenpotSwitch(newsletter, { newsletter = it }, Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Text(stringResource(R.string.subscribe_to_penpot_news), style = workSans(TextRole.Footnote))
                        }
                    }
                }
                if (error != null && !emailExists) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(error!!, style = workSans(TextRole.Callout), color = Penpot.colors.dangerText)
                        if (blockedByServer) {
                            PenpotButton(stringResource(R.string.register_on_the_website),
                                { uri.openUri("$server/#/auth/register") }, role = ButtonRole.Link)
                        }
                    }
                }
                if (emailExists) {
                    PenpotButton(stringResource(R.string.log_in_instead), { onLogin(email.trim()) },
                        role = ButtonRole.Secondary, size = ButtonSize.Compact, fullWidth = true)
                }
                BusyPrimaryButton(stringResource(R.string.sign_up), submitting, canSubmit, ::submit)
            } else {
                PenpotCard {
                    PenpotCardRow {
                        Text(stringResource(R.string.we_sent_a_verification_link_to_x, email.trim()), style = workSans(TextRole.Callout))
                    }
                }
                PenpotField(
                    pasteText, { pasteText = it }, label = stringResource(R.string.paste_the_link_from_the_email),
                    singleLine = false, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                )
                PenpotButton(
                    stringResource(R.string.verify),
                    onClick = {
                        val token = AuthToken.fromPastedText(pasteText)
                        if (token == null) {
                            error = context.getString(R.string.that_doesn_t_look_like_a_penpot_link_copy_the_entire_link)
                        } else {
                            busy {
                                val client = appState.clientFor(server)
                                try {
                                    client.verifyToken(token)
                                } catch (failure: PenpotError) {
                                    if (failure.serverErrorReason == "token-expired") {
                                        error = context.getString(R.string.the_link_expired_resend_the_email)
                                        return@busy
                                    }
                                    throw failure
                                }
                                appState.completeRegistration(server, email.trim(), null, client)
                            }
                        }
                    },
                    role = ButtonRole.Secondary, size = ButtonSize.Compact, fullWidth = true,
                    enabled = pasteText.isNotBlank() && !submitting,
                )
                error?.let { Text(it, style = workSans(TextRole.Callout), color = Penpot.colors.dangerText) }
                PenpotButton(
                    stringResource(R.string.i_clicked_the_link_log_in),
                    onClick = {
                        // Opened in a browser: the account is active, the credentials still known.
                        submitting = true
                        error = null
                        scope.launch {
                            runCatching { appState.login(server, email.trim(), password) }.onFailure {
                                error = context.getString(R.string.not_verified_yet_click_the_link_in_the_email_first)
                            }
                            submitting = false
                        }
                    },
                    role = ButtonRole.Ghost, size = ButtonSize.Compact, fullWidth = true, enabled = !submitting,
                )
                PenpotButton(
                    stringResource(R.string.resend_email),
                    onClick = {
                        busy {
                            try {
                                // Redeeming the prepare token again re-sends the email.
                                appState.clientFor(server).registerProfile(prepareToken!!, newsletter)
                                resendAt = System.currentTimeMillis() + RESEND_INTERVAL_MILLIS
                            } catch (failure: PenpotError) {
                                // The 7-day prepare token itself expired: start over.
                                if (failure.serverErrorReason == "token-expired") prepareToken = null else throw failure
                            }
                        }
                    },
                    role = ButtonRole.Ghost, size = ButtonSize.Compact, fullWidth = true,
                    enabled = now >= resendAt && !submitting,
                )
                if (now < resendAt) {
                    val seconds = (resendAt - now) / 1000
                    Text(
                        "${stringResource(R.string.resend_available_in)} %d:%02d".format(seconds / 60, seconds % 60),
                        style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText,
                    )
                }
            }
        }
    }
}

/**
 * Password recovery: the email (`request-profile-recovery`, a neutral answer whatever the
 * address), then a new password with the emailed token (`recover-profile`, 15 minutes).
 */
@Composable
fun RecoveryScreen(server: String, initialEmail: String, onClose: () -> Unit, onPasswordChanged: (String) -> Unit) {
    val appState = ViewerApp.instance.appState
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var phase by rememberSaveable { mutableStateOf("request") }
    var email by rememberSaveable { mutableStateOf(initialEmail) }
    var pasteText by rememberSaveable { mutableStateOf("") }
    var newPassword by rememberSaveable { mutableStateOf("") }
    var repeatPassword by rememberSaveable { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var blockedByServer by remember { mutableStateOf(false) }

    fun sendRequest() {
        submitting = true
        error = null
        blockedByServer = false
        scope.launch {
            try {
                appState.clientFor(server).requestProfileRecovery(email.trim())
                phase = "sent"
            } catch (failure: PenpotError) {
                when (failure.serverErrorCode) {
                    // Older self-hosted servers answer with specifics.
                    "profile-not-verified" -> error = context.getString(R.string.verify_your_email_address_first_check_your_inbox_for_the)
                    "profile-is-muted", "email-has-permanent-bounces", "email-has-complaints" ->
                        error = context.getString(R.string.we_can_t_send_email_to_this_address_contact_your_server)
                    else -> if (failure is PenpotError.Forbidden) {
                        blockedByServer = true
                        error = context.getString(R.string.the_server_blocked_this_request_please_try_again_or_use_the)
                    } else {
                        // No enumeration: anything else reads like a sent email.
                        phase = "sent"
                    }
                }
            } catch (_: Exception) {
                phase = "sent"
            }
            submitting = false
        }
    }

    fun changePassword() {
        val token = AuthToken.fromPastedText(pasteText)
        if (token == null) {
            error = context.getString(R.string.that_link_isn_t_valid_make_sure_you_copied_the_entire_link)
            return
        }
        submitting = true
        error = null
        scope.launch {
            try {
                appState.clientFor(server).recoverProfile(token, newPassword)
                // Logs in where the email is known; otherwise back to a filled-in login.
                val loggedIn = "@" in email && runCatching { appState.login(server, email.trim(), newPassword) }.isSuccess
                if (!loggedIn) onPasswordChanged(email.trim())
            } catch (failure: PenpotError) {
                error = when {
                    failure.serverErrorReason == "token-expired" -> context.getString(R.string.this_link_has_expired_they_last_15_minutes_request_a_new_one)
                    failure.serverErrorCode == "invalid-token" -> context.getString(R.string.that_link_isn_t_valid_make_sure_you_copied_the_entire_link)
                    else -> context.errorMessage(failure)
                }
            } catch (failure: Exception) {
                error = context.errorMessage(failure)
            }
            submitting = false
        }
    }

    PenpotScaffold(title = stringResource(R.string.reset_your_password), onBack = onClose) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val alreadyHaveLink: @Composable () -> Unit = {
                PenpotButton(stringResource(R.string.i_already_have_a_link), { phase = "reset" },
                    role = ButtonRole.Ghost, size = ButtonSize.Compact, fullWidth = true)
            }
            when (phase) {
                "request" -> {
                    PenpotField(email, { email = it }, label = stringResource(R.string.email),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false))
                    BusyPrimaryButton(stringResource(R.string.send_recovery_email), submitting, "@" in email && !submitting, ::sendRequest)
                    alreadyHaveLink()
                }
                "sent" -> {
                    Text(stringResource(R.string.if_an_account_exists_for_x_we_ve_emailed_instructions_the, email.trim()),
                        style = workSans(TextRole.Callout))
                    alreadyHaveLink()
                }
                else -> {
                    PenpotField(pasteText, { pasteText = it }, label = stringResource(R.string.recovery_link), singleLine = false,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
                    PenpotField(
                        newPassword, { newPassword = it }, label = stringResource(R.string.new_password),
                        error = if (newPassword.isEmpty() || newPassword.length >= 8) null else stringResource(R.string.at_least_8_characters),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    PenpotField(
                        repeatPassword, { repeatPassword = it }, label = stringResource(R.string.repeat_password),
                        error = if (repeatPassword.isEmpty() || repeatPassword == newPassword) null else stringResource(R.string.passwords_don_t_match),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    BusyPrimaryButton(
                        stringResource(R.string.change_password_2), submitting,
                        newPassword.length >= 8 && newPassword == repeatPassword && pasteText.isNotBlank() && !submitting,
                        ::changePassword,
                    )
                }
            }
            error?.let {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(it, style = workSans(TextRole.Callout), color = Penpot.colors.dangerText)
                    if (blockedByServer) {
                        PenpotButton(stringResource(R.string.open_the_website),
                            { uri.openUri("$server/#/auth/recovery/request") }, role = ButtonRole.Link)
                    }
                }
            }
        }
    }
}

/** The primary button with a spinner in place of its label while busy. */
@Composable
fun BusyPrimaryButton(title: String, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    PenpotButton(onClick = onClick, enabled = enabled, fullWidth = true) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Penpot.colors.onAccent, strokeWidth = 2.dp)
        } else {
            ButtonText(title)
        }
    }
}
