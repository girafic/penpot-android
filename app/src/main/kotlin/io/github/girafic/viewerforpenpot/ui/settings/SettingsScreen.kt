package io.github.girafic.viewerforpenpot.ui.settings

import android.content.res.Configuration
import io.github.girafic.viewerforpenpot.model.PenpotShortcut
import io.github.girafic.viewerforpenpot.ui.components.title
import io.github.girafic.viewerforpenpot.ui.viewer.ReadableWidth
import io.github.girafic.viewerforpenpot.ui.viewer.penpotReadableWidth
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import io.github.girafic.viewerforpenpot.BuildConfig
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.ViewerApp
import io.github.girafic.viewerforpenpot.data.Appearance
import io.github.girafic.viewerforpenpot.model.StoredAccount
import io.github.girafic.viewerforpenpot.ui.auth.LanguagePicker
import io.github.girafic.viewerforpenpot.ui.auth.LoginScreen
import io.github.girafic.viewerforpenpot.ui.components.AccountLabel
import io.github.girafic.viewerforpenpot.ui.components.AppIcon
import io.github.girafic.viewerforpenpot.ui.components.ButtonRole
import io.github.girafic.viewerforpenpot.ui.components.ButtonSize
import io.github.girafic.viewerforpenpot.ui.components.ConfirmDialog
import io.github.girafic.viewerforpenpot.ui.components.ContextMenuBox
import io.github.girafic.viewerforpenpot.ui.components.MenuItem
import io.github.girafic.viewerforpenpot.ui.components.PenpotAvatar
import io.github.girafic.viewerforpenpot.ui.components.PenpotButton
import io.github.girafic.viewerforpenpot.ui.components.PenpotCard
import io.github.girafic.viewerforpenpot.ui.components.PenpotSwitch
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardDivider
import io.github.girafic.viewerforpenpot.ui.components.PenpotCardRow
import io.github.girafic.viewerforpenpot.ui.components.PenpotIcon
import io.github.girafic.viewerforpenpot.ui.components.PenpotLabel
import io.github.girafic.viewerforpenpot.ui.components.PenpotScaffold
import io.github.girafic.viewerforpenpot.ui.components.PenpotSegmentedPicker
import io.github.girafic.viewerforpenpot.ui.components.FullScreenDialog
import io.github.girafic.viewerforpenpot.ui.theme.Penpot
import io.github.girafic.viewerforpenpot.ui.theme.TextRole
import io.github.girafic.viewerforpenpot.ui.theme.workSans
import kotlinx.coroutines.launch

/** Where the settings go. */
enum class SettingsPage { Profile, Password, Notifications, AccessTokens, Appearance, Shortcuts, About, ChangeEmail, DeleteAccount }

/** A scrolling settings page with Penpot's spacing. */
@Composable
fun SettingsPageColumn(padding: androidx.compose.foundation.layout.PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)
            .penpotReadableWidth(ReadableWidth.Form),
        verticalArrangement = Arrangement.spacedBy(16.dp), content = content,
    )
}

/** A card under its uppercase label, and an explanation under it. */
@Composable
fun SettingsSection(title: String?, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) PenpotLabel(title)
        content()
        if (footer != null) Text(footer, style = workSans(TextRole.Caption), color = Penpot.colors.secondaryText)
    }
}

@Composable
private fun IconRow(icon: AppIcon, label: String, onClick: () -> Unit) {
    PenpotCardRow(onClick = onClick) {
        PenpotIcon(icon, null, tint = Penpot.colors.iconGray)
        Text(label)
    }
}

/**
 * The settings hub (the iOS app's `SettingsView`): the active account and the others to
 * switch to, the account's settings, the app's, and Log Out. No link to Penpot's
 * subscription or pricing pages.
 */
@Composable
fun SettingsScreen(onOpen: (SettingsPage) -> Unit, onBack: (() -> Unit)?) {
    val appState = ViewerApp.instance.appState
    val scope = rememberCoroutineScope()
    var addingAccount by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<StoredAccount?>(null) }
    val others = appState.accounts.filter { it.id != appState.accountID }
    PenpotScaffold(title = stringResource(R.string.settings), onBack = onBack) { padding ->
        SettingsPageColumn(padding) {
            PenpotCard {
                PenpotCardRow {
                    PenpotAvatar(appState.profile?.photoId, appState.client?.baseURL?.toString()?.trimEnd('/'), size = 60.dp,
                        initials = appState.profile?.displayName ?: appState.lastEmail)
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(appState.profile?.displayName ?: appState.lastEmail ?: stringResource(R.string.account),
                            style = workSans(TextRole.Title3, FontWeight.SemiBold))
                        (appState.profile?.email ?: appState.lastEmail)?.let {
                            Text(it, style = workSans(TextRole.Subheadline), color = Penpot.colors.secondaryText)
                        }
                        if (appState.accounts.size > 1) {
                            appState.accounts.firstOrNull { it.id == appState.accountID }?.let {
                                Text(it.serverLabel, style = workSans(TextRole.Subheadline), color = Penpot.colors.secondaryText)
                            }
                        }
                    }
                }
                for (account in others) {
                    PenpotCardDivider()
                    ContextMenuBox(
                        onClick = { scope.launch { appState.switchAccount(account.id) } },
                        menu = { dismiss ->
                            MenuItem(stringResource(R.string.log_out), AppIcon.Leave, { dismiss(); removing = account }, destructive = true)
                        },
                    ) { PenpotCardRow(showsChevron = true) { AccountLabel(account, appState.accounts) } }
                }
                PenpotCardDivider()
                IconRow(AppIcon.Add, stringResource(R.string.add_account)) { addingAccount = true }
            }
            SettingsSection(stringResource(R.string.account)) {
                PenpotCard {
                    IconRow(AppIcon.User, stringResource(R.string.profile)) { onOpen(SettingsPage.Profile) }
                    PenpotCardDivider()
                    IconRow(AppIcon.Lock, stringResource(R.string.password)) { onOpen(SettingsPage.Password) }
                    PenpotCardDivider()
                    IconRow(AppIcon.Notifications, stringResource(R.string.notifications)) { onOpen(SettingsPage.Notifications) }
                    PenpotCardDivider()
                    IconRow(AppIcon.Key, stringResource(R.string.access_tokens)) { onOpen(SettingsPage.AccessTokens) }
                }
            }
            SettingsSection(stringResource(R.string.app)) {
                PenpotCard {
                    IconRow(AppIcon.Appearance, stringResource(R.string.appearance)) { onOpen(SettingsPage.Appearance) }
                    PenpotCardDivider()
                    if (offersShortcuts()) {
                        IconRow(AppIcon.Keyboard, stringResource(R.string.keyboard_shortcuts)) { onOpen(SettingsPage.Shortcuts) }
                        PenpotCardDivider()
                    }
                    IconRow(AppIcon.Info, stringResource(R.string.about)) { onOpen(SettingsPage.About) }
                }
            }
            PenpotCard {
                PenpotCardRow(onClick = { appState.logout(deletingLocalData = true) }, showsChevron = false) {
                    Text(stringResource(R.string.log_out), color = Penpot.colors.dangerText)
                }
            }
        }
    }
    if (addingAccount) {
        // A login that didn't happen may have taken the active account's cookie with it.
        val close = {
            addingAccount = false
            appState.restoreActiveCookie()
        }
        FullScreenDialog(onDismiss = close) { LoginScreen(isAddingAccount = true, onClose = close) }
    }
    removing?.let { account ->
        ConfirmDialog(
            stringResource(R.string.log_out_of_this_account),
            listOfNotNull(account.email, account.serverLabel).joinToString("\n"),
            stringResource(R.string.log_out), onConfirm = { appState.removeAccount(account.id) }, onDismiss = { removing = null },
        )
    }
}

/** On a tablet, and on a phone with a keyboard connected. */
@Composable
private fun offersShortcuts(): Boolean {
    val configuration = LocalConfiguration.current
    return configuration.smallestScreenWidthDp >= 600 || configuration.keyboard == Configuration.KEYBOARD_QWERTY
}

/** What Penpot lists under the same name. */
@Composable
fun KeyboardShortcutsScreen(onBack: () -> Unit) {
    PenpotScaffold(title = stringResource(R.string.keyboard_shortcuts), onBack = onBack) { padding ->
        SettingsPageColumn(padding) {
            for ((title, shortcuts) in listOf(R.string.dashboard to PenpotShortcut.dashboard, R.string.boards to PenpotShortcut.boards)) {
                SettingsSection(stringResource(title)) {
                    PenpotCard {
                        shortcuts.forEachIndexed { index, shortcut ->
                            if (index > 0) PenpotCardDivider()
                            PenpotCardRow(trailing = { Text(shortcut.keys[0].label) }) { Text(stringResource(shortcut.title)) }
                        }
                    }
                }
            }
        }
    }
}

/** The app's appearance and language on this device (the account's language is in Profile). */
@Composable
fun AppearanceScreen(onBack: () -> Unit) {
    val settings = ViewerApp.instance.settings
    val context = LocalContext.current
    PenpotScaffold(title = stringResource(R.string.appearance), onBack = onBack) { padding ->
        SettingsPageColumn(padding) {
            SettingsSection(stringResource(R.string.theme), stringResource(R.string.choose_how_the_app_looks_system_follows_your_device)) {
                PenpotSegmentedPicker(
                    settings.appearance, { settings.appearance = it },
                    listOf(Appearance.System to stringResource(R.string.system), Appearance.Light to stringResource(R.string.light),
                        Appearance.Dark to stringResource(R.string.dark)),
                )
            }
            SettingsSection(stringResource(R.string.language),
                stringResource(R.string.sets_this_app_s_language_applied_instantly_to_change_the)) {
                PenpotCard { PenpotCardRow(trailing = { LanguagePicker() }) { Text(stringResource(R.string.app_language)) } }
                // Android 13 keeps each app's language in the system settings too.
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    PenpotButton(
                        stringResource(R.string.change_in_system_settings),
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:${context.packageName}")))
                        },
                        role = ButtonRole.Ghost, size = ButtonSize.Compact, fullWidth = true,
                    )
                }
            }
            SettingsSection(stringResource(R.string.canvas),
                stringResource(R.string.uses_penpot_s_new_render_engine_beta_for_the_canvas_view_android)) {
                PenpotCard {
                    PenpotSwitch(settings.webGLRendering, { settings.webGLRendering = it }, Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Text(stringResource(R.string.webgl_rendering), Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** Version, links, the server, and emptying the image caches. */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val app = ViewerApp.instance
    val uri = LocalUriHandler.current
    val language = LocalConfiguration.current.locales[0].language
    var cleared by remember { mutableStateOf(false) }
    // The privacy policy on the project's site; German has its own page.
    val privacy = "https://girafic.github.io/penpot-ios/" + if (language == "de") "de/datenschutz/" else "privacy/"
    PenpotScaffold(title = stringResource(R.string.about), onBack = onBack) { padding ->
        SettingsPageColumn(padding) {
            SettingsSection(stringResource(R.string.application)) {
                PenpotCard {
                    PenpotCardRow(trailing = { Text(BuildConfig.VERSION_NAME) }) { Text(stringResource(R.string.version)) }
                    PenpotCardDivider()
                    PenpotCardRow(trailing = { Text("${BuildConfig.VERSION_CODE}") }) { Text(stringResource(R.string.build)) }
                    PenpotCardDivider()
                    IconRow(AppIcon.ExternalLink, stringResource(R.string.privacy_policy)) { uri.openUri(privacy) }
                }
            }
            SettingsSection(stringResource(R.string.penpot)) {
                PenpotCard {
                    IconRow(AppIcon.ExternalLink, "penpot.app") { uri.openUri("https://penpot.app") }
                    PenpotCardDivider()
                    IconRow(AppIcon.Help, stringResource(R.string.help_documentation)) { uri.openUri("https://help.penpot.app") }
                    app.appState.client?.baseURL?.let { server ->
                        PenpotCardDivider()
                        PenpotCardRow(trailing = { Text(server.host) }) { Text(stringResource(R.string.connected_server)) }
                    }
                }
            }
            SettingsSection(null, stringResource(if (cleared) R.string.cache_cleared else R.string.removes_downloaded_thumbnails_and_avatars_from_this_device)) {
                PenpotCard {
                    PenpotCardRow(onClick = {
                        app.boardCache.clear()
                        SingletonImageLoader.get(app).let { loader ->
                            loader.memoryCache?.clear()
                            loader.diskCache?.clear()
                        }
                        runCatching { app.http.cache?.evictAll() }
                        cleared = true
                    }, showsChevron = false) {
                        PenpotIcon(AppIcon.Delete, null, tint = Penpot.colors.iconGray)
                        Text(stringResource(R.string.clear_image_cache))
                    }
                }
            }
        }
    }
}
