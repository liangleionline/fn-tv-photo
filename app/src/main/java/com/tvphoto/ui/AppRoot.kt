package com.tvphoto.ui

import android.app.Activity
import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tvphoto.BuildConfig
import com.tvphoto.R
import com.tvphoto.data.SessionState
import com.tvphoto.ui.components.Spinner
import com.tvphoto.ui.gallery.GalleryScreen
import com.tvphoto.ui.home.HomeScreen
import com.tvphoto.ui.login.LoginScreen
import com.tvphoto.ui.music.MusicUploadScreen
import com.tvphoto.ui.viewer.ViewerScreen
import kotlinx.coroutines.delay

@Composable
fun AppRoot(viewModel: MainViewModel = viewModel()) {
    val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
    val abandoned by viewModel.startupAbandoned.collectAsStateWithLifecycle()
    val startupError by viewModel.startupError.collectAsStateWithLifecycle()
    val recovering by viewModel.recoveringSession.collectAsStateWithLifecycle()
    // The transition screen is not "whatever is loading right now": it is the app starting,
    // once. `libraryReady` latches on the first library that arrives and stays, so a token
    // that expires during start-up — which makes the app re-login and re-read everything —
    // can no longer send the user from home back to the splash and out again. That round
    // trip was visible on the television as a home screen flashing past in the middle.
    val libraryReady by viewModel.libraryReady.collectAsStateWithLifecycle()

    // Every app with a splash screen shows it for at least long enough to be read; below a
    // couple of hundred milliseconds it is not a title, it is a flicker. This applies to the
    // splash only — a device with no account goes to the form immediately, because waiting
    // to show a login screen helps nobody.
    var splashLongEnough by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(MIN_SPLASH_MILLIS)
        splashLongEnough = true
    }

    when {
        sessionState is SessionState.SignedIn -> if (!libraryReady || !splashLongEnough) {
            SplashScreen(LoadingReason.OPENING, onCancel = null)
        } else {
            SignedInRoot(viewModel)
        }

        // A stale token is being replaced behind the user's back. The form is deliberately
        // not shown here: nobody signed out, and a screen that says "log in" over a working
        // re-login is the app asking for something it is already doing.
        recovering -> SplashScreen(LoadingReason.RECOVERING, onCancel = null)

        // An account is on the device and the app has not given up on it: the transition
        // screen holds the window, whether the sign-in is still running or has failed and
        // is waiting to be retried. The login form is *not* a state the app can drift into
        // when a sign-in fails — it is a screen the user has to ask for with Back. That is
        // the rule of this version: the form is the only place with text fields, focusing
        // one is what puts a television's keyboard on screen, and the keyboard outlives the
        // form that opened it.
        viewModel.canSignInAutomatically && !abandoned -> SplashScreen(
            reason = LoadingReason.SIGNING_IN,
            error = startupError,
            onRetry = viewModel::retryStartupSignIn,
            onCancel = viewModel::cancelAutoSignIn,
        )

        // Nothing saved to sign in with, or the user asked for the form: this is the only
        // route into the app that needs a keyboard, so here it is and here it belongs.
        else -> LoginScreen(viewModel, sessionState)
    }
}

/**
 * What the transition screen is standing in for.
 *
 * [SIGNING_IN] and [OPENING] share a title on purpose: from the remote's side it is one
 * wait — 正在准备您的相册 — and only the line under it changes as the app gets further
 * (signing in, then reading the timeline). Two different titles would read as two
 * different screens, which is exactly the flicker this replaced.
 */
private enum class LoadingReason(val title: Int, val hint: Int, val slow: Int) {
    SIGNING_IN(R.string.preparing_library, R.string.login_restoring_hint, R.string.login_restoring_slow),
    RECOVERING(R.string.login_recovering, R.string.login_recovering_hint, R.string.login_recovering_slow),
    OPENING(R.string.preparing_library, R.string.opening_library_hint, R.string.opening_library_slow),
}

/**
 * The screen between pressing 打开 and the library: logo, name, and what the app is doing.
 *
 * It covers the start-up sign-in *and* the timeline fetch that follows it, so the user sees
 * one deliberate transition rather than a login form flashing past and the home screen
 * drawing itself in pieces. Everything on it is static except the status line, because a
 * transition screen that rearranges itself is worse than no transition screen.
 *
 * It has to be able to take the screen forever if the NAS is off, so it says what it is doing
 * and, once that has gone on long enough to look stuck, offers the way out a remote can
 * actually press. The stale-token case has no way out to offer — the re-login is the only
 * route back to the library, and a Back that cancelled it would leave the app on a login
 * form with nothing to explain itself — so [onCancel] is null there and Back stays with
 * whatever the system does by default.
 */
@Composable
private fun SplashScreen(
    reason: LoadingReason,
    onCancel: (() -> Unit)?,
    error: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var slow by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(SLOW_SIGN_IN_MILLIS)
        slow = true
    }

    // A keyboard left behind by an earlier launch — or by the launcher this app was opened
    // from — is a window of its own and stays where it is until something closes it. The
    // screen has no fields to focus, so nothing here asks for one; this only clears what
    // was already there, which is cheap and covers the rest of the ways a keyboard shows up.
    val windowToken = (context as? Activity)?.window?.decorView?.windowToken
    LaunchedEffect(Unit) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(windowToken, 0)
    }

    val failed = error != null
    val unknownReason = stringResource(R.string.startup_failed_unknown)

    // Back is the way to the form, and it is offered exactly when the automatic start has
    // either failed or taken long enough to look stuck. During the first seconds a Back
    // would be a user cancelling something that was about to work.
    if (onCancel != null) {
        BackHandler(enabled = failed || slow) { onCancel() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surface,
                    ),
                ),
            )
            // OK retries a failed start. Handled here rather than with a focusable button
            // because there is nothing else on this screen to focus, and a television with
            // no focus on screen is a television whose remote looks broken.
            .onPreviewKeyEvent { event ->
                val isOk = event.key == Key.DirectionCenter || event.key == Key.Enter
                if (failed && isOk && onRetry != null) {
                    if (event.type == KeyEventType.KeyDown) onRetry()
                    true
                } else {
                    false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // The icon's own artwork, at the size a logo is read at from a sofa. Same file
            // the launcher draws, so the thing on the tile is the thing that fills the
            // screen for the next second.
            Image(
                painter = painterResource(R.drawable.app_icon_foreground),
                contentDescription = null,
                modifier = Modifier.size(LOGO_SIZE),
            )
            Spacer(Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(28.dp))
            if (!failed) {
                Spinner()
                Spacer(Modifier.height(22.dp))
            }
            Text(
                text = stringResource(if (failed) R.string.startup_failed else reason.title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            // The reason, in the server's or the network stack's own words: "login failed",
            // "Failed to connect to /192.168.0.199:5667". A generic "出错了" would leave the
            // one person who can fix this — the owner of the NAS — with nothing to act on.
            Text(
                text = when {
                    failed -> error?.takeIf { it.isNotBlank() } ?: unknownReason
                    slow -> stringResource(reason.slow)
                    else -> stringResource(reason.hint)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (failed) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (failed) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.startup_failed_actions),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** How long a start-up sign-in may run before it is treated as possibly stuck. */
private const val SLOW_SIGN_IN_MILLIS = 6_000L

/**
 * The shortest a television ever sees the splash.
 *
 * A transition screen that comes and goes in three frames is worse than none: the eye
 * catches a logo half-drawn and calls it a stutter. Everything that is already fast stays
 * fast — this only sets a floor under the *screen*, not under the work.
 */
private const val MIN_SPLASH_MILLIS = 900L

/** Big enough to be the thing you look at, small enough to leave room for the words. */
private val LOGO_SIZE = 200.dp

@Composable
private fun SignedInRoot(viewModel: MainViewModel) {
    val stack by viewModel.stack.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // The software keyboard is a window of its own: it does not close because the text field
    // that opened it has gone away. The sign-in form is the only screen in this app with text
    // fields, so its keyboard used to still be up over the first second of the library — half
    // a screen of qwerty over a 加载中 — which is what this dismisses. Closed from here rather
    // than from the form because this is the composable that knows the form has been replaced,
    // and because the same call covers a session recovered from a stale token.
    val windowToken = (context as? Activity)?.window?.decorView?.windowToken
    LaunchedEffect(Unit) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(windowToken, 0)
    }

    var lastBackAt by remember { mutableLongStateOf(0L) }
    var showExitHint by remember { mutableStateOf(false) }

    // Back walks the stack; at the root a second press within the window exits,
    // which is the convention TV users expect and avoids an accidental quit.
    BackHandler {
        if (!viewModel.back()) {
            val now = System.currentTimeMillis()
            if (now - lastBackAt < EXIT_WINDOW_MS) {
                (context as? Activity)?.finish()
            } else {
                lastBackAt = now
                showExitHint = true
            }
        }
    }

    // ------------------------------------------------------------------ 屏保相册
    //
    // The clock, and the two ways out of it. All three live here rather than in the album
    // screens or the viewer because this is the only composable that sees *every* key: a
    // screen only handles the keys it uses, and a user who has walked away from a television
    // is by definition not using any of them.

    val activityAt by viewModel.lastActivityAt.collectAsStateWithLifecycle()
    val screenSaverTarget by viewModel.screenSaverTarget.collectAsStateWithLifecycle()
    val screenSaverActive = stack.any { it is Screen.ScreenSaverAlbum }

    // Coming back to the app counts as activity: a television that was switched to another
    // input for an hour has not been "left alone" in the way this feature means, and firing the
    // screensaver over the first frame back would be a picture nobody asked for.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.recordActivity() }

    // Keyed on the timestamp, so any activity at all cancels the wait and starts a new one —
    // there is no interval to poll. It waits only while there is an album to play and nothing
    // is playing it, which is what stops a second trigger while the first is still loading.
    LaunchedEffect(activityAt, screenSaverTarget, screenSaverActive) {
        val target = screenSaverTarget ?: return@LaunchedEffect
        if (screenSaverActive) return@LaunchedEffect
        delay(BuildConfig.SCREEN_SAVER_IDLE_MILLIS)
        viewModel.openScreenSaver(target)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            // Every key and every touch is recorded, and the screensaver is ended by any of
            // them. Preview, so this sees the key before the screen under it acts on it: the
            // press that wakes the television must not also page the slideshow behind it, which
            // is what would happen if the viewer handled it first and this only ever saw what
            // was left.
            .onPreviewKeyEvent { event ->
                viewModel.recordActivity()
                if (screenSaverActive && event.type == KeyEventType.KeyDown) {
                    viewModel.stopScreenSaver()
                    true
                } else {
                    screenSaverActive
                }
            }
            // A television is not only driven by its remote: a touch screen, a mouse or an air
            // remote's pointer all arrive here, and a screensaver that a tap cannot dismiss is
            // a screensaver somebody has to find the remote for. The press callback is the
            // signal — the gesture itself is never read, which is why a hold works as well as
            // a tap and why nothing here has to know where the pointer was.
            .pointerInput(screenSaverActive) {
                if (!screenSaverActive) return@pointerInput
                detectTapGestures(
                    onPress = {
                        viewModel.recordActivity()
                        viewModel.stopScreenSaver()
                    },
                )
            },
    ) {
        when (val screen = stack.last()) {
            Screen.Home -> HomeScreen(viewModel)

            is Screen.MonthPhotos,
            is Screen.AlbumPhotos,
            is Screen.PersonPhotos,
            is Screen.FolderBrowse,
            -> GalleryScreen(viewModel, screen)

            Screen.Music -> MusicUploadScreen(viewModel)

            // The key is the screen itself, so the viewer's own state — which photo is on
            // screen now, which step is queued — is not carried into the next photo the user
            // opens. Without it, opening a picture straight after the screensaver came back to
            // the screensaver's last frame and its index into somebody else's album.
            is Screen.Viewer -> androidx.compose.runtime.key(screen) {
                ViewerScreen(viewModel, screen, screenSaver = screenSaverActive)
            }

            // The marker screen the screensaver is built from: pushed under the viewer and
            // drawn as a viewer on its own, for the single frame before the viewer arrives and
            // for anything that takes the viewer off the stack.
            is Screen.ScreenSaverAlbum -> androidx.compose.runtime.key(screen) {
                ViewerScreen(viewModel, Screen.Viewer(0, screen.album.name), screenSaver = true)
            }
        }

        if (showExitHint) {
            LaunchedResetHint { showExitHint = false }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                Text(
                    text = androidx.compose.ui.res.stringResource(com.tvphoto.R.string.exit_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** Clears the exit hint shortly after it appears. */
@Composable
private fun LaunchedResetHint(onReset: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(2500)
        onReset()
    }
}

private const val EXIT_WINDOW_MS = 2000L
