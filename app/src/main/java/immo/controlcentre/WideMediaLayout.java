package immo.controlcentre;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;

final class WideMediaLayout extends FrameLayout {
    static final class Api {
        private final Constructor<?> constructor;
        private final Field left, top;

        Api(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> type = loader.loadClass("androidx.constraintlayout.widget.ConstraintLayout$LayoutParams");
            constructor = type.getConstructor(int.class, int.class);
            left = type.getField("leftToLeft");
            top = type.getField("topToTop");
        }

        void place(View child, int x, int y, int width, int height) throws ReflectiveOperationException {
            ViewGroup.MarginLayoutParams params =
                    (ViewGroup.MarginLayoutParams) constructor.newInstance(width, height);
            left.setInt(params, 0);
            top.setInt(params, 0);
            params.leftMargin = x;
            params.topMargin = y;
            child.setLayoutParams(params);
        }
    }

    final View player;
    private final Api api;
    private final boolean tall;
    private final View cover, output, title, artist, idle, loading;
    private final View[] controls;
    private int lastWidth, lastHeight;

    WideMediaLayout(Context context, Api api, View player, boolean tall) {
        super(context);
        this.api = api;
        this.player = player;
        this.tall = tall;
        cover = find("oplus_media_cover_image");
        output = find("oplus_media_output_switch_btn");
        title = find("oplus_media_panel_title");
        artist = find("oplus_media_panel_text");
        idle = find("oplus_media_panel_defaulttip");
        loading = find("oplus_dot_animation");
        controls = new View[]{find("oplus_media_panel_action_pre"),
                find("oplus_media_panel_action_play_or_pause"), find("oplus_media_panel_action_next")};
        addView(player, new LayoutParams(-1, -1));
    }

    private View find(String name) {
        int id = player.getResources().getIdentifier(name, "id", "com.android.systemui");
        return player.requireViewById(id);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        if (width > 0 && height > 0 && (width != lastWidth || height != lastHeight)) {
            lastWidth = width;
            lastHeight = height;
            try {
                arrange(width, height);
            } catch (ReflectiveOperationException error) {
                android.util.Log.w(ControlCentreModule.TAG, "Unable to place wide media controls", error);
            }
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private void arrange(int width, int height) throws ReflectiveOperationException {
        int edge = Math.min(dp(14), width / 24);
        int coverSize = Math.min(dp(tall ? 54 : 42), Math.min(height - 2 * edge, width / 5));
        int outputSize = Math.min(dp(28), width / 10);
        int textLine = dp(19);
        int titleLeft = tall ? edge : edge * 2 + coverSize;
        int right = width - edge - outputSize;
        int textWidth = tall ? width / 2 + dp(20) : (right - titleLeft) * 44 / 100;
        int trackLeft = tall ? 0 : titleLeft + textWidth + dp(4);
        int trackRight = tall ? width : right - dp(4);
        int trackWidth = Math.max(3, trackRight - trackLeft);
        int buttonSize = Math.min(dp(34), trackWidth / 3);
        int spacing = Math.min(dp(tall ? 45 : 37), (trackWidth - buttonSize) / 2);
        int controlsLeft = (trackLeft + trackRight - buttonSize) / 2 - spacing;
        int controlsTop = tall ? Math.max(0, height - edge - buttonSize)
                : Math.max(0, (height - buttonSize) / 2);
        int titleTop = tall ? edge + coverSize + dp(7)
                : Math.max(0, height / 2 - textLine);

        api.place(cover, edge, tall ? edge : (height - coverSize) / 2, coverSize, coverSize);
        api.place(title, titleLeft, titleTop, Math.max(1, textWidth), textLine);
        api.place(artist, titleLeft, titleTop + textLine, Math.max(1, textWidth), textLine);
        api.place(idle, titleLeft, tall ? titleTop : (height - textLine) / 2,
                Math.max(1, textWidth), textLine);
        api.place(output, right, tall ? edge : (height - outputSize) / 2,
                outputSize, outputSize);
        for (int i = 0; i < controls.length; i++) {
            api.place(controls[i], controlsLeft + i * spacing, controlsTop, buttonSize, buttonSize);
        }
        api.place(loading, controlsLeft + spacing, controlsTop, buttonSize, buttonSize);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
