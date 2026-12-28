package io.github.girafic.viewerforpenpot.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import io.github.girafic.viewerforpenpot.R
import io.github.girafic.viewerforpenpot.net.PenpotError
import io.github.girafic.viewerforpenpot.net.ServerMessage
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Whether [error] means the server couldn't be reached (offline, DNS, refused, TLS). */
fun isConnectivityError(error: Throwable, countingTimeouts: Boolean = true): Boolean = when (error) {
    is SocketTimeoutException -> countingTimeouts
    is UnknownHostException, is ConnectException, is NoRouteToHostException, is SSLException -> true
    is IOException -> error.message?.contains("Connection reset", ignoreCase = true) == true
    else -> false
}

/** What to tell the user about [error], in the app's language. */
fun Context.errorMessage(error: Throwable): String {
    val r = resources
    return when (error) {
        is PenpotError.InvalidUrl -> getString(R.string.invalid_server_url)
        is PenpotError.InvalidResponse -> getString(R.string.the_server_returned_an_unexpected_response)
        is PenpotError.Unauthorized -> getString(R.string.your_session_has_expired_please_log_in_again)
        is PenpotError.Forbidden -> getString(R.string.the_server_blocked_this_request_403)
        is PenpotError.Decoding -> getString(R.string.could_not_read_the_server_response_x, error.cause?.message ?: "")
        is PenpotError.ExporterUnavailable -> getString(R.string.this_server_has_no_export_service_board_export_is)
        is PenpotError.InvalidPenpotFile -> getString(R.string.this_file_is_not_a_valid_penpot_export)
        is PenpotError.FontTooLarge -> getString(R.string.this_font_file_is_larger_than_30_mb)
        is PenpotError.Server -> when (val message = error.serverMessage) {
            is ServerMessage.WeakPassword -> getString(
                if (message.tooCommon) R.string.this_password_is_too_common_please_choose_a_different_one
                else R.string.use_at_least_8_characters_including_an_uppercase_letter_a,
            )
            ServerMessage.AdminConsoleUnavailable -> getString(R.string.penpot_is_temporarily_unavailable_due_to_a_system_issue)
            ServerMessage.AdminConsoleNotConfigured -> getString(R.string.penpot_can_t_start_yet_this_instance_needs_a_setup_step)
            is ServerMessage.AccountLocked -> r.getQuantityString(
                R.plurals.too_many_failed_attempts_your_account_has_been_locked_for_x, message.minutes, message.minutes,
            )
            ServerMessage.WrongCredentials -> getString(R.string.email_or_password_is_incorrect)
            ServerMessage.AccountWithoutPassword -> getString(R.string.this_account_signs_in_with_google_or_another_service_and)
            ServerMessage.ProfileBlocked -> getString(R.string.the_profile_is_blocked)
            is ServerMessage.Generic -> message.summary?.let { getString(R.string.request_failed_x_x, message.status, it) }
                ?: getString(R.string.request_failed_with_status_x, message.status)
            null -> getString(R.string.request_failed_with_status_x, error.status)
        }
        else -> if (isConnectivityError(error)) getString(R.string.no_connection_to_the_server) else error.localizedMessage ?: error.toString()
    }
}

@Composable
fun errorMessage(error: Throwable): String = LocalContext.current.errorMessage(error)
