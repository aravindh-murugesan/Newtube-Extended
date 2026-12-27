package com.newtube.mobile.ui.playback;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;

import androidx.annotation.Nullable;

import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.AspectRatioFrameLayout;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ViewManager;

import java.lang.ref.WeakReference;

/**
 * Hand-off state for the YouTube-style in-app mini-player.
 *
 * <p>The playback Activity OWNS the {@link ExoPlayer} (see {@link MobilePlaybackService} -
 * the service only wires the media session/notification, background audio already survives the
 * Activity being covered). Minimizing therefore does NOT move the player anywhere:
 * {@link MobilePlaybackActivity} stays alive behind {@code MobileBrowseActivity}, and the card
 * simply re-parents the player's session-long {@link SurfaceTexture} into its own TextureView
 * (see {@link #getSessionTexture()}) - the codec never notices the hand-off. This class is only
 * the bridge between those two activities: "is a mini session active?" plus lazy access to the
 * live player/video/texture (lazy so an engine restart inside the playback activity never
 * leaves the card holding released objects).</p>
 *
 * <p>All access is main-thread (activity lifecycle callbacks + view clicks), so plain statics
 * are safe. The activity is held weakly: if the system destroys the backgrounded player
 * activity, {@link #isActive()} turns false on its own and the bar simply hides.</p>
 */
public final class MiniPlayerBridge {
    /**
     * A screen that can dock the live mini card: Home, Search, and Channel all qualify. The
     * player minimizes onto whichever host was RESUMED most recently - that is exactly the
     * screen sitting underneath the translucent playback window, so a video opened from Search
     * minimizes back onto the search results instead of yanking Home to the front.
     */
    public interface MiniHost {
        /** @return true when the mini card was made visible and scheduled for drawing. */
        boolean prepareMiniPlayerForHandoff(Runnable onDrawn);

        /** The ViewManager view class that reorders this host's Activity to the front. */
        Class<?> getMiniHostViewClass();

        /**
         * Distance in px between the host's card bottom edge and the content bottom (Home's
         * 56dp bottom-nav row; 0 for overlay hosts). Lets the minimize morph land exactly on
         * THIS host's card instead of always assuming Home's geometry.
         */
        int getMiniCardBottomOffsetPx();

        /**
         * Distance in px between a top-docked card/bar and the content top (the host's toolbar
         * height). Defaults to 0 for hosts without a top chrome inset.
         */
        default int getMiniCardTopOffsetPx() {
            return 0;
        }
    }

    /**
     * NEWTUBE(motion): a host card left on screen, frozen on its last frame, while the player comes
     * back over it (see {@link #setPendingCardFold}).
     */
    public interface CardFold {
        /** Hide the card now; run {@code onFolded} once a frame without it is on screen. */
        void fold(@Nullable Runnable onFolded);
    }

    private static final long NAVIGATION_PENDING_MS = 30_000;
    @Nullable
    private static CardFold sPendingFold;

    private static WeakReference<MobilePlaybackActivity> sActivity = new WeakReference<>(null);
    private static WeakReference<MobilePlaybackActivity> sPendingNavigation = new WeakReference<>(null);
    private static WeakReference<MiniHost> sMiniHost = new WeakReference<>(null);
    private static long sPendingNavigationAtMs;
    private static boolean sActive;
    private static Bitmap sHandoffStill;
    private static Bitmap sMiniEntryStill;
    private static Rect sMiniBounds;

    private MiniPlayerBridge() {
    }

    /**
     * Track the host screen currently underneath (or about to be underneath) the player. Called
     * from each host's onResume - the last resumed host is the minimize destination. Hosts stay
     * registered while merely paused (the player on top of them must still find them).
     */
    public static void registerMiniHost(MiniHost host) {
        sMiniHost = new WeakReference<>(host);
    }

    public static void unregisterMiniHost(MiniHost host) {
        if (sMiniHost.get() == host) {
            sMiniHost = new WeakReference<>(null);
        }
    }

    /** The registered destination host, or null (deep-linked player with no screen beneath). */
    @Nullable
    static MiniHost getMiniHost() {
        return sMiniHost.get();
    }

    /**
     * Pre-render the destination card while the playback window still covers it. This closes
     * the one-frame gap between hiding the morphed playback Activity and the host's onResume
     * callback. Kept separate from {@link #activate(MobilePlaybackActivity)} because channel
     * navigation has a different mini-player host and must not let this host claim the shared
     * SurfaceTexture.
     */
    static boolean prepareMiniHostForHandoff(Runnable onDrawn) {
        MiniHost host = sMiniHost.get();
        return host != null && host.prepareMiniPlayerForHandoff(onDrawn);
    }

    /**
     * NEWTUBE(motion): a host pausing with a mini session docked detaches its texture (the player
     * may be about to take it back) but keeps the card showing that last frame instead of hiding
     * it. The expanding player's window draws ~50 ms after the host pauses (Pixel 9), and a card
     * hidden at pause read as a blink: 4 frames of no video before the morph. The player folds the
     * card once its own frame over the card is on screen ({@link #foldHostCard}); a host that
     * resumes or stops first clears or folds it itself. Deliberately not part of the session state
     * that {@link #deactivate()} clears: the player deactivates before it folds.
     */
    public static void setPendingCardFold(@Nullable CardFold fold) {
        sPendingFold = fold;
    }

    public static void clearPendingCardFold(CardFold fold) {
        if (sPendingFold == fold) {
            sPendingFold = null;
        }
    }

    /**
     * NEWTUBE(motion): a host's X is closing the session once its card has animated away; the
     * runnable aborts that (and puts the sound back). A new video delivered to this same live player
     * meanwhile (PlaybackPresenter re-uses it) must not be closed with it: the player calls
     * {@link #cancelClosing()} when it is handed a different video.
     */
    @Nullable
    private static Runnable sClosingAbort;
    private static boolean sClosing;

    static boolean isClosing() {
        return sClosing;
    }

    public static void setClosing(@Nullable Runnable abort) {
        sClosingAbort = abort;
        sClosing = abort != null;
    }

    static void cancelClosing() {
        Runnable abort = sClosingAbort;
        sClosingAbort = null;
        sClosing = false;
        if (abort != null) {
            abort.run();
        }
    }

    private static WeakReference<MobileMiniPlayerController> sHostController = new WeakReference<>(null);

    static void registerHostController(@Nullable MobileMiniPlayerController controller) {
        sHostController = new WeakReference<>(controller);
    }

    static void clearHostController(@Nullable MobileMiniPlayerController controller) {
        if (controller != null && sHostController.get() == controller) {
            sHostController = new WeakReference<>(null);
        }
    }

    /** Synchronously disarms Android 12+ auto-enter PiP on the active mini-player host before internal navigation. */
    public static void disarmActiveHostAutoPip() {
        MobileMiniPlayerController controller = sHostController.get();
        if (controller != null) {
            controller.disarmAutoPip();
        }
    }

    /**
     * True when the live player sits in a different task than {@code host}. Android re-parents an
     * activity that enters PiP into a task of its own whenever its task holds other activities,
     * so after a host's PiP stint the host and the docked player no longer share a task.
     */
    static boolean isPlayerInOtherTask(@Nullable android.app.Activity host) {
        MobilePlaybackActivity player = sActivity.get();
        return host != null && player != null && !player.isFinishing() && !player.isDestroyed()
                && player.getTaskId() != host.getTaskId();
    }

    /**
     * The player is resuming while a host may still show the session texture in PiP (launcher or
     * notification tap): the host releases it before the player re-attaches it.
     */
    static void releaseHostForPlayer() {
        MobileMiniPlayerController controller = sHostController.get();
        if (controller != null) {
            controller.onPlayerReclaim();
        }
    }

    /**
     * The user dismissed a host's PiP window: stop playback and retire the hidden player without
     * bringing any screen of ours back to the front.
     */
    static void closeFromHostPipDismiss() {
        MobilePlaybackActivity activity = sActivity.get();
        deactivate();
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
            activity.closeFromHostPipDismiss();
        }
    }

    /** Refreshes the active host's PiP RemoteActions / aspect ratio (e.g. after a PiP play/pause broadcast). */
    static void refreshHostPipParams() {
        MobileMiniPlayerController controller = sHostController.get();
        if (controller != null) {
            controller.updateHostPipParams();
        }
    }

    static android.util.Rational getPipAspectRatio() {
        MobilePlaybackActivity playerActivity = sActivity.get();
        if (playerActivity != null) {
            return playerActivity.getVideoAspectRatio();
        }
        return new android.util.Rational(16, 9);
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    static java.util.List<android.app.RemoteAction> getPipActions() {
        MobilePlaybackActivity playerActivity = sActivity.get();
        if (playerActivity != null && !playerActivity.isDestroyed()) {
            return playerActivity.buildPipActions();
        }
        return java.util.Collections.emptyList();
    }

    /** Pure decision helper for handing a docked mini-player off to system PiP on app minimize. */
    public static boolean shouldEnterPipFromMiniOnLeave(
            boolean sdkOk,
            boolean miniActive,
            boolean closing,
            boolean pipSupported,
            boolean hostFinishing,
            boolean viewPending,
            boolean recentInternalLaunch,
            boolean playing,
            boolean autoPipMode) {
        return sdkOk
                && miniActive
                && !closing
                && pipSupported
                && !hostFinishing
                && !viewPending
                && !recentInternalLaunch
                && playing
                && autoPipMode;
    }

    static boolean isPlayingForPip(@Nullable ExoPlayer player) {
        return player != null
                && player.getPlayWhenReady()
                && player.getPlaybackState() != androidx.media3.common.Player.STATE_ENDED
                && player.getPlaybackState() != androidx.media3.common.Player.STATE_IDLE;
    }

    static boolean allowsAutoPipOnLeave() {
        MobilePlaybackActivity playerActivity = sActivity.get();
        return playerActivity != null && playerActivity.allowsAutoPipOnLeave();
    }

    /**
     * When the user leaves the app while a video is actively playing in the in-app mini-player,
     * ask the host's own controller to enter system PiP directly (no racy activity relaunch).
     */
    public static boolean enterSystemPipOnLeave(@Nullable android.app.Activity host) {
        MobileMiniPlayerController controller = sHostController.get();
        if (host == null || controller == null || !controller.ownsActivity(host)) {
            return false;
        }
        return controller.onHostUserLeaveHint();
    }

    /** The player now covers the card: fold it, then run {@code onFolded} (at once if none waits). */
    static void foldHostCard(@Nullable Runnable onFolded) {
        CardFold fold = sPendingFold;
        sPendingFold = null;
        if (fold != null) {
            fold.fold(onFolded);
        } else if (onFolded != null) {
            onFolded.run();
        }
    }

    /** Called by the playback activity right before it backgrounds itself into mini mode. */
    static void activate(MobilePlaybackActivity activity) {
        sActivity = new WeakReference<>(activity);
        sActive = true;
    }

    /**
     * Mark a channel route that should become an in-app mini session only if its destination
     * Activity is actually created. Channel-id resolution can be asynchronous, so activating here
     * would strand a detached/shrunk player when lookup fails.
     */
    static void prepareNavigation(MobilePlaybackActivity activity) {
        sPendingNavigation = new WeakReference<>(activity);
        sPendingNavigationAtMs = SystemClock.uptimeMillis();
    }

    /** Called by the channel Activity once the pending route has succeeded. */
    public static boolean completePendingNavigation() {
        MobilePlaybackActivity activity = sPendingNavigation.get();
        boolean fresh = activity != null
                && SystemClock.uptimeMillis() - sPendingNavigationAtMs <= NAVIGATION_PENDING_MS;
        sPendingNavigation = new WeakReference<>(null);
        sPendingNavigationAtMs = 0;

        return fresh && !activity.isFinishing() && !activity.isDestroyed()
                && activity.minimizeForNavigation();
    }

    /** Called when the playback activity takes its surface back (expand / new video / destroy). */
    public static void deactivate() {
        sActive = false;
        sActivity = new WeakReference<>(null);
        sPendingNavigation = new WeakReference<>(null);
        sPendingNavigationAtMs = 0;
        sHandoffStill = null;
        sMiniEntryStill = null;
        sMiniBounds = null;
    }

    /**
     * The session-long video {@link SurfaceTexture} (see MobilePlaybackActivity's persistent
     * surface docs). The Browse card re-parents this into its own TextureView while the mini
     * session is active - the codec's output surface never changes, so playback never stalls.
     */
    @Nullable
    public static SurfaceTexture getSessionTexture() {
        SurfaceTexture texture = isActive() ? sActivity.get().getSessionTexture() : null;
        // #123: never hand out a released texture - TextureView#setSurfaceTexture throws
        // "Cannot setSurfaceTexture to a released SurfaceTexture" (a crash in the field, from
        // MobileBrowseActivity's card). The card then keeps its own texture and shows no video.
        return isUsable(texture) ? texture : null;
    }

    /** #123: a texture a TextureView may adopt: not null and, where Android can tell, not released. */
    static boolean isUsable(@Nullable SurfaceTexture texture) {
        return texture != null && (android.os.Build.VERSION.SDK_INT < 26 || !texture.isReleased());
    }

    /** Last card frame, captured by Browse when it detaches; shown by the expanding player. */
    public static void setHandoffStill(@Nullable Bitmap frame) {
        sHandoffStill = frame;
    }

    /** Initial full-size frame shown while a newly-created mini TextureView adopts the session. */
    static void setMiniEntryStill(@Nullable Bitmap frame) {
        sMiniEntryStill = frame;
    }

    /** Consume the initial mini frame (single use by the destination screen). */
    @Nullable
    public static Bitmap takeMiniEntryStill() {
        Bitmap frame = sMiniEntryStill;
        sMiniEntryStill = null;
        return frame;
    }

    /** Exact on-screen mini rectangle, used to reverse the morph without a geometry jump. */
    public static void setMiniBounds(@Nullable Rect bounds) {
        sMiniBounds = bounds != null ? new Rect(bounds) : null;
    }

    @Nullable
    static Rect takeMiniBounds() {
        Rect bounds = sMiniBounds;
        sMiniBounds = null;
        return bounds;
    }

    /** Consume the captured card frame (single use). */
    @Nullable
    static Bitmap takeHandoffStill() {
        Bitmap frame = sHandoffStill;
        sHandoffStill = null;
        return frame;
    }

    /** True while a live, still-alive player session is docked in the mini bar. */
    public static boolean isActive() {
        if (!sActive) {
            return false;
        }
        MobilePlaybackActivity activity = sActivity.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()
                || activity.getSharedPlayer() == null) {
            deactivate(); // the session died behind our back - self-heal
            return false;
        }
        return true;
    }

    /** The live player to render in the bar, or null when no mini session is active. */
    @Nullable
    public static ExoPlayer getPlayer() {
        return isActive() ? sActivity.get().getSharedPlayer() : null;
    }

    /**
     * NEWTUBE(issue #9): give a host card's video frame (an {@link AspectRatioFrameLayout}, see
     * {@code mobile_mini_player_frame}) the playing video's shape. The card is a fixed 16:9 box and
     * a TextureView scales its buffer to its own bounds, so a 2.35:1 film, a 4:3 clip or a vertical
     * video filled the card stretched. Now it is letterboxed on the card's black background, like
     * the watch page's video box the minimize morph shrinks into it. Unknown size: unchanged.
     * Cheap and idempotent (setAspectRatio only relayouts on a change), so hosts call it from their
     * sync and their progress tick - the tick picks up an autoplayed video of another shape.
     */
    public static void fitToVideo(@Nullable View frame) {
        ExoPlayer player = getPlayer();
        if (!(frame instanceof AspectRatioFrameLayout) || player == null) {
            return;
        }
        VideoSize size = player.getVideoSize();
        if (size.width > 0 && size.height > 0) {
            ((AspectRatioFrameLayout) frame).setAspectRatio(
                    size.width * size.pixelWidthHeightRatio / size.height);
        }
    }

    /**
     * NEWTUBE(loudness): the session's volume as its player controller keeps it, apart from loudness
     * normalization (a direct ExoPlayer write would be undone by the next normalization update);
     * -1 when no mini session is active.
     */
    public static float getVolume() {
        return isActive() ? sActivity.get().getVolume() : -1;
    }

    /** NEWTUBE(loudness): see {@link #getVolume()}. No-op when no mini session is active. */
    public static void setVolume(float volume) {
        if (isActive()) {
            sActivity.get().setVolume(volume);
        }
    }

    /** Metadata of the playing video (title/author for the bar), or null. */
    @Nullable
    public static Video getVideo() {
        return isActive() ? sActivity.get().getVideo() : null;
    }

    /**
     * Expand: bring the (still alive) playback activity back to the front. Its onResume
     * re-claims the video surface and deactivates this bridge. The caller must detach the
     * mini bar's PlayerView first so the surface is free.
     */
    public static void expand(Context context) {
        // #184: before Android 11 the application-context launch (NEW_TASK) can stack a
        // second player above Browse and restart playback. Reorder within the live player's
        // own task, as for system PiP, but only when expanding an existing docked session.
        // Also when the caller left PiP in a task of its own (isPlayerInOtherTask): only a launch
        // from the player's own context reorders the task that really holds the player.
        boolean otherTask = context instanceof android.app.Activity
                && isPlayerInOtherTask((android.app.Activity) context);
        if ((Build.VERSION.SDK_INT < 30 || otherTask) && isActive()) {
            MobilePlaybackActivity player = sActivity.get();
            if (player != null) {
                player.startActivity(new Intent(player, MobilePlaybackActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                return;
            }
        }
        ViewManager.instance(context).startView(PlaybackView.class);
    }

    /** Close from the bar's X: stop playback and finish the hidden playback activity. */
    public static void close() {
        MobilePlaybackActivity activity = sActivity.get();
        deactivate();
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
            activity.closeFromMiniPlayer();
        }
    }
}
