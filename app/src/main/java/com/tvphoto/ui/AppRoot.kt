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
import androidx.compose.ui.input.key.KeyEventType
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
    val settled by viewModel.startupSettled.collectAsStateWithLifecycle()
    val recovering by viewModel.recoveringSession.collectAsStateWithLifecycle()
    // Read here for one reason: the first screen of the library is a network round-trip
    // away, and answering it with the *home screen* already drawn — rail, empty content,
    // 加载中 in the middle — looked like a page caught halfway through building itself
    // rather than like the app starting. The transition screen covers that second too, so
    // what a remote presses 打开 on is one idea from logo to library instead of three
    // half-built pages.
    val timeline by viewModel.timeline.collectAsStateWithLifecycle()

    when {
        sessionState is SessionState.SignedIn -> if (timeline is ContentState.Loading) {
            SplashScreen(LoadingReason.OPENING, onCancel = null)
        } else {
            SignedInRoot(viewModel)
        }

        // The account is on the device and the start-up sign-in has not settled. The form
        // is not shown, not even for a frame — see `startupSettled`, which is the whole
        // reason the on-screen keyboard stopped appearing over the library.
        !settled -> SplashScreen(LoadingReason.SIGNING_IN) { viewModel.cancelAutoSignIn() }

        // A stale token is being replaced behind the user's back. The form is deliberately
        // not shown here either: nobody signed out, and a screen that says "log in" over a
        // working re-login is the app asking for something it is already doing. A re-login
        // that really fails leaves `SessionState.Failed`, which falls through to the form
        // below with the server's own reason on it.
        recovering -> SplashScreen(LoadingReason.RECOVERING, onCancel = null)

        // Nothing to sign in with, or the start-up sign-in has failed: this is the only
        // route into the app that needs a keyboard, so it asks for one.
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
) {
    var slow by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(SLOW_SIGN_IN_MILLIS)
        slow = true
    }

    if (onCancel != null) {
        BackHandler(enabled = slow) { onCancel() }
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
            ),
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
            Spinner()
            Spacer(Modifier.height(22.dp))
            Text(
                text = stringResource(reason.title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(if (slow) reason.slow else reason.hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** How long a start-up sign-in may run before it is treated as possibly stuck. */
private const val SLOW_SIGN_IN_MILLIS = 6_000L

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
