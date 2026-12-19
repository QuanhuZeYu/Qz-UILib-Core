package club.heiqi.uilib.ui.render.batch;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import club.heiqi.uilib.ui.scene.layout.LayoutBox;
import club.heiqi.uilib.ui.scene.geometry.SceneTransform;
import club.heiqi.uilib.ui.scene.geometry.SceneClipRegion;
import club.heiqi.uilib.ui.scene.geometry.SceneMesh;
import club.heiqi.uilib.ui.scene.geometry.SceneVertexColors;
import club.heiqi.uilib.ui.render.batch.OrderedQuadBatch.Draw;
import club.heiqi.uilib.ui.render.batch.OrderedQuadBatch.Quad;
import club.heiqi.uilib.ui.render.batch.OrderedQuadBatch.State;

/** 默认只合并相邻兼容图元；显式允许重排时只在当前容量段按完整状态分组。
 * 容量与宿主屏障分别封闭提交段，分组仅管理当前段值载荷。 */
public final class OrderedQuadCollector {
    private final int capacity;
    private final boolean allowReordering;
    private final Consumer<OrderedQuadBatch> submit;
    private final List<Quad> quads = new ArrayList<>();
    private final List<Draw> draws = new ArrayList<>();
    private State active;
    private int first;
    private boolean submitting;

    public OrderedQuadCollector(int capacity, Consumer<OrderedQuadBatch> submit) {
        this(capacity, submit, false);
    }

    /** allowReordering明确接受不同状态组间的覆盖变化；同组原序与所有提交屏障保持。 */
    public OrderedQuadCollector(int capacity, Consumer<OrderedQuadBatch> submit, boolean allowReordering) {
        this.allowReordering = allowReordering;
        if (capacity <= 0 || capacity > Integer.MAX_VALUE / 6)
            throw new IllegalArgumentException("无效提交容量");
        this.capacity = capacity;
        this.submit = Objects.requireNonNull(submit, "submit");
    }

    public void add(State state, Quad quad) {
        if (submitting) throw new IllegalStateException("提交回调不能重入收集器");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(quad, "quad");
        // 单位变换与矩形裁剪直接沿用原图元和状态。
        if (state.transform.identity() && state.shapeClip.unbounded()) {
            addPrepared(state, quad);
            return;
        }
        SceneClipRegion region = state.effectiveClip();
        if (region.empty()) return;
        Quad world = state.transform.identity() ? quad : transformed(quad, state.transform);
        if (!visible(region.bounds(), world)) return;
        State prepared = new State(state.material, state.resource, state.generation, region.bounds());
        if (region.unbounded() || region.rectangular()) {
            addPrepared(prepared, world);
            return;
        }
        // 按固定 EBO 的两个三角形分别裁剪，保留采样属性与图元顺序。
        SceneMesh mask = region.mesh();
        clipTriangle(mask, prepared, world, 0, 1, 2);
        // 路径三角形用重复末点适配四顶点载荷，跳过退化的后半片及其临时属性数组。
        if (world.x2 != world.x3 || world.y2 != world.y3) {
            clipTriangle(mask, prepared, world, 0, 2, 3);
        }
    }

    /** 接收已转到世界坐标的载荷，供原图元与裁剪输出共同提交。 */
    private void addPrepared(State state, Quad quad) {
        if (!visible(state.clip, quad)) return;
        if (quads.size() == capacity) flush();
        if (!state.equals(active)) {
            endDraw();
            active = state;
            first = quads.size();
        }
        quads.add(quad);
    }

    private static Quad transformed(Quad q, SceneTransform t) {
        return new Quad((float) t.x(q.x0, q.y0), (float) t.y(q.x0, q.y0),
                (float) t.x(q.x1, q.y1), (float) t.y(q.x1, q.y1),
                (float) t.x(q.x2, q.y2), (float) t.y(q.x2, q.y2),
                (float) t.x(q.x3, q.y3), (float) t.y(q.x3, q.y3),
                q.s0, q.t0, q.s1, q.t1, q.s2, q.t2, q.s3, q.t3, q.layer, q.color, q.vertexColors);
    }

    private void clipTriangle(SceneMesh mask, State state, Quad source, int a, int b, int c) {
        int stride = source.vertexColors == null ? 4 : 8;
        double[] input = new double[stride * 3];
        copyVertex(source, a, input, 0, stride);
        copyVertex(source, b, input, stride, stride);
        copyVertex(source, c, input, stride * 2, stride);
        if (cross(input[0], input[1], input[stride], input[stride + 1],
                input[stride * 2], input[stride * 2 + 1]) == 0) return;
        mask.clipPolygon(input, stride, polygon -> {
            for (int i = stride * 2; i < polygon.length; i += stride) {
                int previous = i - stride;
                if (cross(polygon[0], polygon[1], polygon[previous], polygon[previous + 1],
                        polygon[i], polygon[i + 1]) == 0) continue;
                SceneVertexColors colors = null;
                if (source.vertexColors != null) {
                    float[] rgba = new float[16];
                    copyColor(polygon, 0, rgba, 0);
                    copyColor(polygon, previous, rgba, 4);
                    copyColor(polygon, i, rgba, 8);
                    copyColor(polygon, i, rgba, 12);
                    colors = SceneVertexColors.fromRgba(rgba);
                }
                // 重复末点使固定 EBO 的第二个三角形退化，沿用 Quad 载荷提交单三角形。
                addPrepared(state, new Quad((float) polygon[0], (float) polygon[1],
                        (float) polygon[previous], (float) polygon[previous + 1], (float) polygon[i], (float) polygon[i + 1],
                        (float) polygon[i], (float) polygon[i + 1],
                        (float) polygon[2], (float) polygon[3], (float) polygon[previous + 2], (float) polygon[previous + 3],
                        (float) polygon[i + 2], (float) polygon[i + 3], (float) polygon[i + 2], (float) polygon[i + 3],
                        source.layer, source.color, colors));
            }
        });
    }

    private static void copyVertex(Quad source, int vertex, double[] output, int offset, int stride) {
        switch (vertex) {
            case 0:
                output[offset] = source.x0;
                output[offset + 1] = source.y0;
                output[offset + 2] = source.s0;
                output[offset + 3] = source.t0;
                break;
            case 1:
                output[offset] = source.x1;
                output[offset + 1] = source.y1;
                output[offset + 2] = source.s1;
                output[offset + 3] = source.t1;
                break;
            case 2:
                output[offset] = source.x2;
                output[offset + 1] = source.y2;
                output[offset + 2] = source.s2;
                output[offset + 3] = source.t2;
                break;
            case 3:
                output[offset] = source.x3;
                output[offset + 1] = source.y3;
                output[offset + 2] = source.s3;
                output[offset + 3] = source.t3;
                break;
            default:
                throw new IndexOutOfBoundsException("图元顶点索引越界");
        }
        if (stride == 8) {
            for (int channel = 0; channel < 4; channel++) {
                output[offset + 4 + channel] = source.colorChannel(vertex, channel);
            }
        }
    }

    private static void copyColor(double[] polygon, int vertex, float[] output, int offset) {
        for (int channel = 0; channel < 4; channel++) {
            output[offset + channel] = (float) polygon[vertex + 4 + channel];
        }
    }

    private static double cross(double x0, double y0, double x1, double y1, double x2, double y2) {
        return (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);
    }

    private static boolean visible(LayoutBox clip, Quad q) {
        if (q.width == 0 || q.height == 0) return false;
        return clip == null
                || clip.width > 0
                        && clip.height > 0
                        && (double) q.x < (long) clip.x + clip.width
                        && (double) q.y < (long) clip.y + clip.height
                        && (double) q.x + q.width > clip.x
                        && (double) q.y + q.height > clip.y;
    }

    private void endDraw() {
        if (active != null) draws.add(new Draw(active, first, quads.size() - first));
        active = null;
    }

    private OrderedQuadBatch grouped() {
        Map<State, List<Draw>> groups = new LinkedHashMap<>();
        for (Draw draw : draws)
            groups.computeIfAbsent(draw.state, key -> new ArrayList<>()).add(draw);
        if (groups.size() == draws.size()) return new OrderedQuadBatch(quads, draws);
        List<Quad> ordered = new ArrayList<>(quads.size());
        List<Draw> combined = new ArrayList<>(groups.size());
        for (Map.Entry<State, List<Draw>> group : groups.entrySet()) {
            int start = ordered.size();
            for (Draw draw : group.getValue())
                ordered.addAll(quads.subList(draw.firstQuad, draw.firstQuad + draw.quadCount));
            combined.add(new Draw(group.getKey(), start, ordered.size() - start));
        }
        return new OrderedQuadBatch(ordered, combined);
    }

    /** 宿主在变换、深度、pass 变化或委托其他渲染前封闭当前段。 */
    public void flush() {
        if (submitting) throw new IllegalStateException("提交回调不能重入收集器");
        if (quads.isEmpty()) return;
        endDraw();
        OrderedQuadBatch output = allowReordering && draws.size() > 2
                ? grouped() : new OrderedQuadBatch(quads, draws);
        quads.clear();
        draws.clear();
        first = 0;
        // 提交期间保持收集器边界，回调仅消费已封闭段。
        submitting = true;
        try {
            submit.accept(output);
        } finally {
            submitting = false;
        }
    }
}
