package immo.controlcentre;

import android.view.View;
import io.github.libxposed.api.XposedInterface.HookHandle;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

final class PanelAnimation {
    record SwipeTargets(List<View> all, List<View> trailing) {}

    record RowPose(float alpha, float scale, float offset, float pivot) {
        static final RowPose REST = new RowPose(1, 1, 0, .5f);

        static RowPose read(View row) {
            if (row == null) return null;
            float pivot = row.getHeight() == 0 ? .5f : row.getPivotY() / row.getHeight();
            return new RowPose(row.getTransitionAlpha(), row.getScaleY(), row.getTranslationY(), pivot);
        }
    }

    final Method rowView, rowCount, animator, elementsChain, isIdle, isAnimating, fractionRunning;
    final Method swipeTargets, swipeAll, swipeLeading, swipeTrailing;
    final Constructor<?> swipeGroups;
    final Field personalDelegate, otherDelegate, springSystem;
    static final String SWIPE_OVERFLOW_TAG = "tag_should_handle_ignore_parent_bounds_scroll";

    PanelAnimation(ClassLoader loader, Class<?> controller, Class<?> personal, Class<?> other)
            throws ReflectiveOperationException {
        Class<?> proxy = loader.loadClass("com.oplus.systemui.plugins.qs.customize.view.animation.pull.PullAnimationProxy");
        personalDelegate = ControlCentreModule.field(personal, "$$delegate_0");
        otherDelegate = ControlCentreModule.field(other, "$$delegate_0");
        rowView = proxy.getMethod("getAnimatorView", int.class);
        rowCount = proxy.getMethod("getSubSize");
        animator = controller.getMethod("getQsPanelAnimatorManager");
        Class<?> animatorType = animator.getReturnType();
        elementsChain = animatorType.getDeclaredMethod("getQsElementsChain");
        elementsChain.setAccessible(true);
        isAnimating = animatorType.getMethod("isAnimating", View.class);
        fractionRunning = animatorType.getMethod("isFractionAnimationRunning");
        springSystem = ControlCentreModule.field(elementsChain.getReturnType(), "springSystem");
        isIdle = springSystem.getType().getMethod("getIsIdle");
        swipeTargets = controller.getDeclaredMethod("getExtraAnimationViews");
        Class<?> triple = swipeTargets.getReturnType();
        swipeGroups = triple.getConstructor(Object.class, Object.class, Object.class);
        swipeAll = triple.getMethod("getFirst");
        swipeLeading = triple.getMethod("getSecond");
        swipeTrailing = triple.getMethod("getThird");
    }

    HookHandle install(ControlCentreModule module, Function<Object, PanelSession> swipeLookup) {
        return module.hook(swipeTargets).intercept(chain -> {
            Object result = chain.proceed();
            PanelSession session = swipeLookup.apply(chain.getThisObject());
            if (result == null || session == null) return result;
            SwipeTargets tiles = session.horizontalTargets();
            if (tiles.all().isEmpty()) return result;
            return swipeGroups.newInstance(
                    withGridTargets((List<?>) swipeAll.invoke(result), session, tiles.all()),
                    withGridTargets((List<?>) swipeLeading.invoke(result), session, List.of()),
                    withGridTargets((List<?>) swipeTrailing.invoke(result), session, tiles.trailing()));
        });
    }

    private List<View> withGridTargets(List<?> stock, PanelSession session, List<View> replacement) {
        List<View> targets = new ArrayList<>();
        boolean inserted = false;
        for (Object candidate : stock) {
            if (!(candidate instanceof View view)) continue;
            if (session.isStockTile(view)) {
                if (!inserted) targets.addAll(replacement);
                inserted = true;
            } else {
                targets.add(view);
            }
        }
        if (!inserted) targets.addAll(0, replacement);
        return targets;
    }
}
