package com.newtube.mobile.ui.playback;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;

import com.google.android.material.card.MaterialCardView;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.views.ViewManager;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.common.FrameGate;
import com.newtube.mobile.ui.common.MobileActivity;
import com.newtube.mobile.ui.common.Motion;

import java.util.ArrayList;
import java.util.List;

/**
 * Renders an active {@link MiniPlayerBridge} session inside a screen's floating mini card.
 *
 * <p>The playback Activity still owns both ExoPlayer and its session-long SurfaceTexture. This
 * controller only adopts that texture into a temporary TextureView while its host Activity is in
 * front, then returns it before the host pauses. Keeping this small host adapter outside the
 * channel Activity makes the surface ownership rules identical to Home's proven mini-player.</p>
 */
public final class MobileMiniPlayerController {
    private static final long TICK_MS = 500;
    private static final long ENTRY_DURATION_MS = 280;
    /** NEWTUBE(motion): the longest the expanding player waits for this card to fold. */
    private static final long FOLD_WAIT_MS = 50;

    private final Activity mActivity;
    private final View mBar;
    /** NEWTUBE(haptics): stopped before this controller moves the card itself (MiniCardSwipe#stop). */
    private MiniCardSwipe mSwipe;
    private final MiniPlayerStyleHelper mStyleHelper;
    private final FrameLayout mFrame;
    private final ImageView mFreeze;
    private final ProgressBar mProgress;
    private final Runnable mTick = this::onTick;
    /**
     * SCREEN-ON (#50): the card's screen-on hold follows the player's own events, not the 500 ms
     * tick. The tick stops when the host pauses, but the card stays up (frozen, audio playing) while
     * a translucent window such as the card menu sits on top and the host never reaches onStop - a
     * pause or end there must still let the screen go, and playing there must still hold it.
     */
    private final Player.Listener mScreenOnListener = new Player.Listener() {
        @Override
        public void onEvents(Player player, Player.Events events) {
            if (events.containsAny(Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED)) {
                setKeepScreenOn(isActivelyPlaying(player));
                updateHostPipParams();
            }
        }
    };
    private Player mScreenOnPlayer;

    private TextureView mTexture;
    private boolean mEntryAnimating;
    private boolean mTextureHasFrame;
    /** NEWTUBE(motion): pre-drawn for a minimize; the buttons fade in once the host is in front. */
    private boolean mButtonsFadePending;
    private final MiniPlayerBridge.CardFold mCardFold = this::foldForPlayer;

    // Direct host PiP state (no racy relaunch of MobilePlaybackActivity when leaving to Home).
    private boolean mInPip;
    private boolean mPipEnterPending;
    private boolean mAutoPipArmed;
    private boolean mHostPaused;
    private boolean mHostStopped;
    private boolean mPipLayoutApplied;
    /**
     * PiP entry chrome: everything but the card's own video is hidden and the card loses its
     * corners/elevation, but the card keeps its exact on-screen rectangle. The system's enter
     * animation crops to the sourceRectHint (that rectangle), so the video morphs straight from the
     * card into the PiP window. Growing the card to fill the window BEFORE entry (the previous
     * behavior) made the shrink start from a full-window video: the user saw the app turn into a
     * big video window first and only then scale down into PiP.
     */
    private boolean mPipChromeApplied;
    /**
     * Left PiP while not stopped: an expand (onResume follows, see {@link #sync}) or a dismiss
     * (onStop follows, see {@link #onHostStop}). Mirrors MobilePlaybackActivity#mPipDismissPending.
     */
    private boolean mPipExitPending;
    /**
     * The player took the session back while this host lived in its own task (Android re-parents a
     * pinned activity into a new task when its task holds other activities). That task is removed
     * once it is covered, so the app never keeps a second Home/Search instance in another task.
     */
    private boolean mRemoveTaskOnStop;
    /** The session was handed back to the player; leaving PiP / stopping must not close it. */
    private boolean mHandedBack;
    @Nullable private ViewGroup.LayoutParams mSavedBarLp;
    @Nullable private ViewGroup.LayoutParams mSavedVideoBoxLp;
    @Nullable private ViewGroup.LayoutParams mSavedFrameLp;
    private float mSavedBarRadius;
    private float mSavedBarElevation;
    private boolean mSavedBarShape;
    @Nullable private Drawable mSavedParentBg;
    private final List<View> mHiddenForPip = new ArrayList<>();

    public MobileMiniPlayerController(Activity activity) {
        this(activity, View.NO_ID);
    }

    public MobileMiniPlayerController(Activity activity, int bottomNavViewId) {
        mActivity = activity;
        mBar = activity.findViewById(R.id.mobile_mini_player);
        mFrame = activity.findViewById(R.id.mobile_mini_player_frame);
        mFreeze = activity.findViewById(R.id.mobile_mini_freeze);
        mProgress = activity.findViewById(R.id.mobile_mini_progress);

        View.OnClickListener expand = v -> {
            if (mClosing || mInPip || !MiniPlayerBridge.isActive()) {
                return; // a closed card leaving or currently in system PiP
            }
            disarmAutoPip();
            publishBounds();
            if (MiniPlayerBridge.isPlayerInOtherTask(mActivity)) {
                // This host came back from its own PiP task: the player lives in the old one.
                // Reorder that task (MiniPlayerBridge.expand) and retire this copy once covered.
                mRemoveTaskOnStop = true;
            }
            MiniPlayerBridge.expand(mActivity);
        };
        mBar.setOnClickListener(expand);
        mFrame.setOnClickListener(expand);

        int topOffsetPx = activity.getResources().getDimensionPixelSize(R.dimen.mobile_title_bar_height);
        mStyleHelper = new MiniPlayerStyleHelper(
                mBar,
                topOffsetPx,
                0,
                bottomNavViewId,
                new MiniPlayerStyleHelper.Callbacks() {
                    @Override
                    public boolean canInteract() {
                        return !mClosing && !mInPip && !mEntryAnimating && MiniPlayerBridge.isActive();
                    }

                    @Override
                    public void onClose() {
                        close();
                    }

                    @Override
                    public void onBoundsChanged() {
                        publishBounds();
                    }

                    @Override
                    public void onPlayPauseUpdated(ExoPlayer player) {
                        updatePlayPause(player);
                    }
                });

        // NEWTUBE(motion): swipe the card away sideways, hold to move to a corner, or pinch to resize.
        mSwipe = MiniCardSwipe.attach(mBar, new MiniCardSwipe.Callback() {
            @Override
            public boolean canSwipe() {
                return !mClosing && !mEntryAnimating && MiniPlayerBridge.isActive();
            }

            @Override
            public void onSwipedAway(float toTranslationX, long durationMs) {
                close(toTranslationX, durationMs);
            }
        });
        mStyleHelper.attachGestures(mSwipe, mFrame, mBar);
    }

    /**
     * NEWTUBE(motion): X - the sound stops at once and the card, frozen on its last frame, shrinks
     * and fades away instead of vanishing in one frame. The session closes once the card is gone
     * (see MobileBrowseActivity#closeMiniPlayer for why not first).
     */
    private boolean mClosing;
    private float mVolumeBeforeClose = 1f;

    private void close() {
        close(null, 0);
    }

    /** {@code flyToX}: swiped away - the card keeps going off that side instead of shrinking. */
    private void close(@androidx.annotation.Nullable Float flyToX, long flyMs) {
        if (mClosing) {
            return;
        }
        disarmAutoPip();
        mClosing = true;
        if (MiniPlayerBridge.isActive()) {
            mVolumeBeforeClose = MiniPlayerBridge.getVolume();
            MiniPlayerBridge.setVolume(0f); // released with the session right after
        }
        MiniPlayerBridge.setClosing(this::abortClose);
        MiniPlayerBridge.clearPendingCardFold(mCardFold);
        detachTexture();
        mStyleHelper.stopGestures();
        mBar.animate().cancel();
        android.view.ViewPropertyAnimator exit;
        if (flyToX != null) {
            exit = mBar.animate().translationX(flyToX).alpha(0f).setDuration(flyMs)
                    .setInterpolator(new android.view.animation.LinearInterpolator());
        } else {
            resetTransform();
            exit = mBar.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f)
                    .setDuration(Motion.EXIT_MS).setInterpolator(Motion.EMPHASIZED_ACCELERATE);
        }
        exit.withLayer().withEndAction(() -> {
                    if (mClosing) {
                        finishClose();
                    } else {
                        fold(); // aborted: the player took the session back; only the card goes
                    }
                }).start();
    }

    /** The end of close(); also run at once by anything that would re-show the card. */
    private void finishClose() {
        if (!mClosing) {
            return;
        }
        mClosing = false;
        MiniPlayerBridge.setClosing(null);
        fold();
        MiniPlayerBridge.close();
    }

    /** The session was handed a new video while the card left: it lives on; the card still goes. */
    private void abortClose() {
        if (!mClosing) {
            return;
        }
        mClosing = false;
        MiniPlayerBridge.setVolume(mVolumeBeforeClose);
    }

    /**
     * NEWTUBE(motion): the host is pausing. Give the texture back (the player may be taking it) but
     * keep a docked card up, frozen on its last frame, until the player covers it - see
     * MiniPlayerBridge.setPendingCardFold. Hiding it here was a blink before every expand.
     *
     * <p>When entering or already in host PiP, keep the live SurfaceTexture attached so the
     * floating PiP window on the home screen renders seamlessly without freezing or jumping.</p>
     */
    public void onHostPause() {
        mHostPaused = true;
        if (shouldKeepTextureOnHostPause(isInPipOrPending(), mAutoPipArmed)) {
            return;
        }
        finishClose();
        detachTexture();
        if (mBar.getVisibility() == View.VISIBLE && MiniPlayerBridge.isActive()) {
            MiniPlayerBridge.setPendingCardFold(mCardFold);
        } else {
            hide();
        }
    }

    /** The host is covered: a card still waiting to be folded can go now (unless floating in PiP). */
    public void onHostStop() {
        mHostPaused = true;
        mHostStopped = true;
        if (mPipEnterPending && !mInPip && !isInPipModeNow()) {
            // An accepted entry that never became PiP (the system dropped it): plain backgrounding.
            mPipEnterPending = false;
            exitPipVideoOnlyLayout();
        }
        if (isInPipOrPending()) {
            return;
        }
        boolean dismissed = mPipExitPending && !mHandedBack;
        mPipExitPending = false;
        hide();
        if (dismissed) {
            // The user closed the PiP window (X / drag to dismiss): stop the video for real
            // instead of leaving its audio playing with nothing on screen.
            MiniPlayerBridge.closeFromHostPipDismiss();
        }
        if (mRemoveTaskOnStop || mHandedBack) {
            mRemoveTaskOnStop = false;
            removeOwnTaskIfSeparate();
        }
    }

    /** Remove this host's task only when the player is NOT in it (see {@link #mRemoveTaskOnStop}). */
    private void removeOwnTaskIfSeparate() {
        if (mActivity.isFinishing() || mActivity.isDestroyed()
                || !MiniPlayerBridge.isPlayerInOtherTask(mActivity)) {
            return;
        }
        try {
            mActivity.finishAndRemoveTask();
        } catch (RuntimeException ignored) {
            // Already going away.
        }
    }

    /**
     * The player is resuming and re-claiming the session texture while this host still shows it
     * (in PiP, or with a PiP entry pending): a launcher or notification tap brought the player's
     * task to the front. Give the texture back first (a SurfaceTexture feeds one TextureView at
     * a time) and take this host's PiP window away, without closing the session.
     */
    void onPlayerReclaim() {
        if (!isInPipOrPending()) {
            return;
        }
        mHandedBack = true;
        detachTexture();
        if (MiniPlayerBridge.isPlayerInOtherTask(mActivity)) {
            removeOwnTaskIfSeparate();
        }
    }

    /** Show the live mini session. Optionally animate it down from the watch-page video box. */
    public void sync(boolean animateFromPlayer) {
        mHostPaused = false;
        mHostStopped = false;
        mPipExitPending = false; // resumed after leaving PiP: that was an expand, not a dismiss
        mHandedBack = false;
        finishClose(); // a card closing when this runs is closed, not brought back
        MiniPlayerBridge.clearPendingCardFold(mCardFold);
        ExoPlayer player = MiniPlayerBridge.getPlayer();
        if (player == null) {
            hide();
            return;
        }
        MiniPlayerBridge.registerHostController(this);
        if (isInPipOrPending()) {
            attachTexture();
            enterPipVideoOnlyLayout();
            updatePlayPause(player);
            updateHostPipParams();
            return;
        }
        mStyleHelper.stopGestures();
        mStyleHelper.applyStyle();
        mStyleHelper.updateMetadata(MiniPlayerBridge.getVideo());
        mBar.animate().cancel();
        mBar.setAlpha(1f);
        mBar.setScaleX(1f);
        mBar.setScaleY(1f);
        mBar.setTranslationX(0f); // a card swiped away (MiniCardSwipe)
        mBar.setTranslationY(0f);

        mEntryAnimating = animateFromPlayer;
        mTextureHasFrame = false;

        Bitmap entryStill = MiniPlayerBridge.takeMiniEntryStill();
        if (entryStill != null) {
            mFreeze.setImageBitmap(entryStill);
            mFreeze.setVisibility(View.VISIBLE);
        }

        MiniPlayerBridge.fitToVideo(mFrame); // NEWTUBE(issue #9): letterbox, never stretch
        attachTexture();
        mBar.setVisibility(View.VISIBLE);
        updatePlayPause(player);

        Utils.removeCallbacks(mTick);
        Utils.postDelayed(mTick, TICK_MS);

        if (mButtonsFadePending && !animateFromPlayer) {
            mButtonsFadePending = false;
            fadeInControls();
        }

        mBar.post(() -> {
            publishBounds();
            updateHostPipParams();
            if (animateFromPlayer && mBar.getVisibility() == View.VISIBLE && !isInPipOrPending()) {
                animateFromWatchPage();
            }
        });
    }

    /**
     * The translucent playback Activity is still on top when this runs. Make the endpoint card
     * visible now so this host can draw it underneath before Android reorders it to the front.
     * Mirrors Home's proven pre-render gate (see MobileBrowseActivity#prepareMiniPlayerForHandoff).
     */
    public boolean prepareForHandoff(Runnable onDrawn) {
        if (mActivity.isFinishing() || mActivity.isDestroyed()) {
            return false;
        }
        sync(false);
        if (mBar.getVisibility() != View.VISIBLE) {
            return false;
        }
        // NEWTUBE(motion): the landing video is a bare picture; the buttons fade in once this host
        // is in front (its onResume sync) rather than appearing with the card in one frame.
        setControlsAlpha(0f);
        mButtonsFadePending = true;

        // A pair of frame callbacks only proves that time passed; it does not prove this paused
        // window submitted a buffer. Gate the reorder on an actual draw containing the card, then
        // wait one compositor frame before removing the playback window above it. The fallback
        // avoids stranding the player at the endpoint if an OEM suppresses draws on paused windows.
        final ViewTreeObserver observer = mBar.getViewTreeObserver();
        class DrawGate implements ViewTreeObserver.OnDrawListener, Runnable {
            private boolean mDelivered;

            @Override
            public void onDraw() {
                mBar.post(this);
            }

            @Override
            public void run() {
                if (mDelivered) {
                    return;
                }
                mDelivered = true;
                if (observer.isAlive()) {
                    observer.removeOnDrawListener(this);
                }
                mBar.postOnAnimation(onDrawn);
            }
        }
        DrawGate gate = new DrawGate();
        observer.addOnDrawListener(gate);
        mBar.postDelayed(gate, 100);
        mBar.invalidate();
        return true;
    }

    /**
     * Freeze the last mini frame, release this screen's TextureView, and hide the card. The player
     * Activity can then reclaim the same session texture during Back/expand without a black beat.
     */
    public void hide() {
        mPipExitPending = false;
        mPipEnterPending = false;
        mAutoPipArmed = false;
        finishClose();
        disarmAutoPip();
        MiniPlayerBridge.clearHostController(this);
        MiniPlayerBridge.clearPendingCardFold(mCardFold);
        detachTexture();
        exitPipVideoOnlyLayout();
        fold();
    }

    /** Freeze the last frame and give the session texture back; the card itself stays as it is. */
    private void detachTexture() {
        Utils.removeCallbacks(mTick);
        mTextureHasFrame = false;
        publishBounds();

        if (mTexture != null && mTexture.getParent() != null) {
            if (mTexture.isAvailable() && MiniPlayerBridge.isActive()) {
                Bitmap still = mTexture.getBitmap();
                if (still != null) {
                    mFreeze.setImageBitmap(still);
                    mFreeze.setVisibility(View.VISIBLE);
                    MiniPlayerBridge.setHandoffStill(still);
                }
            }
            // No throwaway-texture swap here: TextureView#setSurfaceTexture releases the
            // texture the view currently holds, which would destroy the session texture
            // (see MobilePlaybackActivity#detachVideoTexture).
            mFrame.removeView(mTexture);
            mTexture = null;
        }
    }

    private void foldForPlayer(@androidx.annotation.Nullable Runnable onFolded) {
        fold();
        if (onFolded != null) {
            FrameGate.afterNextFrame(mBar.getRootView(), FOLD_WAIT_MS, onFolded);
        }
    }

    private void fold() {
        disarmAutoPip(); // no card on screen: nothing may auto-enter PiP from here
        mStyleHelper.stopGestures();
        mBar.animate().cancel();
        mEntryAnimating = false;
        mButtonsFadePending = false;
        resetTransform();
        mBar.setAlpha(1f);
        mBar.setVisibility(View.GONE);
        unwatchScreenOn();
        setKeepScreenOn(false); // no card, no video on this screen
    }

    private void fadeInControls() {
        mStyleHelper.fadeInControls(Motion.FADE_IN_MS);
    }

    private void attachTexture() {
        if (mTexture == null) {
            final TextureView texture = new TextureView(mActivity);
            texture.setOpaque(false); // NEWTUBE(texture-opaque): see MobilePlaybackActivity
            texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                /** #123: the session texture this view adopted; the playback activity owns it. */
                private SurfaceTexture mAdopted;

                @Override
                public void onSurfaceTextureAvailable(SurfaceTexture created, int width, int height) {
                    SurfaceTexture session = MiniPlayerBridge.getSessionTexture();
                    if (session != null && created != session) {
                        texture.setSurfaceTexture(session);
                        created.release();
                        mAdopted = session;
                    }
                }

                @Override
                public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
                }

                @Override
                public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                    // The playback Activity owns the session texture. Release only a temporary
                    // TextureView-created surface that was never replaced by that session.
                    // #123: also once the bridge has let go of the session (see MobileBrowseActivity).
                    return texture != mAdopted && texture != MiniPlayerBridge.getSessionTexture();
                }

                @Override
                public void onSurfaceTextureUpdated(SurfaceTexture texture) {
                    mTextureHasFrame = true;
                    hideFreezeWhenReady();
                }
            });
            mTexture = texture;
        }

        if (mTexture.getParent() == null) {
            mFrame.addView(mTexture, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    /** Start as the full-width 16:9 watch video, then land on the channel's floating card. */
    private void animateFromWatchPage() {
        int width = mBar.getWidth();
        int height = mBar.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        mStyleHelper.stopGestures();

        int[] cardLocation = new int[2];
        int[] contentLocation = new int[2];
        mBar.getLocationOnScreen(cardLocation);
        View content = mActivity.findViewById(android.R.id.content);
        content.getLocationOnScreen(contentLocation);

        float sourceWidth = mActivity.getResources().getDisplayMetrics().widthPixels;
        float sourceHeight = sourceWidth * 9f / 16f;

        mBar.setPivotX(0f);
        mBar.setPivotY(0f);
        mBar.setScaleX(sourceWidth / width);
        mBar.setScaleY(sourceHeight / height);
        mBar.setTranslationX(contentLocation[0] - cardLocation[0]);
        mBar.setTranslationY(contentLocation[1] - cardLocation[1]);

        setControlsAlpha(0f);
        mBar.animate()
                .scaleX(1f)
                .scaleY(1f)
                .translationX(0f)
                .translationY(0f)
                .setDuration(ENTRY_DURATION_MS)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    resetTransform();
                    mEntryAnimating = false;
                    hideFreezeWhenReady();
                    mStyleHelper.fadeInControls(90);
                    publishBounds();
                })
                .start();
    }

    private void hideFreezeWhenReady() {
        if (!mEntryAnimating && mTextureHasFrame && mFreeze.getVisibility() == View.VISIBLE) {
            mFreeze.setVisibility(View.GONE);
        }
    }

    private void resetTransform() {
        mBar.setPivotX(mBar.getWidth() / 2f);
        mBar.setPivotY(mBar.getHeight() / 2f);
        mBar.setScaleX(1f);
        mBar.setScaleY(1f);
        mBar.setTranslationX(0f);
        mBar.setTranslationY(0f);
        setControlsAlpha(1f);
    }

    private void setControlsAlpha(float alpha) {
        mStyleHelper.setControlsAlpha(alpha);
    }

    private void publishBounds() {
        if (isInPipOrPending() || mBar.getVisibility() != View.VISIBLE
                || mBar.getWidth() <= 0 || mBar.getHeight() <= 0) {
            return;
        }
        int[] location = new int[2];
        mBar.getLocationOnScreen(location);
        MiniPlayerBridge.setMiniBounds(new Rect(location[0], location[1],
                location[0] + mBar.getWidth(), location[1] + mBar.getHeight()));
        updateHostPipParams();
    }

    private void onTick() {
        if (mBar.getVisibility() != View.VISIBLE) {
            return;
        }
        ExoPlayer player = MiniPlayerBridge.getPlayer();
        if (player == null) {
            hide();
            return;
        }
        if (!isInPipOrPending()) {
            long duration = player.getDuration();
            if (duration > 0) {
                mProgress.setProgress((int) (player.getCurrentPosition() * 1000 / duration));
            }
            mStyleHelper.updateMetadata(MiniPlayerBridge.getVideo());
        }
        updatePlayPause(player);
        MiniPlayerBridge.fitToVideo(mFrame); // an autoplayed next video may have another shape
        updateHostPipParams();
        Utils.postDelayed(mTick, TICK_MS);
    }

    private void updatePlayPause(ExoPlayer player) {
        boolean playing = player.getPlayWhenReady()
                && player.getPlaybackState() != Player.STATE_ENDED
                && player.getPlaybackState() != Player.STATE_IDLE;
        mStyleHelper.updatePlayPauseIcons(playing);
        // SCREEN-ON (#50): the docked card is a visible video, so this host window holds the screen
        // while it plays (the stopped player Activity no longer does), and lets go when it pauses.
        watchScreenOn(player);
        setKeepScreenOn(isActivelyPlaying(player));
    }

    // ---------------------------------------------------------------------------------
    // Direct Host Picture-in-Picture (no racy relaunch of MobilePlaybackActivity)
    // ---------------------------------------------------------------------------------

    boolean ownsActivity(@Nullable Activity activity) {
        return activity != null && mActivity == activity;
    }

    public boolean isInPip() {
        return mInPip || mPipEnterPending || isInPipModeNow();
    }

    private boolean isInPipOrPending() {
        return mInPip || mPipEnterPending || isInPipModeNow();
    }

    private boolean isInPipModeNow() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && mActivity.isInPictureInPictureMode();
    }

    /** True when pausing should keep the live SurfaceTexture attached so auto-PiP snaps cleanly. */
    static boolean shouldKeepTextureOnHostPause(boolean inPipOrPending, boolean autoPipArmed) {
        return inPipOrPending || autoPipArmed;
    }

    /** True when PiP exit arrived after onStop (older shell dismiss path). */
    static boolean shouldDismissOnPipExit(boolean hostStopped) {
        return hostStopped;
    }

    /** Pure decision helper for arming Android 12+ standing auto-enter PiP on the host activity. */
    static boolean shouldAutoEnterHostPip(
            boolean sdkAtLeastS,
            boolean miniActive,
            boolean closing,
            boolean inPip,
            boolean pipEnterPending,
            boolean hostStopped,
            boolean barVisible,
            boolean pipSupported,
            boolean hostFinishing,
            boolean viewPending,
            boolean recentInternalLaunch,
            boolean playing,
            boolean autoPipMode) {
        return sdkAtLeastS
                && miniActive
                && !closing
                && !inPip
                && !pipEnterPending
                && !hostStopped
                && barVisible
                && pipSupported
                && !hostFinishing
                && !viewPending
                && !recentInternalLaunch
                && playing
                && autoPipMode;
    }

    /** Disarm Android 12+ auto-enter synchronously before opening another screen in-app. */
    void disarmAutoPip() {
        mAutoPipArmed = false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                || mActivity.isFinishing() || mActivity.isDestroyed()
                || isInPipOrPending()) {
            return;
        }
        try {
            mActivity.setPictureInPictureParams(buildHostPipParams(false));
        } catch (RuntimeException ignored) {
            // Device may refuse params during teardown or if PiP is disabled by policy.
        }
    }

    /** Push fresh aspect ratio, exact mini-card sourceRectHint, actions, title, and auto-enter flag. */
    void updateHostPipParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || mActivity.isFinishing() || mActivity.isDestroyed()
                || !Helpers.isPictureInPictureSupported(mActivity)) {
            mAutoPipArmed = false;
            return;
        }
        ExoPlayer player = MiniPlayerBridge.getPlayer();
        boolean autoEnter = shouldAutoEnterHostPip(
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                MiniPlayerBridge.isActive(),
                mClosing || MiniPlayerBridge.isClosing(),
                mInPip,
                mPipEnterPending,
                mHostStopped || mHostPaused,
                mBar.getVisibility() == View.VISIBLE,
                true,
                mActivity.isFinishing() || mActivity.isDestroyed(),
                ViewManager.instance(mActivity).isNewViewPending(),
                MobileActivity.wasInternalLaunchRecent(),
                MiniPlayerBridge.isPlayingForPip(player),
                MiniPlayerBridge.allowsAutoPipOnLeave());
        mAutoPipArmed = autoEnter;
        try {
            mActivity.setPictureInPictureParams(buildHostPipParams(autoEnter));
        } catch (RuntimeException ignored) {
            // Safe to ignore if the activity cannot update PiP params in this state.
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private PictureInPictureParams buildHostPipParams(boolean autoEnter) {
        PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder();
        android.util.Rational aspect = MiniPlayerBridge.getPipAspectRatio();
        builder.setAspectRatio(aspect);

        if (!isInPipOrPending() && !mPipLayoutApplied && mBar.getVisibility() == View.VISIBLE) {
            Rect frame = new Rect();
            if (mFrame.getGlobalVisibleRect(frame) && !frame.isEmpty()) {
                // The hint must have the PiP window's aspect ratio, or the system drops the crop
                // and scales the whole window instead (the "normal window shrinking" look).
                int[] hint = fitAspect(frame.left, frame.top, frame.right, frame.bottom,
                        aspect.floatValue());
                if (hint != null) {
                    builder.setSourceRectHint(new Rect(hint[0], hint[1], hint[2], hint[3]));
                }
            }
        }

        java.util.List<android.app.RemoteAction> actions = MiniPlayerBridge.getPipActions();
        if (!actions.isEmpty()) {
            builder.setActions(actions);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Video video = MiniPlayerBridge.getVideo();
            if (video != null) {
                if (video.getTitle() != null && !video.getTitle().isEmpty()) {
                    builder.setTitle(video.getTitle());
                }
                if (video.getAuthor() != null && !video.getAuthor().isEmpty()) {
                    builder.setSubtitle(video.getAuthor());
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter);
        }
        return builder.build();
    }

    /**
     * The largest rectangle of {@code aspect} (width / height) centered in the given bounds, as
     * {left, top, right, bottom}; null for empty bounds or a bad ratio. Pure, for tests.
     */
    @Nullable
    static int[] fitAspect(int left, int top, int right, int bottom, float aspect) {
        int width = right - left;
        int height = bottom - top;
        if (width <= 0 || height <= 0 || !(aspect > 0f) || Float.isInfinite(aspect)) {
            return null;
        }
        int fitWidth = width;
        int fitHeight = Math.round(width / aspect);
        if (fitHeight > height) {
            fitHeight = height;
            fitWidth = Math.round(height * aspect);
        }
        if (fitWidth <= 0 || fitHeight <= 0) {
            return null;
        }
        int l = left + (width - fitWidth) / 2;
        int t = top + (height - fitHeight) / 2;
        return new int[] {l, t, l + fitWidth, t + fitHeight};
    }

    /**
     * Android 8-11 / 3-button Home fallback: enter system PiP directly on this host activity
     * with zero activity relaunch; only the card's video stays visible, in place, for the shrink.
     */
    public boolean onHostUserLeaveHint() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || isInPipOrPending()
                || mBar.getVisibility() != View.VISIBLE) {
            return false;
        }
        ExoPlayer player = MiniPlayerBridge.getPlayer();
        boolean shouldEnter = MiniPlayerBridge.shouldEnterPipFromMiniOnLeave(
                true,
                MiniPlayerBridge.isActive(),
                mClosing || MiniPlayerBridge.isClosing(),
                Helpers.isPictureInPictureSupported(mActivity),
                mActivity.isFinishing() || mActivity.isDestroyed(),
                ViewManager.instance(mActivity).isNewViewPending(),
                MobileActivity.wasInternalLaunchRecent(),
                MiniPlayerBridge.isPlayingForPip(player),
                MiniPlayerBridge.allowsAutoPipOnLeave());
        if (!shouldEnter) {
            return false;
        }

        // Hint first, from the card exactly as it is on screen; then strip everything but the
        // card's video. The card itself does NOT move or grow: the shrink starts from it.
        PictureInPictureParams params = buildHostPipParams(false);
        applyPipEntryChrome();
        boolean entered = false;
        try {
            entered = mActivity.enterPictureInPictureMode(params);
        } catch (RuntimeException ignored) {
            entered = false;
        }
        if (entered) {
            mPipEnterPending = true;
            mAutoPipArmed = false;
            return true;
        }
        exitPipVideoOnlyLayout();
        return false;
    }

    /** Call from the host activity's {@code onPictureInPictureModeChanged}. */
    public void onHostPictureInPictureModeChanged(boolean isInPictureInPictureMode,
            @Nullable Configuration newConfig) {
        mInPip = isInPictureInPictureMode;
        mPipEnterPending = false;
        if (isInPictureInPictureMode) {
            mPipExitPending = false;
            mAutoPipArmed = false;
            if (mHandedBack) {
                return; // the player owns the video again; this window is going away
            }
            enterPipVideoOnlyLayout();
            updateHostPipParams();
        } else {
            exitPipVideoOnlyLayout();
            if (mHandedBack) {
                hide();
                return;
            }
            if (shouldDismissOnPipExit(mHostStopped)) {
                // Older PiP shells stop a dismissed window BEFORE this callback.
                hide();
                MiniPlayerBridge.closeFromHostPipDismiss();
            } else {
                sync(false);
                // An expand resumes this host next (sync clears this); a dismiss stops it.
                mPipExitPending = !isHostResumed();
            }
        }
    }

    private boolean isHostResumed() {
        return mActivity instanceof androidx.lifecycle.LifecycleOwner
                && ((androidx.lifecycle.LifecycleOwner) mActivity).getLifecycle().getCurrentState()
                        .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED);
    }

    /**
     * Entry step: only the card's live video stays visible, IN PLACE (no geometry change), so the
     * system's crop to the sourceRectHint shows exactly the video while it shrinks into PiP. Also
     * correct when the system ignores the hint: it then scales a black window holding just the
     * video card, never the app's feed or a full-window video.
     */
    private void applyPipEntryChrome() {
        if (mPipChromeApplied) {
            return;
        }
        ViewParent rawParent = mBar.getParent();
        if (!(rawParent instanceof ViewGroup)) {
            return;
        }
        ViewGroup parent = (ViewGroup) rawParent;
        mHiddenForPip.clear();
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child != mBar && child.getVisibility() == View.VISIBLE) {
                mHiddenForPip.add(child);
                child.setVisibility(View.GONE);
            }
        }
        mSavedParentBg = parent.getBackground();
        parent.setBackgroundColor(Color.BLACK);

        if (mBar instanceof MaterialCardView) {
            MaterialCardView card = (MaterialCardView) mBar;
            mSavedBarRadius = card.getRadius();
            mSavedBarElevation = card.getCardElevation();
            mSavedBarShape = true;
            card.setRadius(0f);
            card.setCardElevation(0f);
        }
        mBar.animate().cancel();
        mBar.setAlpha(1f);
        mBar.setVisibility(View.VISIBLE);
        mStyleHelper.setPipVideoOnly(true);
        attachTexture();
        if (mTexture != null) {
            mTexture.setVisibility(View.VISIBLE);
        }
        mPipChromeApplied = true;
    }

    /** In PiP: the window is now the small PiP window, so the card's video fills all of it. */
    private void enterPipVideoOnlyLayout() {
        if (mPipLayoutApplied) {
            attachTexture();
            return;
        }
        applyPipEntryChrome();
        if (!mPipChromeApplied) {
            return;
        }
        mSavedBarLp = mBar.getLayoutParams();
        ViewParent rawParent = mBar.getParent();
        ViewGroup parent = (ViewGroup) rawParent;
        ViewGroup.LayoutParams pipBarLp;
        if (parent instanceof ConstraintLayout) {
            ConstraintLayout.LayoutParams clp = new ConstraintLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            clp.startToStart = ConstraintLayout.LayoutParams.PARENT_ID;
            clp.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID;
            clp.topToTop = ConstraintLayout.LayoutParams.PARENT_ID;
            clp.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID;
            pipBarLp = clp;
        } else if (parent instanceof FrameLayout) {
            pipBarLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER);
        } else {
            pipBarLp = new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        mBar.animate().cancel();
        mBar.setAlpha(1f);
        mBar.setScaleX(1f);
        mBar.setScaleY(1f);
        mBar.setTranslationX(0f);
        mBar.setTranslationY(0f);
        mBar.setLayoutParams(pipBarLp);
        mBar.setVisibility(View.VISIBLE);

        View videoBox = mStyleHelper.getVideoBox();
        mSavedVideoBoxLp = videoBox.getLayoutParams();
        videoBox.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        mSavedFrameLp = mFrame.getLayoutParams();
        mFrame.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        mStyleHelper.setPipVideoOnly(true);
        MiniPlayerBridge.fitToVideo(mFrame);
        attachTexture();
        if (mTexture != null) {
            mTexture.setVisibility(View.VISIBLE);
        }
        mPipLayoutApplied = true;
    }

    private void exitPipVideoOnlyLayout() {
        if (!mPipLayoutApplied && !mPipChromeApplied) {
            return;
        }
        if (mSavedBarLp != null) {
            mBar.setLayoutParams(mSavedBarLp);
            mSavedBarLp = null;
        }
        if (mSavedVideoBoxLp != null) {
            mStyleHelper.getVideoBox().setLayoutParams(mSavedVideoBoxLp);
            mSavedVideoBoxLp = null;
        }
        if (mSavedFrameLp != null) {
            mFrame.setLayoutParams(mSavedFrameLp);
            mSavedFrameLp = null;
        }
        mPipLayoutApplied = false;

        ViewParent rawParent = mBar.getParent();
        if (rawParent instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) rawParent;
            parent.setBackground(mSavedParentBg);
        }
        mSavedParentBg = null;

        for (View child : mHiddenForPip) {
            child.setVisibility(View.VISIBLE);
        }
        mHiddenForPip.clear();

        if (mSavedBarShape && mBar instanceof MaterialCardView) {
            MaterialCardView card = (MaterialCardView) mBar;
            card.setRadius(mSavedBarRadius);
            card.setCardElevation(mSavedBarElevation);
        }
        mSavedBarShape = false;
        mStyleHelper.setPipVideoOnly(false);
        mPipChromeApplied = false;
    }

    private static boolean isActivelyPlaying(Player player) {
        return player.getPlayWhenReady()
                && (player.getPlaybackState() == Player.STATE_READY
                    || player.getPlaybackState() == Player.STATE_BUFFERING);
    }

    /** Listen while the card is up (see mScreenOnListener); fold() stops it. */
    private void watchScreenOn(Player player) {
        if (mScreenOnPlayer == player) {
            return;
        }
        unwatchScreenOn();
        player.addListener(mScreenOnListener);
        mScreenOnPlayer = player;
    }

    private void unwatchScreenOn() {
        if (mScreenOnPlayer != null) {
            mScreenOnPlayer.removeListener(mScreenOnListener);
            mScreenOnPlayer = null;
        }
    }

    private void setKeepScreenOn(boolean on) {
        android.view.Window window = mActivity.getWindow();
        if (window == null) {
            return;
        }
        if (on) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }
}
