package club.heiqi.uilib.ui.scene.control;

import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.reactive.Signal;
import club.heiqi.uilib.ui.scene.geometry.SceneMesh;
import club.heiqi.uilib.ui.scene.geometry.ScenePath;
import club.heiqi.uilib.ui.scene.geometry.SceneStroke;
import club.heiqi.uilib.ui.scene.host.ScenePageContext;
import club.heiqi.uilib.ui.scene.input.SceneEditEvent;
import club.heiqi.uilib.ui.scene.input.ScenePointerEvent;
import club.heiqi.uilib.ui.scene.layout.*;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.paint.*;
import club.heiqi.uilib.ui.scene.semantics.SceneSemantics;
import club.heiqi.uilib.ui.scene.text.SceneTextMeasurer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 环和三角共用本次分配与唯一指针 owner；这里只布局自身内部图形。 */
final class SceneColorPlane implements SceneControl {
    private enum Part { HUE, TRIANGLE }

    private final ScenePageContext page;
    private final SceneColorEditState state;
    private final ReadableSignal<SceneTheme> theme;
    private final ReadableSignal<String> name, help;
    private final Runnable changed;
    private SceneColorEditState.Snapshot pickup;
    private final Signal<Part> part;
    private Geometry cached;
    private List<PaintCommand> prepared = Collections.emptyList();

    SceneColorPlane(ScenePageContext page, SceneColorEditState state, ReadableSignal<SceneTheme> theme,
            ReadableSignal<String> name, ReadableSignal<String> help, Runnable changed) {
        this.page = page;
        this.state = state;
        this.theme = theme;
        this.name = name;
        this.help = help;
        this.changed = changed;
        part = page.domain().signal(Part.TRIANGLE);
    }

    @Override public List<ReadableSignal<?>> measureDependencies(SceneNode node) {
        return Collections.singletonList(theme);
    }

    @Override public List<ReadableSignal<?>> paintDependencies(SceneNode node) {
        return Arrays.asList(theme, state.snapshot(), part);
    }

    @Override public MeasuredSize measure(SceneNode node, Constraints constraints, SceneTextMeasurer text) {
        int desired = Math.round(theme.get().textStyle.logicalEm * 19);
        int side = Math.min(desired, constraints.availableWidth);
        return new MeasuredSize(side, side);
    }

    @Override public ChildPlacements arrange(SceneNode node, LayoutBox allocated, SceneChildMeasurer children) {
        return new ChildPlacements(Collections.emptyList());
    }

    @Override public SceneSemantics semantics(SceneNode node) {
        return SceneSemantics.builder(SceneSemantics.Role.GROUP).name(name.get()).description(help.get())
                .value(SceneColorMath.hex(state.snapshot().get().rgb) + " · " + (part.get() == Part.HUE ? "H" : "S/V"))
                .actions(SceneSemantics.Action.FOCUS).build();
    }

    private Geometry geometry(SceneNode node, SceneGeometryView view) {
        LayoutBox box = view.get(node).box;
        double em = theme.get().textStyle.logicalEm;
        double scale = Math.max(.01, view.coordinateTransform().maximumScale());
        if (cached == null || !cached.matches(box, em, scale)) cached = new Geometry(box, em, scale);
        return cached;
    }

    @Override public Object pointerTarget(SceneNode node, SceneGeometryView view, int x, int y) {
        Geometry shape = geometry(node, view);
        double radius = Math.hypot(x - shape.cx, y - shape.cy);
        if (radius >= shape.inner && radius <= shape.outer) return Part.HUE;
        return shape.triangle.contains(x, y) ? Part.TRIANGLE : null;
    }

    @Override public boolean pointerTargetValid(SceneNode node, Object target) {
        return target == Part.HUE || target == Part.TRIANGLE;
    }

    @Override public boolean capturesPointer() { return true; }
    @Override public boolean cancelCaptureOnEscape(SceneNode node) { return pickup != null; }
    @Override public void captureLost(SceneNode node) { cancel(); }
    @Override public void inputFrameCancelled(SceneNode node) { cancel(); }
    @Override public void focusChanged(SceneNode node, boolean focused, boolean eligible) {
        if (!focused) cancel();
    }

    /** 会话结束只丢弃临时手势；迟到的捕获或失焦尾部不得恢复到下一次打开。 */
    void endSession() { pickup = null; }

    private void cancel() {
        SceneColorEditState.Snapshot original = pickup;
        pickup = null;
        if (original != null) {
            state.restore(original);
            changed.run();
        }
    }

    @Override public void pointer(SceneNode node, ScenePointerEvent event, SceneGeometryView view) {
        if (event.button != 0 && (event.kind == ScenePointerEvent.Kind.DOWN || event.kind == ScenePointerEvent.Kind.UP)) return;
        switch (event.kind) {
            case DOWN:
                Object target = pointerTarget(node, view, event.x, event.y);
                if (target == null) return;
                part.set((Part) target);
                pickup = state.snapshot().get();
                move(geometry(node, view), event.x, event.y);
                break;
            case MOVE:
                if (pickup != null) move(geometry(node, view), event.x, event.y);
                break;
            case UP:
                pickup = null;
                break;
            case CANCEL:
                cancel();
                break;
            default:
                break;
        }
    }

    @Override public void preparePointerRelease(SceneNode node, ScenePointerEvent event, SceneGeometryView view) {
        if (pickup != null) move(geometry(node, view), event.x, event.y);
    }

    private void move(Geometry shape, double x, double y) {
        SceneColorEditState.Snapshot current = state.snapshot().get();
        if (part.get() == Part.HUE) {
            // 环中心没有可辨角度；越界拖回中心时延续上一 hue。
            if (x == shape.cx && y == shape.cy) return;
            state.hsv(Math.toDegrees(Math.atan2(y - shape.cy, x - shape.cx)), current.saturation, current.value);
        } else {
            double[] weights = SceneColorMath.triangle(x, y, shape.vertices);
            double brightness = weights[0] + weights[1];
            double saturation = brightness == 0 ? current.saturation : weights[0] / brightness;
            state.hsv(current.hue, saturation, brightness);
        }
        changed.run();
    }

    @Override public boolean edit(SceneNode node, SceneEditEvent event, SceneGeometryView geometry) {
        if (event.command == null) return false;
        if (pickup != null) return event.command != SceneEditEvent.Command.TAB;
        SceneColorEditState.Snapshot value = state.snapshot().get();
        double h = value.hue, s = value.saturation, v = value.value;
        double step = event.shift ? .1 : .01;
        switch (event.command) {
            case ACTIVATE_ONLY:
            case SPACE:
                part.set(part.get() == Part.HUE ? Part.TRIANGLE : Part.HUE);
                return true;
            case LEFT:
                if (part.get() == Part.HUE) h -= step * 100;
                else s -= step;
                break;
            case RIGHT:
                if (part.get() == Part.HUE) h += step * 100;
                else s += step;
                break;
            case UP:
                if (part.get() == Part.HUE) h += step * 100;
                else v += step;
                break;
            case DOWN:
                if (part.get() == Part.HUE) h -= step * 100;
                else v -= step;
                break;
            case PAGE_UP:
                h += 10;
                break;
            case PAGE_DOWN:
                h -= 10;
                break;
            case HOME:
                if (part.get() == Part.HUE) h = 0;
                else s = 0;
                break;
            case END:
                if (part.get() == Part.HUE) h = 359;
                else s = 1;
                break;
            default: return false;
        }
        state.hsv(h, s, v);
        changed.run();
        return true;
    }

    @Override public void preparePaint(SceneNode node, SceneGeometryView view, SceneTextMeasurer text, long revision) {
        Geometry shape = geometry(node, view);
        LayoutBox clip = view.get(node).clip;
        SceneColorEditState.Snapshot color = state.snapshot().get();
        SceneAppearance.Palette palette = new SceneAppearance.Palette(theme.get());
        List<PaintCommand> commands = new ArrayList<>();
        commands.add(PaintCommand.coloredPath(shape.ring, clip, shape.ringColors));
        commands.add(PaintCommand.coloredPath(shape.triangle, clip,
                new int[] {0xff000000 | SceneColorMath.rgb(color.hue, 1, 1), 0xffffffff, 0xff000000}));
        double angle = Math.toRadians(color.hue);
        double middle = (shape.inner + shape.outer) / 2;
        marker(commands, shape.cx + Math.cos(angle) * middle, shape.cy + Math.sin(angle) * middle,
                shape.marker, clip, shape.error);
        double pure = color.saturation * color.value;
        double white = color.value - pure, black = 1 - color.value;
        double x = pure * shape.vertices[0] + white * shape.vertices[2] + black * shape.vertices[4];
        double y = pure * shape.vertices[1] + white * shape.vertices[3] + black * shape.vertices[5];
        marker(commands, x, y, shape.marker, clip, shape.error);
        if (page.runtime().focusRouter().focusVisible(node)) {
            ScenePath outline = part.get() == Part.HUE
                    ? ScenePath.ellipse(shape.cx, shape.cy, shape.outer + shape.marker, shape.outer + shape.marker)
                    : ScenePath.builder().moveTo(shape.vertices[0], shape.vertices[1])
                            .lineTo(shape.vertices[2], shape.vertices[3]).lineTo(shape.vertices[4], shape.vertices[5]).close().build();
            commands.add(PaintCommand.path(outline.strokeMesh(new SceneStroke(2), shape.error), clip, palette.primary));
        }
        prepared = commands;
    }

    private static void marker(List<PaintCommand> commands, double x, double y, double radius,
            LayoutBox clip, double error) {
        commands.add(PaintCommand.path(ScenePath.ellipse(x, y, radius + 1, radius + 1)
                .strokeMesh(new SceneStroke(2), error), clip, 0xff171717));
        commands.add(PaintCommand.path(ScenePath.ellipse(x, y, radius - 1, radius - 1)
                .strokeMesh(new SceneStroke(2), error), clip, 0xffffffff));
    }

    @Override public void paint(SceneNode node, SceneGeometryView geometry, PaintPlanBuilder target) {
        for (PaintCommand command : prepared) target.add(command);
    }

    /** 只保留当前尺寸/缩放的一份几何；hue 与文字变化不重新细分外环。 */
    private static final class Geometry {
        final LayoutBox box;
        final double em, scale, cx, cy, outer, inner, marker, error;
        final double[] vertices;
        final SceneMesh ring, triangle;
        final int[] ringColors;

        Geometry(LayoutBox box, double em, double scale) {
            this.box = box;
            this.em = em;
            this.scale = scale;
            cx = box.x + box.width / 2d;
            cy = box.y + box.height / 2d;
            marker = Math.max(2, Math.min(em * .3, Math.min(box.width, box.height) * .04));
            outer = Math.max(1, Math.min(box.width, box.height) / 2d - marker * 2);
            inner = Math.max(0, outer - Math.min(em * 1.25, outer * .22));
            double radius = Math.max(0, inner - marker * 2);
            double halfHeight = radius * Math.sqrt(3) / 2;
            vertices = new double[] {cx + radius, cy, cx - radius / 2, cy - halfHeight,
                    cx - radius / 2, cy + halfHeight};
            triangle = SceneMesh.triangles(vertices);
            error = ScenePath.curveTolerance(scale);
            int desired = (int) Math.min(2046, Math.max(72, Math.ceil(Math.PI * 2 * outer * scale / 3)));
            int steps = Math.min(2046, (desired + 5) / 6 * 6);
            double[] positions = new double[steps * 12];
            ringColors = new int[steps * 6];
            for (int i = 0; i < steps; i++) {
                double start = Math.PI * 2 * i / steps, end = Math.PI * 2 * (i + 1) / steps;
                double[] points = {cx + Math.cos(start) * outer, cy + Math.sin(start) * outer,
                        cx + Math.cos(end) * outer, cy + Math.sin(end) * outer,
                        cx + Math.cos(end) * inner, cy + Math.sin(end) * inner,
                        cx + Math.cos(start) * outer, cy + Math.sin(start) * outer,
                        cx + Math.cos(end) * inner, cy + Math.sin(end) * inner,
                        cx + Math.cos(start) * inner, cy + Math.sin(start) * inner};
                System.arraycopy(points, 0, positions, i * 12, 12);
                int a = 0xff000000 | SceneColorMath.rgb(360d * i / steps, 1, 1);
                int b = 0xff000000 | SceneColorMath.rgb(360d * (i + 1) / steps, 1, 1);
                int[] colors = {a, b, b, a, b, a};
                System.arraycopy(colors, 0, ringColors, i * 6, 6);
            }
            ring = SceneMesh.triangles(positions);
        }

        boolean matches(LayoutBox value, double currentEm, double currentScale) {
            return SceneGeometryView.sameBox(box, value) && em == currentEm && scale == currentScale;
        }
    }
}
