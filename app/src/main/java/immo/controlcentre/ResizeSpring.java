package immo.controlcentre;

import android.util.Log;
import android.view.MotionEvent;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

final class ResizeSpring {
    interface Frame {
        void size(float width, float height);
    }

    static final class Api {
        private final Class<?> observer;
        private final Constructor<?> constructor, point;
        private final Field startX, startY, currentX, currentY, animX, animY, velocity;
        private final Method drag, dragTo, stableList, cancel;

        Api(ClassLoader loader) throws ReflectiveOperationException {
            String name = "com.coui.appcompat.animation.COUISpringDragHelper";
            Class<?> type = loader.loadClass(name);
            observer = loader.loadClass(name + "$SpringChangeObserver");
            constructor = type.getConstructor(observer, ArrayList.class, float.class, float.class,
                    float.class, float.class, float.class, float.class, float.class, float.class);
            point = loader.loadClass(name + "$Vec2").getConstructor(float.class, float.class);
            startX = type.getField("mStartX");
            startY = type.getField("mStartY");
            currentX = type.getField("mCurX");
            currentY = type.getField("mCurY");
            animX = type.getField("mAnimX");
            animY = type.getField("mAnimY");
            velocity = type.getField("mVelocityTracker");
            drag = type.getMethod("springDrag", MotionEvent.class);
            dragTo = type.getMethod("dragTo", float.class, float.class, boolean.class);
            stableList = type.getMethod("setStableList", ArrayList.class);
            cancel = animX.getType().getMethod("cancelComplete");
        }

        ResizeSpring begin(float width, float height, List<float[]> stops, float overtravel,
                           Frame frame, Runnable end,
                           MotionEvent event) {
            try {
                ResizeSpring spring = new ResizeSpring(this, width, height, stops, overtravel, frame, end);
                return spring.send(event) ? spring : null;
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w(ControlCentreModule.TAG, "Unable to start the ColorOS resize spring", error);
                return null;
            }
        }
    }

    private final Api api;
    private final Object engine;
    private boolean closed;

    private ResizeSpring(Api api, float width, float height, List<float[]> stops, float overtravel,
                         Frame frame, Runnable end) throws ReflectiveOperationException {
        this.api = api;
        Object listener = Proxy.newProxyInstance(api.observer.getClassLoader(), new Class<?>[]{api.observer},
                (proxy, method, args) -> switch (method.getName()) {
                    case "onSizeChange" -> {
                        if (!closed) frame.size((float) args[0], (float) args[1]);
                        yield null;
                    }
                    case "onStateChange" -> {
                        if (!closed && (int) args[0] == 0) end.run();
                        yield null;
                    }
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "ControlCentre resize spring listener";
                    default -> null;
                });
        ArrayList<Object> points = new ArrayList<>();
        for (float[] dimensions : stops) points.add(api.point.newInstance(dimensions[0], dimensions[1]));
        engine = api.constructor.newInstance(listener, points, .2f, .1f, .2f, .35f,
                overtravel, overtravel, 2000f, 8f);
        api.startX.setFloat(engine, width);
        api.startY.setFloat(engine, height);
        api.currentX.setFloat(engine, width);
        api.currentY.setFloat(engine, height);
    }

    boolean send(MotionEvent event) {
        try {
            api.drag.invoke(engine, event);
            return true;
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w(ControlCentreModule.TAG, "ColorOS resize spring stopped", error);
            close();
            return false;
        }
    }

    boolean follow(MotionEvent event, float offsetX, float offsetY) {
        try {
            if (api.velocity.get(engine) instanceof android.view.VelocityTracker tracker) {
                tracker.addMovement(event);
            }
            api.dragTo.invoke(engine, event.getRawX() + offsetX, event.getRawY() + offsetY, false);
            return true;
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w(ControlCentreModule.TAG, "Unable to update the ColorOS resize spring", error);
            close();
            return false;
        }
    }

    boolean settle(MotionEvent event, float width, float height) {
        try {
            ArrayList<Object> target = new ArrayList<>();
            target.add(api.point.newInstance(width, height));
            api.stableList.invoke(engine, target);
            return send(event);
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w(ControlCentreModule.TAG, "Unable to settle the resize spring", error);
            close();
            return false;
        }
    }

    void close() {
        if (closed) return;
        closed = true;
        try {
            api.cancel.invoke(api.animX.get(engine));
            api.cancel.invoke(api.animY.get(engine));
            if (api.velocity.get(engine) instanceof android.view.VelocityTracker tracker) {
                tracker.recycle();
                api.velocity.set(engine, null);
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w(ControlCentreModule.TAG, "Unable to stop the resize spring", error);
        }
    }
}
