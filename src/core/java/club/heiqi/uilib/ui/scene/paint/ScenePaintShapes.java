package club.heiqi.uilib.ui.scene.paint;

import club.heiqi.uilib.ui.scene.layout.LayoutBox;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** 圆角装饰按实际覆盖面积生成普通 RECT，布局与指针几何不变。 */
public final class ScenePaintShapes {
    // 每行只存圆弧穿过的像素。常用半径共享掩码，缓存不持有节点、色值或主题。
    private static final AtomicReferenceArray<CornerRow[]> CORNERS = new AtomicReferenceArray<>(65);

    private ScenePaintShapes() {}

    public static void rounded(PaintPlanBuilder paint, LayoutBox box, LayoutBox clip, int color, int requested) {
        roundedFrame(paint, box, clip, color, 0, requested);
    }

    public static void roundedOutline(PaintPlanBuilder paint, LayoutBox box, LayoutBox clip, int color, int requested) {
        roundedFrame(paint, box, clip, 0, color, requested);
    }

    /** 在填充上叠加一像素内描边。内区和边环分开计权，交界像素只提交一次。 */
    public static void roundedFrame(PaintPlanBuilder paint, LayoutBox box, LayoutBox clip,
            int fill, int edge, int requested) {
        if (box.width <= 0 || box.height <= 0 || ((fill | edge) >>> 24) == 0) return;
        if (clip != null) {
            LayoutBox visible = box.intersect(clip);
            if (visible.width == 0 || visible.height == 0) return;
        }
        int radius = Math.max(0, Math.min(requested, Math.min(box.width, box.height) / 2));
        boolean framed = (edge >>> 24) != 0;
        int border = framed ? blend(fill, edge, 1, 0) : fill;
        int inset = framed ? Math.max(1, radius) : radius;
        int middle = box.height - inset * 2;
        if (framed) {
            rect(paint, clip, fill, box.x + 1, box.y + inset, box.width - 2, middle);
            rect(paint, clip, border, box.x, box.y + inset, 1, middle);
            if (box.width > 1) rect(paint, clip, border, box.x + box.width - 1, box.y + inset, 1, middle);
            if (radius == 0) {
                rect(paint, clip, border, box.x, box.y, box.width, 1);
                if (box.height > 1) rect(paint, clip, border, box.x, box.y + box.height - 1, box.width, 1);
                return;
            }
        } else {
            rect(paint, clip, fill, box.x, box.y + inset, box.width, middle);
        }
        CornerRow[] outerRows = rows(radius);
        CornerRow[] innerRows = framed ? rows(radius - 1) : null;
        for (int y = 0; y < radius; y++) {
            int top = box.y + y;
            int bottom = box.y + box.height - 1 - y;
            CornerRow outer = row(outerRows, radius, y);
            CornerRow inner = framed && y > 0 ? row(innerRows, radius - 1, y - 1) : null;
            int solid = !framed ? outer.solid : inner == null ? radius : inner.solid + 1;
            int center = y == 0 ? border : fill;
            rect(paint, clip, center, box.x + solid, top, box.width - solid * 2, 1);
            rect(paint, clip, center, box.x + solid, bottom, box.width - solid * 2, 1);
            for (int x = outer.first; x < solid; x++) {
                double area = outer.coverage(x);
                int color = framed ? blend(fill, edge, area, inner == null ? 0 : inner.coverage(x - 1))
                        : alpha(fill, area);
                if ((color >>> 24) == 0) continue;
                int left = box.x + x;
                int right = box.x + box.width - 1 - x;
                rect(paint, clip, color, left, top, 1, 1);
                rect(paint, clip, color, right, top, 1, 1);
                rect(paint, clip, color, left, bottom, 1, 1);
                rect(paint, clip, color, right, bottom, 1, 1);
            }
        }
    }

    private static void rect(PaintPlanBuilder paint, LayoutBox clip, int color, int x, int y, int width, int height) {
        if (width > 0 && height > 0 && (color >>> 24) != 0) {
            paint.add(PaintCommand.rect(new LayoutBox(x, y, width, height), clip, color));
        }
    }

    private static int alpha(int color, double area) {
        return (color & 0x00ffffff) | ((int) Math.round((color >>> 24) * area) << 24);
    }

    private static int blend(int fill, int edge, double outer, double inner) {
        if (outer <= 0) return 0;
        double ring = Math.max(0, outer - inner);
        if (ring == 0) return alpha(fill, outer);
        double edgeWeight = (edge >>> 24) * ring;
        double fillWeight = (fill >>> 24) * (outer - edgeWeight / 255);
        double weight = fillWeight + edgeWeight;
        int opacity = (int) Math.round(weight);
        if (opacity == 0) return 0;
        if (fillWeight == 0) return alpha(edge, ring);
        int color = opacity << 24;
        for (int shift = 0; shift < 24; shift += 8) {
            double sum = (fill >>> shift & 255) * fillWeight + (edge >>> shift & 255) * edgeWeight;
            color |= (int) Math.round(sum / weight) << shift;
        }
        return color;
    }

    private static CornerRow[] rows(int radius) {
        if (radius <= 0 || radius >= CORNERS.length()) return null;
        CornerRow[] cached = CORNERS.get(radius);
        if (cached != null) return cached;
        CornerRow[] rows = new CornerRow[radius];
        for (int y = 0; y < radius; y++) rows[y] = new CornerRow(radius, y);
        CORNERS.compareAndSet(radius, null, rows);
        return rows;
    }

    private static CornerRow row(CornerRow[] cached, int radius, int y) {
        return cached == null ? new CornerRow(radius, y) : cached[y];
    }

    private static final class CornerRow {
        final int first, solid;
        final double[] partial;

        CornerRow(double radius, int y) {
            double near = radius - y - 1;
            double far = near + 1;
            double start = extent(radius, far);
            double end = extent(radius, near);
            first = (int) Math.floor(radius - end);
            solid = (int) Math.ceil(radius - start);
            partial = new double[solid - first];
            // 沿水平轴积分四分之一圆。一个像素由完全覆盖的条带和圆弧下方的部分面积组成。
            for (int x = first; x < solid; x++) {
                double base = radius - x - 1;
                double a = Math.max(base, start);
                double b = Math.min(base + 1, end);
                double area = a - base + integral(radius, b) - integral(radius, a) - (b - a) * near;
                partial[x - first] = Math.max(0, Math.min(1, area));
            }
        }

        double coverage(int x) {
            if (x < first) return 0;
            return x >= solid ? 1 : partial[x - first];
        }

        private static double extent(double radius, double x) {
            return Math.sqrt((radius - x) * (radius + x));
        }

        private static double integral(double radius, double x) {
            return .5 * (x * extent(radius, x) + radius * radius * Math.asin(x / radius));
        }
    }
}
