package club.heiqi.uilib.ui.scene.control;

import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.scene.layout.LayoutBox;
import club.heiqi.uilib.ui.scene.layout.SceneGeometryView;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.paint.PaintCommand;
import club.heiqi.uilib.ui.scene.paint.PaintPlanBuilder;
import club.heiqi.uilib.ui.scene.paint.ScenePaintShapes;
import club.heiqi.uilib.ui.scene.runtime.NodeBinding;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.List;

/** 统一持有字段表面装饰，编辑节点继续持有自身身份、作者主题与内距。 */
final class SceneFieldPaint {
    /** 在声明期协调正式单多行控件的内部装饰交接。 */
    interface Source {
        SceneFieldPaint fieldDecoration();
    }

    private final ReadableSignal<SceneTheme> theme;
    private final boolean framed;
    private final SceneControlMotion fill = new SceneControlMotion(), edge = new SceneControlMotion();
    private final Frame frame = new Frame();
    private SceneNode editor;
    private WeakReference<SceneNode> surface;
    private int radius;

    SceneFieldPaint(ReadableSignal<SceneTheme> theme, boolean framed) {
        this.theme = theme;
        this.framed = framed;
    }

    void install(SceneNode node) {
        editor = node;
        if (!framed) return;
        node.bind(NodeBinding.value(theme, (self, value) -> radius = value.metrics(SceneControlMetrics.Kind.FIELD).radius));
        fill.install(node, () -> theme.get().feedbackMotion, self -> fillColor());
        edge.install(node, () -> theme.get().feedbackMotion, self -> edgeColor(), "control.edge");
    }

    /** 组合只交接装饰的绘制位置；原编辑节点继续持有反馈动效、焦点及显式声明。 */
    static SceneFieldPaint take(SceneNode editor, SceneNode surface) {
        if (!(editor.control() instanceof Source)) return null;
        SceneFieldPaint decoration = ((Source) editor.control()).fieldDecoration();
        if (!decoration.framed) return null;
        decoration.surface = new WeakReference<>(surface);
        return decoration;
    }

    ReadableSignal<SceneTheme> theme() { return theme; }

    private boolean owns(SceneNode node) {
        SceneNode candidate = surface == null ? null : surface.get();
        // 按当前逻辑树与挂载事实确定装饰归属，move 或卸载后使用新归属。
        return contains(candidate, editor) ? node == candidate : node == editor;
    }

    static boolean contains(SceneNode surface, SceneNode editor) {
        if (surface == null || surface.runtime() == null || surface.runtime() != editor.runtime()) return false;
        for (SceneNode at = editor.parent(); at != null; at = at.parent()) if (at == surface) return true;
        return false;
    }

    private int fillColor() {
        return SceneControlMotion.enabled(editor) ? theme.get().panel : theme.get().disabled;
    }

    private int edgeColor() {
        return SceneControlMotion.enabled(editor) && editor.runtime() != null
                && editor.runtime().focusRouter().focused().get() == editor
                ? theme.get().focus : theme.get().button;
    }

    void prepare(SceneNode node, SceneGeometryView geometry) {
        if (!framed || !owns(node)) return;
        SceneTheme colors = theme.get();
        boolean enabled = SceneControlMotion.enabled(editor);
        boolean focused = enabled && editor.runtime() != null && editor.runtime().focusRouter().focused().get() == editor;
        frame.prepare(geometry.get(node), geometry, radius,
                fill.color(enabled ? colors.panel : colors.disabled), edge.color(focused ? colors.focus : colors.button));
    }

    void paint(SceneNode node, PaintPlanBuilder target) {
        if (framed && owns(node)) frame.paint(target);
    }

    /** 仅在正式绘制准备中更新几何/命令缓存；paint 只追加不可变载荷。 */
    static final class Frame {
        private int preparedRadius = -1;
        private LayoutBox box, clip;
        private List<PaintCommand> commands = Collections.emptyList();
        private int fillColor, edgeColor;

        void prepare(SceneGeometryView.Entry entry, SceneGeometryView geometry, int requested, int fill, int edge) {
            double scale = geometry.coordinateTransform().maximumScale();
            if (entry == null || scale == 0 || entry.box.width <= 0 || entry.box.height <= 0) {
                commands = Collections.emptyList();
                box = null;
                return;
            }
            int radius = Math.max(0, Math.min(requested, Math.min(entry.box.width, entry.box.height) / 2));
            if (!same(box, entry.box) || preparedRadius != radius || !same(clip, entry.clip)
                    || fillColor != fill || edgeColor != edge) {
                PaintPlanBuilder prepared = new PaintPlanBuilder();
                ScenePaintShapes.roundedFrame(prepared, entry.box, entry.clip, fill, edge, radius);
                commands = prepared.build().commands();
                fillColor = fill;
                edgeColor = edge;
            }
            box = entry.box;
            clip = entry.clip;
            preparedRadius = radius;
        }

        void paint(PaintPlanBuilder target) {
            for (int i = 0; i < commands.size(); i++) target.add(commands.get(i));
        }

        private static boolean same(LayoutBox a, LayoutBox b) {
            return a == b || a != null && b != null && a.x == b.x && a.y == b.y && a.width == b.width && a.height == b.height;
        }
    }
}

