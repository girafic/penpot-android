package io.github.girafic.viewerforpenpot.ui.settings

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.model.PenpotLanguage
import io.github.girafic.viewerforpenpot.net.AccessToken
import io.github.girafic.viewerforpenpot.net.CommentNotification
import io.github.girafic.viewerforpenpot.net.InviteNotification
import io.github.girafic.viewerforpenpot.net.NotificationSettings
import io.github.girafic.viewerforpenpot.net.OwnedOrganization
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.TokenExpiration
import io.github.girafic.viewerforpenpot.net.accessTokens
import io.github.girafic.viewerforpenpot.net.createAccessToken
import io.github.girafic.viewerforpenpot.net.deleteAccessToken
import io.github.girafic.viewerforpenpot.net.deleteProfile
import io.github.girafic.viewerforpenpot.net.deleteProfilePhoto
import io.github.girafic.viewerforpenpot.net.fetchNotifications
import io.github.girafic.viewerforpenpot.net.ownedOrganizations
import io.github.girafic.viewerforpenpot.net.requestEmailChange
import io.github.girafic.viewerforpenpot.net.updateNotifications
import io.github.girafic.viewerforpenpot.net.updatePassword
import io.github.girafic.viewerforpenpot.net.updateProfile
import io.github.girafic.viewerforpenpot.net.updateProfilePhoto
import io.github.girafic.viewerforpenpot.ui.LoaderContent
import io.github.girafic.viewerforpenpot.ui.auth.BusyPrimaryButton
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ButtonRole
import io.github.girafic.viewerforpenpot.ui.components.ConfirmDialog
import io.github.girafic.viewerforpenpot.ui.components.ContextMenuBox
import io.github.girafic.viewerforpenpot.ui.components.EmptyStateView
import io.github.girafic.viewerforpenpot.ui.components.ErrorDialog
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotAvatar
import io.github.girafic.viewerforpenpot.ui.components.PenpotButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotField
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotIconButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotMenuPicker
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.components.PenpotSheet
import io.github.girafic.viewerforpenpot.ui.errorMessage
import io.github.girafic.viewerforpenpot.ui.rememberLoader
import io.github.girafic.viewerforpenpot.ui.relativeDate
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

private val client get() = ViewerApp.instance.appState.client ?: error("signed out")

/** A one-button message: "Saved", "Error", "Password changed". */
@Composable
fun MessageDialog(title: String, message: String, onDismiss: () -> Unit, button: String = stringResource(R.string.ok)) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Penpot.colors.page,
        title = { Text(title, style = workSans(TextRole.Headline)) },
        text = { Text(message, style = workSans(TextRole.Subheadline), color = Penpot.colors.secondaryText) },
        confirmButton = { TextButton(onDismiss) { Text(button, color = Penpot.colors.accent) } },
    )
}

/**
 * The profile: avatar, display name and account language (saved together: Penpot never
 * returns the language, and `update-profile` nulls what it doesn't get), the email, and
 * deleting the account.
 */
@Composable
fun ProfileScreen(onOpen: (SettingsPage) -> Unit, onBack: () -> Unit) {
    val app = ViewerApp.instance
    val appState = app.appState
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fullname by rememberSaveable { mutableStateOf(appState.profile?.fullname.orEmpty()) }
    var language by rememberSaveable { mutableStateOf(app.settings.accountLanguage.orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var message by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val name = fullname.trim()
    val canSave = name.isNotEmpty() && (name != appState.profile?.fullname.orEmpty() || language != app.settings.accountLanguage.orEmpty()) && !saving

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        uploading = true
        scope.launch {
            try {
                val jpeg = withContext(Dispatchers.IO) {
                    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, _, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                    preview = bitmap
                    ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
                }
                client.updateProfilePhoto(jpeg, "image/jpeg", "avatar.jpg")
                appState.refreshProfile()
            } catch (failure: Exception) {
                preview = null
                message = true to if (failure is java.io.IOException && failure !is java.net.SocketException) {
                    context.getString(R.string.couldn_t_read_that_image)
                } else context.errorMessage(failure)
            }
            uploading = false
        }
    }

    PenpotScaffold(title = stringResource(R.string.profile), onBack = onBack) { padding ->
        SettingsPageColumn(padding) {
            SettingsSection(null, stringResource(R.string.a_new_photo_may_take_a_moment_to_appear_elsewhere_in_the_app)) {
                PenpotCard {
                    PenpotCardRow {
                        val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        Box(Modifier.alpha(if (uploading) 0.5f else 1f).clickable(enabled = !uploading, onClick = pick)) {
                            val bitmap = preview
                            if (bitmap != null) {
                                Image(bitmap.asImageBitmap(), null, Modifier.size(60.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                            } else {
                                PenpotAvatar(appState.profile?.photoId, appState.client?.baseURL?.toString()?.trimEnd('/'), size = 60.dp,
                                    initials = appState.profile?.displayName ?: appState.lastEmail)
                            }
                            Box(
                                Modifier.align(Alignment.BottomEnd).size(22.dp).background(Penpot.colors.accent, CircleShape)
                                    .border(2.dp, Penpot.colors.page, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { PenpotIcon(AppIcon.Camera, null, size = 12.dp, tint = Penpot.colors.onAccent) }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            PenpotButton(stringResource(R.string.change_photo), pick, role = ButtonRole.Link, enabled = !uploading)
                            if (appState.profile?.photoId != null || preview != null) {
                                Text(
                                    stringResource(R.string.reset_to_default),
                                    Modifier.clickable(enabled = !uploading) {
                                        uploading = true
                                        scope.launch {
                                            try {
                                                client.deleteProfilePhoto()
                                                preview = null
                                                appState.profile?.let { appState.cacheProfile(it.copy(photoId = null)) }
                                            } catch (failure: Exception) {
                                                message = true to context.errorMessage(failure)
                                            }
                                            uploading = false
                                        }
                                    },
                                    style = workSans(TextRole.Callout), color = Penpot.colors.dangerText,
                                )
                            }
                        }
                    }
                }
            }
            SettingsSection(stringResource(R.string.profile), stringResource(R.string.account_language_changes_the_penpot_website_and_the_emails)) {
                PenpotField(fullname, { fullname = it }, label = stringResource(R.string.display_name))
                PenpotCard {
                    PenpotCardRow(trailing = {
                        PenpotMenuPicker(language, listOf("" to stringResource(R.string.auto_detect)) +
                            PenpotLanguage.all.map { it.penpotCode to it.nativeName }, { language = it })
                    }) { Text(stringResource(R.string.account_language)) }
                }
                BusyPrimaryButton(stringResource(R.string.save), saving, canSave) {
                    saving = true
                    scope.launch {
                        try {
                            client.updateProfile(name, language, app.settings.appearance.raw)
                            app.settings.accountLanguage = language
                            appState.profile?.let {
                                appState.cacheProfile(it.copy(fullname = name, lang = language, theme = app.settings.appearance.raw))
                            }
                            message = false to context.getString(R.string.your_profile_has_been_updated)
                        } catch (failure: Exception) {
                            message = true to context.errorMessage(failure)
                        }
                        saving = false
                    }
                }
            }
            SettingsSection(stringResource(R.string.email)) {
                PenpotCard {
                    PenpotCardRow(trailing = { Text(appState.profile?.email ?: appState.lastEmail ?: "—") }) {
                        Text(stringResource(R.string.current))
                    }
                    PenpotCardDivider()
                    PenpotCardRow(onClick = { onOpen(SettingsPage.ChangeEmail) }) { Text(stringResource(R.string.change_email)) }
                }
            }
            PenpotCard {
                PenpotCardRow(onClick = { onOpen(SettingsPage.DeleteAccount) }) {
                    Text(stringResource(R.string.delete_account), color = Penpot.colors.dangerText)
                }
            }
        }
    }
    message?.let { (isError, text) ->
        MessageDialog(stringResource(if (isError) R.string.error else R.string.saved), text, { message = null })
    }
}

/** A new email: a confirmation link with SMTP, at once without. */
@Composable
fun ChangeEmailScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by rememberSaveable { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Boolean?>(null) }
    PenpotScaffold(title = stringResource(R.string.change_email), onBack = onBack) { padding ->
        SettingsPageColumn(padding) {
            SettingsSection(null, stringResource(R.string.penpot_will_email_a_confirmation_link_to_the_new_address)) {
                PenpotField(email, { email = it }, label = stringResource(R.string.new_email),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false))
            }
            error?.let { Text(it, style = workSans(TextRole.Callout), color = Penpot.colors.dangerText) }
            BusyPrimaryButton(stringResource(R.string.request_change), submitting, "@" in email && !submitting) {
                submitting = true
                error = null
                scope.launch {
                    try {
                        result = client.requestEmailChange(email.trim())
                    } catch (failure: Exception) {
                        error = context.errorMessage(failure)
                    }
                    submitting = false
                }
            }
        }
    }
    result?.let { changed ->
        MessageDialog(
            stringResource(if (changed) R.string.email_changed else R.string.check_your_inbox),
            if (changed) stringResource(R.string.your_email_is_now_x, email.trim())
            else stringResource(R.string.we_sent_a_confirmation_link_to_x_open_it_to_finish_changing, email.trim()),
            onDismiss = { result = null; onBack() },
        )
    }
}

/** Deletes the account after the email is typed; owned organizations go with it. */
@Composable
fun DeleteAccountScreen(onBack: () -> Unit) {
    val appState = ViewerApp.instance.appState
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val email = appState.profile?.email ?: appState.lastEmail.orEmpty()
    var typed by rememberSaveable { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var organizations by remember { mutableStateOf<List<OwnedOrganization>>(emptyList()) }
    LaunchedEffect(Unit) { organizations = runCatching { client.ownedOrganizations() }.getOrDefault(emptyList()) }
    PenpotScaffold(title = stringResource(R.string.delete_account), onBack = onBack) { padding ->
        SettingsPageColumn(padding) {
            PenpotCard {
                PenpotCardRow {
                    Text(stringResource(if (organizations.isEmpty()) R.string.this_permanently_deletes_your_penpot_account_and_all_data
                        else R.string.this_can_t_be_undone_your_account_subscription_and), style = workSans(TextRole.Callout))
                }
            }
            if (organizations.isNotEmpty()) {
                SettingsSection(stringResource(R.string.organizations_that_will_be_deleted)) {
                    PenpotCard {
                        organizations.forEachIndexed { index, organization ->
                            if (index > 0) PenpotCardDivider()
                            PenpotCardRow {
                                Column {
                                    Text(organization.name)
                                    Text(
                                        pluralStringResource(R.plurals.x_teams, organization.teamCount ?: 0, organization.teamCount ?: 0) +
                                            " · " + pluralStringResource(R.plurals.x_members, organization.memberCount ?: 0, organization.memberCount ?: 0),
                                        style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            SettingsSection(null, stringResource(R.string.enter_x_to_enable_deletion, email)) {
                PenpotField(typed, { typed = it }, label = stringResource(R.string.type_your_email_to_confirm),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false))
            }
            error?.let { Text(it, style = workSans(TextRole.Callout), color = Penpot.colors.dangerText) }
            PenpotButton(
                stringResource(R.string.delete_account),
                onClick = {
                    deleting = true
                    error = null
                    scope.launch {
                        try {
                            client.deleteProfile()
                            appState.logout(deletingLocalData = true)
                        } catch (failure: Exception) {
                            error = if ((failure as? PenpotError.Server)?.body?.contains("owner-teams-with-people") == true) {
                                context.getString(R.string.you_own_one_or_more_teams_with_other_members_transfer)
                            } else context.errorMessage(failure)
                        }
                        deleting = false
                    }
                },
                role = ButtonRole.Destructive, fullWidth = true,
                enabled = typed.trim().equals(email, ignoreCase = true) && email.isNotEmpty() && !deleting,
            )
        }
    }
}

/** A new password: the current one, the new one twice. */
@Composable
fun PasswordScreen(onBack: () -> Unit) {
    val appState = ViewerApp.instance.appState
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var old by rememberSaveable { mutableStateOf("") }
    var new by rememberSaveable { mutableStateOf("") }
    var repeat by rememberSaveable { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }
    val email = appState.profile?.email ?: appState.lastEmail
    val validation = when {
        new.isNotEmpty() && new.length < 8 -> stringResource(R.string.use_at_least_x_characters, 8)
        new.isNotEmpty() && new.equals(email, ignoreCase = true) -> stringResource(R.string.your_password_can_t_be_the_same_as_your_email)
        repeat.isNotEmpty() && repeat != new -> stringResource(R.string.the_passwords_don_t_match)
        else -> null
    }
    PenpotScaffold(title = stringResource(R.string.password), onBack = onBack) { padding ->
        SettingsPageColumn(padding) {
            val password = KeyboardOptions(keyboardType = KeyboardType.Password)
            PenpotField(old, { old = it }, label = stringResource(R.string.current_password),
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = password)
            PenpotField(new, { new = it }, label = stringResource(R.string.new_password),
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = password)
            PenpotField(repeat, { repeat = it }, label = stringResource(R.string.confirm_new_password),
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = password)
            Text(validation ?: stringResource(R.string.at_least_x_characters_2, 8), style = workSans(TextRole.Footnote),
                color = if (validation != null) Penpot.colors.dangerText else Penpot.colors.secondaryText)
            error?.let { Text(it, style = workSans(TextRole.Callout), color = Penpot.colors.dangerText) }
            BusyPrimaryButton(stringResource(R.string.change_password), submitting,
                validation == null && new.length >= 8 && repeat == new && old.isNotEmpty() && !submitting) {
                submitting = true
                error = null
                scope.launch {
                    try {
                        client.updatePassword(new, old)
                        done = true
                    } catch (failure: Exception) {
                        error = context.errorMessage(failure)
                    }
                    submitting = false
                }
            }
        }
    }
    if (done) {
        MessageDialog(stringResource(R.string.password_changed), stringResource(R.string.your_password_has_been_updated),
            onDismiss = { done = false; onBack() }, button = stringResource(R.string.done))
    }
}

/** Comment and invitation notifications, read through a props merge and saved as a set. */
@Composable
fun NotificationsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = rememberLoader("notifications") { client.fetchNotifications() }
    var edited by remember { mutableStateOf<NotificationSettings?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    PenpotScaffold(title = stringResource(R.string.notifications), onBack = onBack) { padding ->
        LoaderContent(loader, padding) { loaded ->
            val settings = edited ?: loaded
            val comments = listOf(CommentNotification.All to stringResource(R.string.all),
                CommentNotification.Partial to stringResource(R.string.only_mine), CommentNotification.None to stringResource(R.string.none))
            SettingsPageColumn(androidx.compose.foundation.layout.PaddingValues()) {
                SettingsSection(stringResource(R.string.dashboard)) {
                    PenpotCard {
                        PenpotCardRow(trailing = { PenpotMenuPicker(settings.dashboardComments, comments, { edited = settings.copy(dashboardComments = it) }) }) {
                            Text(stringResource(R.string.comments))
                        }
                    }
                }
                SettingsSection(stringResource(R.string.email)) {
                    PenpotCard {
                        PenpotCardRow(trailing = { PenpotMenuPicker(settings.emailComments, comments, { edited = settings.copy(emailComments = it) }) }) {
                            Text(stringResource(R.string.comments))
                        }
                        PenpotCardDivider()
                        PenpotCardRow(trailing = {
                            PenpotMenuPicker(settings.emailInvites, listOf(InviteNotification.All to stringResource(R.string.all),
                                InviteNotification.None to stringResource(R.string.none)), { edited = settings.copy(emailInvites = it) })
                        }) { Text(stringResource(R.string.team_invitations)) }
                    }
                }
                error?.let { Text(it, style = workSans(TextRole.Callout), color = Penpot.colors.dangerText) }
                BusyPrimaryButton(stringResource(R.string.save), saving, edited != null && edited != loaded && !saving) {
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            client.updateNotifications(settings)
                            loader.value = settings
                            edited = null
                            saved = true
                        } catch (failure: Exception) {
                            error = context.errorMessage(failure)
                        }
                        saving = false
                    }
                }
            }
        }
    }
    if (saved) MessageDialog(stringResource(R.string.saved), stringResource(R.string.your_profile_has_been_updated), { saved = false })
}

/** Personal access tokens for Penpot's API: create (the secret shown once), delete. */
@Composable
fun AccessTokensScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val loader = rememberLoader("tokens") { client.accessTokens() }
    var creating by remember { mutableStateOf(false) }
    var created by remember { mutableStateOf<AccessToken?>(null) }
    var deleting by remember { mutableStateOf<AccessToken?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    PenpotScaffold(
        title = stringResource(R.string.access_tokens), onBack = onBack,
        actions = { PenpotIconButton(AppIcon.Add, stringResource(R.string.create_token), { creating = true }) },
    ) { padding ->
        LoaderContent(
            loader, padding, isEmpty = { it.isEmpty() },
            empty = {
                EmptyStateView(stringResource(R.string.no_access_tokens), AppIcon.Key,
                    description = stringResource(R.string.create_a_personal_access_token_to_use_the_penpot_api),
                    actions = { PenpotButton(stringResource(R.string.create_token), { creating = true }) })
            },
        ) { tokens ->
            SettingsPageColumn(androidx.compose.foundation.layout.PaddingValues()) {
                PenpotCard {
                    tokens.forEachIndexed { index, token ->
                        if (index > 0) PenpotCardDivider()
                        ContextMenuBox(onClick = {}, menu = { dismiss ->
                            MenuItem(stringResource(R.string.delete), AppIcon.Delete, { dismiss(); deleting = token }, destructive = true)
                        }) {
                            PenpotCardRow {
                                Column {
                                    Text(token.name)
                                    Text(
                                        token.expiresAt?.let { stringResource(R.string.expires_x, relativeDate(it)) }
                                            ?: stringResource(R.string.never_expires),
                                        style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (creating) {
        var name by remember { mutableStateOf("") }
        var expiration by remember { mutableStateOf(TokenExpiration.Never) }
        var busy by remember { mutableStateOf(false) }
        PenpotSheet(stringResource(R.string.new_token), onDismiss = { creating = false }, dismissible = !busy) { padding ->
            SettingsPageColumn(padding) {
                PenpotField(name, { name = it }, label = stringResource(R.string.name))
                PenpotCard {
                    PenpotCardRow(trailing = {
                        PenpotMenuPicker(expiration, listOf(
                            TokenExpiration.Never to stringResource(R.string.never), TokenExpiration.Days30 to stringResource(R.string.n_30_days),
                            TokenExpiration.Days60 to stringResource(R.string.n_60_days), TokenExpiration.Days90 to stringResource(R.string.n_90_days),
                            TokenExpiration.Days180 to stringResource(R.string.n_180_days),
                        ), { expiration = it })
                    }) { Text(stringResource(R.string.expiration)) }
                }
                BusyPrimaryButton(stringResource(R.string.create_token), busy, name.isNotBlank() && !busy) {
                    busy = true
                    scope.launch {
                        try {
                            created = client.createAccessToken(name.trim(), expiration)
                            creating = false
                            loader.load()
                        } catch (failure: Exception) {
                            error = context.errorMessage(failure)
                        }
                        busy = false
                    }
                }
            }
        }
    }
    created?.let { token ->
        AlertDialog(
            onDismissRequest = { created = null }, containerColor = Penpot.colors.page,
            title = { Text(token.name, style = workSans(TextRole.Headline)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.copy_this_token_now_for_security_penpot_won_t_show_it_again), style = workSans(TextRole.Subheadline))
                    Text(token.token.orEmpty(), style = workSans(TextRole.Footnote), color = Penpot.colors.secondaryText)
                }
            },
            confirmButton = {
                TextButton({ clipboard.setText(AnnotatedString(token.token.orEmpty())); created = null }) {
                    Text(stringResource(R.string.copy_to_clipboard), color = Penpot.colors.accent)
                }
            },
            dismissButton = { TextButton({ created = null }) { Text(stringResource(R.string.done), color = Penpot.colors.accent) } },
        )
    }
    deleting?.let { token ->
        ConfirmDialog(token.name, null, stringResource(R.string.delete), onConfirm = {
            scope.launch {
                try {
                    client.deleteAccessToken(token.id)
                    loader.load()
                } catch (failure: Exception) {
                    error = context.errorMessage(failure)
                }
            }
        }, onDismiss = { deleting = null })
    }
    ErrorDialog(error) { error = null }
}
