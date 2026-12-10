package immo.controlcentre;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;

/**
 * The page rail's media panel: the expanded player, centred in the panel at the height {@code playerHeight}
 * gives (the panel's height). If the expanded player is unavailable it hosts a stock large media player.
 */
final class RailMediaPanel extends FrameLayout {
    private final View player;
    private final Runnable release;
    private final IntUnaryOperator playerHeight;

    RailMediaPanel(Context context, NativeWidgets.StandalonePlayer player, IntSupplier playerHeight) {
        this(context, player.view, player::release, width -> playerHeight.getAsInt());
    }

    RailMediaPanel(Context context, RailExpandedPlayer player, IntSupplier playerHeight) {
        this(context, player, player::release,
                width -> Math.min(playerHeight.getAsInt(), player.preferredHeight(width)));
    }

    RailMediaPanel(Context context, StockExpandedPlayer player, IntSupplier playerHeight) {
        this(context, player, player::release,
                width -> Math.min(playerHeight.getAsInt(), player.preferredHeight(width)));
    }

    private RailMediaPanel(Context context, View player, Runnable release, IntUnaryOperator playerHeight) {
        super(context);
        this.player = player;
        this.release = release;
        this.playerHeight = playerHeight;
        setClipChildren(false);
        setClipToPadding(false);
        addView(player, new LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));
    }

    private boolean touchable;
    private boolean transitionLayer;
    private final Map<View, Float> overlayAlphas = new IdentityHashMap<>();

    /**
     * Only the panel on screen takes touches. Rail panels sit above the main grid in the pager, so a hidden
     * one must not swallow touches meant for the main grid's tiles.
     */
    void setTouchable(boolean touchable) {
        this.touchable = touchable;
        if (player instanceof StockExpandedPlayer stock) stock.setSelectedPanel(touchable);
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        if (!touchable) return false;
        if (outputShowing() && getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        return super.dispatchTouchEvent(event);
    }

    boolean outputShowing() {
        return player instanceof StockExpandedPlayer stock && stock.outputShowing();
    }

    void setOutputShownListener(java.util.function.Consumer<Boolean> listener) {
        if (player instanceof StockExpandedPlayer stock) stock.setOutputShownListener(listener);
    }

    View player() { return player; }

    void prepareForDisplay() {
        if (player instanceof StockExpandedPlayer stock) stock.prepareForDisplay();
    }

    boolean usesStockCard() { return player instanceof StockExpandedPlayer; }

    void setTransitionLayer(boolean active) {
        if (transitionLayer == active) return;
        transitionLayer = active;
        if (active) {
            hideProgressiveBlur(player);
        } else {
            overlayAlphas.forEach(View::setAlpha);
            overlayAlphas.clear();
        }
    }

    private void hideProgressiveBlur(View view) {
        if (view.getClass().getName().endsWith("ProgressiveBlurOverlay")) {
            // The overlay samples an empty render layer during the transition.
            overlayAlphas.put(view, view.getAlpha());
            view.setAlpha(0f);
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) hideProgressiveBlur(group.getChildAt(i));
        }
    }

    @Override public boolean hasOverlappingRendering() {
        // Keep the native card on the window canvas so its backdrop has the correct source.
        return !usesStockCard();
    }

    /** Bounds of the player in panel coordinates, for centring the small panel on it. */
    boolean contentBounds(android.graphics.RectF out) {
        if (player.getWidth() == 0 || player.getHeight() == 0) return false;
        out.set(player.getLeft(), player.getTop(), player.getRight(), player.getBottom());
        return true;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int height = Math.min(MeasureSpec.getSize(heightSpec), Math.max(0, playerHeight.applyAsInt(MeasureSpec.getSize(widthSpec))));
        LayoutParams params = (LayoutParams) player.getLayoutParams();
        if (height > 0 && params.height != height) params.height = height;
        super.onMeasure(widthSpec, heightSpec);
    }

    void release() {
        setTransitionLayer(false);
        removeView(player);
        release.run();
    }
}
