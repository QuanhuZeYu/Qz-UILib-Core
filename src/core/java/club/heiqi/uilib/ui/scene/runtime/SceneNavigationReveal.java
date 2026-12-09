package club.heiqi.uilib.ui.scene.runtime;

import club.heiqi.uilib.ui.scene.geometry.SceneClipRegion;
import club.heiqi.uilib.ui.scene.geometry.SceneMesh;
import club.heiqi.uilib.ui.scene.geometry.SceneTransform;
import club.heiqi.uilib.ui.scene.layout.LayoutBox;
import club.heiqi.uilib.ui.scene.layout.SceneGeometry;
import club.heiqi.uilib.ui.scene.layout.SceneGeometryView;
import club.heiqi.uilib.ui.scene.node.SceneNode;

import java.util.Objects;
import java.util.function.Supplier;

/** 消费一次主动显露意图，沿所属层边界由内到外移动唯一滚动位置。 核心规格第 6.2 节：普通重排不追焦；内层移动后先重排，外层再消费新几何。 */
final class SceneNavigationReveal {
    /** 内容平移与滚动偏移方向相反；严格开区间排除仅边缘相切的情况。 */
    private static final class ScrollInterval {
        private final long minimum;
        private final long maximum;
        private double lower;
        private double upper;

        ScrollInterval(long minimum, long maximum) {
            this.minimum = minimum;
            this.maximum = maximum;
        }

        boolean intersectTriangles(
                SceneMesh subject, int subjectFirst, SceneMesh mask, int maskFirst, boolean row) {
            lower = -maximum;
            upper = -minimum;
            return intersectEdges(
                            subject, subjectFirst, subject, subjectFirst, mask, maskFirst, row)
                    && intersectEdges(mask, maskFirst, subject, subjectFirst, mask, maskFirst, row);
        }

        private boolean intersectEdges(
                SceneMesh edges,
                int first,
                SceneMesh subject,
                int subjectFirst,
                SceneMesh mask,
                int maskFirst,
                boolean row) {
            for (int edge = 0; edge < 3; edge++) {
                int a = first + edge;
                int b = first + (edge + 1) % 3;
                double nx = edges.y(a) - edges.y(b);
                double ny = edges.x(b) - edges.x(a);
                if (!intersectAxis(subject, subjectFirst, mask, maskFirst, nx, ny, row ? nx : ny)) {
                    return false;
                }
            }
            return true;
        }

        private boolean intersectAxis(
                SceneMesh subject,
                int subjectFirst,
                SceneMesh mask,
                int maskFirst,
                double nx,
                double ny,
                double velocity) {
            double subjectMinimum = Double.POSITIVE_INFINITY;
            double subjectMaximum = Double.NEGATIVE_INFINITY;
            double maskMinimum = Double.POSITIVE_INFINITY;
            double maskMaximum = Double.NEGATIVE_INFINITY;
            for (int vertex = 0; vertex < 3; vertex++) {
                double subjectProjection =
                        nx * subject.x(subjectFirst + vertex)
                                + ny * subject.y(subjectFirst + vertex);
                double maskProjection =
                        nx * mask.x(maskFirst + vertex) + ny * mask.y(maskFirst + vertex);
                subjectMinimum = Math.min(subjectMinimum, subjectProjection);
                subjectMaximum = Math.max(subjectMaximum, subjectProjection);
                maskMinimum = Math.min(maskMinimum, maskProjection);
                maskMaximum = Math.max(maskMaximum, maskProjection);
            }
            if (velocity == 0) {
                return subjectMaximum > maskMinimum && maskMaximum > subjectMinimum;
            }
            double start = (maskMinimum - subjectMaximum) / velocity;
            double end = (maskMaximum - subjectMinimum) / velocity;
            lower = Math.max(lower, Math.min(start, end));
            upper = Math.min(upper, Math.max(start, end));
            return lower < upper;
        }

        long nearest(long preferred) {
            long first = Math.max(minimum, (long) Math.floor(integerBoundary(-upper)) + 1);
            long last = Math.min(maximum, (long) Math.ceil(integerBoundary(-lower)) - 1);
            if (first > last) {
                return Long.MAX_VALUE;
            }
            return Math.max(first, Math.min(last, preferred));
        }
    }

    private final SceneRuntime runtime;
    private MountHandle pending;

    SceneNavigationReveal(SceneRuntime runtime) {
        this.runtime = runtime;
    }

    void request(MountHandle target) {
        pending = target;
    }

    void clear() {
        pending = null;
    }

    SceneGeometry reveal(SceneGeometry geometry, Supplier<SceneGeometry> relayout) {
        MountHandle focused = runtime.focusRouter().takeReveal();
        MountHandle target = focused == null ? pending : focused;
        pending = null;
        if (!active(target)) {
            return geometry;
        }
        if (prepareTarget(target.node(), geometry)) {
            geometry = Objects.requireNonNull(relayout.get(), "geometry");
        }
        SceneNode boundary = geometry.layerBoundary(target.node());
        for (SceneNode ancestor = parentWithin(target.node(), boundary);
                ancestor != null;
                ancestor = parentWithin(ancestor, boundary)) {
            if (focused != null ? !runtime.focusRouter().owns(target) : !active(target)) {
                break;
            }
            if (ancestor.scrollable() && revealIn(ancestor, target.node(), geometry)) {
                geometry = Objects.requireNonNull(relayout.get(), "geometry");
            }
        }
        return geometry;
    }

    private boolean active(MountHandle target) {
        return target != null && target.active() && runtime.interactive(target.node());
    }

    private boolean prepareTarget(SceneNode node, SceneGeometry geometry) {
        if (node.control() == null
                || !node.control().prepareNavigation(node, geometry.asControl(node))) {
            return false;
        }
        runtime.invalidateGeometry();
        return true;
    }

    private static SceneNode parentWithin(SceneNode node, SceneNode boundary) {
        return node == boundary ? null : node.parent();
    }

    private boolean revealIn(SceneNode ancestor, SceneNode target, SceneGeometry geometry) {
        SceneGeometryView local = geometry.asControl(ancestor);
        SceneGeometryView.Entry entry = local.get(ancestor);
        SceneGeometry.RevealRegion reveal =
                runtime.domain()
                        .readOnly(() -> SceneGeometry.revealTarget(target, ancestor, local));
        LayoutBox region = reveal == null ? null : reveal.box;
        if (entry == null || empty(region)) {
            return false;
        }
        LayoutBox window = SceneGeometry.revealWindow(ancestor, local);
        if (window.width == 0 || window.height == 0) {
            return false;
        }
        boolean row = ancestor.axis() == SceneNode.Axis.ROW;
        long delta =
                SceneGeometry.revealDelta(
                        row ? region.x : region.y,
                        row ? region.width : region.height,
                        row ? window.x : window.y,
                        row ? window.width : window.height);
        delta = shapeVisibleDelta(entry, reveal.subject, window, delta, row);
        return runtime.revealScrollPosition(ancestor, entry, delta);
    }

    /** 用实际三角形与视口的平移相交区间求最近合法整数偏移。 */
    private static long shapeVisibleDelta(
            SceneGeometryView.Entry entry,
            SceneMesh subject,
            LayoutBox window,
            long preferred,
            boolean row) {
        SceneTransform inverse = entry.inverse;
        if (inverse == null) {
            return 0;
        }
        SceneClipRegion mask =
                entry.ownWorldClip
                        .transformed(inverse)
                        .intersect(SceneClipRegion.rectangle(window));
        if (mask.rectangular() || mask.unbounded() || mask.empty()) {
            return preferred;
        }
        SceneMesh shape = mask.mesh();
        long minimum = -entry.scrollOffset;
        long maximum = (long) entry.scrollMaximum - entry.scrollOffset;
        preferred = Math.max(minimum, Math.min(maximum, preferred));
        SceneTransform translation =
                SceneTransform.translation(row ? -preferred : 0, row ? 0 : -preferred);
        if (mask.intersects(subject.transformed(translation))) {
            return preferred;
        }
        ScrollInterval interval = new ScrollInterval(minimum, maximum);
        long best = Long.MAX_VALUE;
        for (int subjectFirst = 0; subjectFirst < subject.vertexCount(); subjectFirst += 3) {
            for (int maskFirst = 0; maskFirst < shape.vertexCount(); maskFirst += 3) {
                if (!interval.intersectTriangles(subject, subjectFirst, shape, maskFirst, row)) {
                    continue;
                }
                long candidate = interval.nearest(preferred);
                if (candidate != Long.MAX_VALUE
                        && (best == Long.MAX_VALUE
                                || Math.abs(candidate - preferred) < Math.abs(best - preferred))) {
                    best = candidate;
                }
            }
        }
        return best == Long.MAX_VALUE ? preferred : best;
    }

    /** 逆换基与 SAT 投影的几个 ULP 尾差不能把整数相切端点纳入严格开区间。 */
    private static double integerBoundary(double value) {
        double integer = Math.rint(value);
        return Math.abs(value - integer) <= Math.ulp(Math.max(1, Math.abs(value))) * 4
                ? integer
                : value;
    }

    private static boolean empty(LayoutBox box) {
        return box == null || box.width == 0 || box.height == 0;
    }
}
