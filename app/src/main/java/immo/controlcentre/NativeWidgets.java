package immo.controlcentre;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.util.Log;
import io.github.libxposed.api.XposedInterface.HookHandle;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

final class NativeWidgets {
    static final class Api {
        private final Constructor<?> brightness, volume, mediaSize;
        private final Method created, deformation, inner, setListening;
        private final Method bindMedia, createMedia, recycleMedia;
        private final Method setSliderRadius, sliderIcon;
        private final Method normalMediaLayout, mediaArtworkLighting;
        private final WideMediaLayout.Api wideMedia;
        private final Map<View, Boolean> widePlayers = new WeakHashMap<>();
        private final Map<View, Float> sliderWidths = new WeakHashMap<>();

        Api(ClassLoader loader, Class<?> model, Class<?> stub) throws ReflectiveOperationException {
            String holder = "com.oplus.systemui.plugins.qs.customize.view.viewholder.";
            Class<?> base = loader.loadClass(holder + "BaseEditableViewHolder");
            brightness = loader.loadClass(holder + "EditableBrightnessViewHolder")
                    .getConstructor(Context.class, ViewGroup.class, model);
            volume = loader.loadClass(holder + "EditableVolumeViewHolder")
                    .getConstructor(Context.class, ViewGroup.class, model);
            created = base.getMethod("onViewCreated");
            deformation = base.getMethod("getDeformationContainer");
            inner = deformation.getReturnType().getMethod("getCurrInnerView");
            setListening = base.getMethod("setListening", boolean.class);
            bindMedia = stub.getMethod("bindQSElement", String.class, Context.class);
            Class<?> span = loader.loadClass("com.android.systemui.plugins.qs.SpanSizeInPlugin");
            mediaSize = span.getConstructor(int.class, int.class);
            createMedia = bindMedia.getReturnType().getMethod("createView", span, boolean.class, boolean.class);
            recycleMedia = bindMedia.getReturnType().getMethod("recycle", span, View.class);
            Class<?> slider = loader.loadClass("com.oplus.systemui.qs.base.seek.OplusQsBaseToggleSliderLayout");
            setSliderRadius = slider.getMethod("setCornerRadius", float.class);
            sliderIcon = slider.getMethod("getToggleView");
            Class<?> normalMedia = loader.loadClass("com.oplus.systemui.qs.media.OplusQsNormalMediaPanelView");
            normalMediaLayout = normalMedia.getDeclaredMethod("updateCapsuleLayout");
            mediaArtworkLighting = normalMedia.getSuperclass().getDeclaredMethod("updateMultiLightForCurrentTrack",
                    loader.loadClass("com.android.systemui.media.controls.shared.model.MediaData"));
            wideMedia = new WideMediaLayout.Api(loader);
        }

        void install(ControlCentreModule module, List<HookHandle> hooks) {
            hooks.add(module.hook(setSliderRadius).intercept(chain -> {
                Float widthProgress = sliderWidths.get(chain.getThisObject());
                if (widthProgress == null || widthProgress == 0) return chain.proceed();
                float stockRadius = (float) chain.getArg(0);
                return chain.proceed(new Object[]{stockRadius * (1f - .21f * widthProgress)});
            }));
            hooks.add(module.hook(normalMediaLayout).intercept(chain ->
                    widePlayers.containsKey(chain.getThisObject()) ? null : chain.proceed()));
            hooks.add(module.hook(mediaArtworkLighting).intercept(chain ->
                    Boolean.FALSE.equals(widePlayers.get(chain.getThisObject())) ? null : chain.proceed()));
        }
    }

    static final class Slider implements TileSource {
        private final Api api;
        private final Context context;
        private final Object model;
        private final boolean brightness;
        private Object holder;
        private boolean listening;

        Slider(Api api, Context context, Object model, boolean brightness) {
            this.api = api;
            this.context = context;
            this.model = model;
            this.brightness = brightness;
        }

        @Override public String id() {
            return SystemControls.SLIDER_SPEC + (brightness ? "/brightness" : "/volume");
        }
        @Override public TileLayout.Span defaultSize() { return TileLayout.Span.TALL; }
        @Override public TileLayout.Span allowedSize(TileLayout.Span proposed) {
            return new TileLayout.Span(Math.min(2, proposed.columns()), 2);
        }
        @Override public List<TileLayout.Span> resizeSizes() {
            return List.of(TileLayout.Span.TALL, TileLayout.Span.LARGE);
        }
        @Override public boolean removable() { return false; }
        @Override public boolean nativeTouch(TileLayout.Span span) { return true; }
        @Override public boolean reuseViewOnResize() { return true; }

        @Override public View resizeContent(View view) {
            try {
                return (View) api.sliderIcon.invoke(view);
            } catch (ReflectiveOperationException | IllegalArgumentException error) {
                return null;
            }
        }

        @Override public void updateShape(View view, float widthProgress) {
            api.sliderWidths.put(view, widthProgress);
        }

        @Override public View createView(TileLayout.Span span) {
            try {
                Constructor<?> constructor = brightness ? api.brightness : api.volume;
                holder = constructor.newInstance(context, new FrameLayout(context), model);
                api.created.invoke(holder);
                Object frame = api.deformation.invoke(holder);
                View view = (View) api.inner.invoke(frame);
                if (view == null) return null;
                if (view.getParent() instanceof ViewGroup parent) parent.removeView(view);
                updateListening();
                return view;
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w(ControlCentreModule.TAG, "Unable to initialize the native slider", error);
                return null;
            }
        }

        @Override public void start(Consumer<State> observer) {
            listening = true;
            String label = brightness ? NativeTile.localized(context, "Brightness", "Яркость")
                    : NativeTile.localized(context, "Volume", "Громкость");
            observer.accept(new State(label, "", null, brightness ? "☀︎" : "◖))",
                    0xff434b55, 1, false, false));
            updateListening();
        }

        @Override public void stop() {
            listening = false;
            updateListening();
        }

        @Override public void releaseView(View view) {
            stop();
            holder = null;
            api.sliderWidths.remove(view);
        }

        private void updateListening() {
            if (holder == null) return;
            try {
                api.setListening.invoke(holder, listening);
            } catch (ReflectiveOperationException error) {
                Log.w(ControlCentreModule.TAG, "Unable to change native slider listening", error);
            }
        }
    }

    static final class Media extends SystemControls.Media {
        private final Api api;
        private final NativeTile.Api templates;
        private final Object stub;
        private final Context context;
        private record Player(Object element, Object size, View view) {}
        private final Map<View, Player> players = new IdentityHashMap<>();

        Media(Api api, NativeTile.Api templates, Object stub, Context context) {
            super(context);
            this.api = api;
            this.templates = templates;
            this.stub = stub;
            this.context = context;
        }

        @Override public boolean nativeTouch(TileLayout.Span span) {
            return span.equals(TileLayout.Span.LARGE) || span.columns() == TileLayout.COLUMNS;
        }

        @Override public View createView(TileLayout.Span span) {
            try {
                if (!nativeTouch(span)) return templates.createTemplate(context, span);
                boolean wide = span.columns() == TileLayout.COLUMNS;
                Object media = api.bindMedia.invoke(stub, "media", context);
                Object size = api.mediaSize.newInstance(wide ? 4 : 1, wide ? 1 : 2);
                View nativeView = (View) api.createMedia.invoke(media, size, true, true);
                if (nativeView == null || nativeView.getParent() != null) return null;
                View view = wide ? new WideMediaLayout(context, api.wideMedia, nativeView, span.rows() == 2)
                        : nativeView;
                if (wide) api.widePlayers.put(nativeView, span.rows() == 2);
                players.put(view, new Player(media, size, nativeView));
                return view;
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w(ControlCentreModule.TAG, "Unable to initialize the native media panel", error);
                return null;
            }
        }

        @Override public void releaseView(View view) {
            try {
                Player player = players.remove(view);
                if (player != null) {
                    api.widePlayers.remove(player.view());
                    api.recycleMedia.invoke(player.element(), player.size(), player.view());
                } else {
                    templates.onRecycle.invoke(view);
                }
            } catch (ReflectiveOperationException error) {
                Log.w(ControlCentreModule.TAG, "Unable to release the native media panel", error);
            }
        }
    }
}
