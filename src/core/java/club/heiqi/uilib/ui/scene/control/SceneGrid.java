package club.heiqi.uilib.ui.scene.control;

import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.scene.host.ScenePageContext;
import club.heiqi.uilib.ui.scene.layout.ChildPlacements;
import club.heiqi.uilib.ui.scene.layout.Constraints;
import club.heiqi.uilib.ui.scene.layout.LayoutBox;
import club.heiqi.uilib.ui.scene.layout.MeasuredSize;
import club.heiqi.uilib.ui.scene.layout.SceneChildMeasurer;
import club.heiqi.uilib.ui.scene.layout.SceneGeometryView;
import club.heiqi.uilib.ui.scene.layout.Size;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.paint.PaintPlanBuilder;
import club.heiqi.uilib.ui.scene.text.SceneTextMeasurer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** 普通响应网格；子项身份沿现有声明，排列行为见 specs/scene/2026-10-13-uilib-layout-spec.md。 */
public final class SceneGrid {
    /** 不可变 logical px 策略；可用空间由核心提供，调用方无需计算列数或子盒。 */
    public static final class Policy {
        public final int minimumColumnWidth, columnGap, rowGap;

        public Policy(int minimumColumnWidth, int columnGap, int rowGap) {
            if (minimumColumnWidth <= 0 || columnGap < 0 || rowGap < 0)
                throw new IllegalArgumentException("网格最小列宽必须为正，间距不能为负");
            this.minimumColumnWidth = minimumColumnWidth;
            this.columnGap = columnGap;
            this.rowGap = rowGap;
        }

        int capacity(int available) {
            return Math.max(1, (int) (((long) available + columnGap) / ((long) minimumColumnWidth + columnGap)));
        }
    }

    /** 普通网格与虚拟集合共用列槽，余下的像素从首列依序分配。 */
    static final class Tracks {
        private final int base, remainder, gap;
        private int[] widths, heights;

        Tracks(int width, int columns, int gap) {
            int content = width - (columns - 1) * gap;
            this.gap = gap;
            base = content / columns;
            remainder = content % columns;
        }

        int width(int column) {
            return base + (column < remainder ? 1 : 0);
        }

        int x(int column) {
            return column * (base + gap) + Math.min(column, remainder);
        }

        /** 空槽只用于未参与布局的虚拟项；不创建占位节点。整行空缺时不贡献间距。 */
        int layoutRow(List<SceneNode> items, int start, int count, SceneChildMeasurer children,
                List<ChildPlacements.Entry> placed, int padding, int y) {
            int rowHeight = -1;
            if (widths == null || widths.length < count) {
                widths = new int[count];
                heights = new int[count];
            }
            for (int column = 0; column < count; column++) {
                SceneNode child = items.get(start + column);
                if (child == null) continue;
                int slot = width(column);
                MeasuredSize intrinsic = children.measureChild(child,
                        new Constraints(slot, Integer.MAX_VALUE));
                widths[column] = children.sizeIntent(child, SceneNode.Axis.ROW).mode == Size.Mode.FILL
                        ? children.sizeIntent(child, SceneNode.Axis.ROW).constrain(slot) : intrinsic.width;
                // 行高未确定时使用无界高度，按最终合法宽度求正文高度。
                MeasuredSize actual = widths[column] == slot ? intrinsic : children.measureChild(child,
                        new Constraints(widths[column], Integer.MAX_VALUE));
                heights[column] = actual.height;
                rowHeight = Math.max(rowHeight, actual.height);
            }
            for (int column = 0; column < count; column++) {
                SceneNode child = items.get(start + column);
                if (child == null) continue;
                int height = children.sizeIntent(child, SceneNode.Axis.COLUMN).mode == Size.Mode.FILL
                        ? children.sizeIntent(child, SceneNode.Axis.COLUMN).constrain(rowHeight) : heights[column];
                if (placed != null) placed.add(new ChildPlacements.Entry(child,
                        new LayoutBox(padding + x(column), y, widths[column], height)));
            }
            return rowHeight;
        }
    }

    private SceneGrid() {}

    /** 默认填充宽、自然高并允许溢出，外部策略来源归调用方。 */
    public static SceneNode create(ScenePageContext context, ReadableSignal<Policy> policy) {
        Objects.requireNonNull(context, "context").domain().checkWrite();
        return new SceneNode().axis(SceneNode.Axis.COLUMN).size(Size.fill(1), Size.natural())
                .control(new Control(Objects.requireNonNull(policy, "policy")));
    }

    private static final class Control implements SceneControl {
        private final ReadableSignal<Policy> policy;

        Control(ReadableSignal<Policy> policy) { this.policy = policy; }

        @Override
        public List<ReadableSignal<?>> measureDependencies(SceneNode node) {
            return Collections.singletonList(policy);
        }

        @Override
        public MeasuredSize measure(SceneNode node, Constraints body, SceneTextMeasurer text) {
            return new MeasuredSize(0, 0);
        }

        @Override
        public MeasuredSize measure(SceneNode node, Constraints body, SceneTextMeasurer text,
                                    SceneChildMeasurer children) {
            return layout(node, body.availableWidth, children, null, 0);
        }

        @Override
        public ChildPlacements arrange(SceneNode node, LayoutBox allocated, SceneChildMeasurer children) {
            List<ChildPlacements.Entry> placed = new ArrayList<>();
            int padding = node.padding();
            layout(node, Math.max(0, allocated.width - padding * 2), children, placed, padding);
            return new ChildPlacements(placed);
        }

        private MeasuredSize layout(SceneNode node, int availableWidth, SceneChildMeasurer children,
                                    List<ChildPlacements.Entry> placed, int padding) {
            List<SceneNode> visible = new ArrayList<>();
            for (SceneNode child : children.flowChildren()) if (child.visible()) visible.add(child);
            if (visible.isEmpty()) return new MeasuredSize(0, 0);
            Policy current = Objects.requireNonNull(policy.get(), "policy value");
            int columns = Math.min(visible.size(), current.capacity(availableWidth));
            int gaps = (columns - 1) * current.columnGap;
            int naturalWidth = columns * current.minimumColumnWidth + gaps;
            // NATURAL 测量与排列统一使用最小列槽，保持折行高度一致。
            int width = node.width().mode == Size.Mode.NATURAL
                    ? naturalWidth : Math.max(availableWidth, naturalWidth);
            Tracks tracks = new Tracks(width, columns, current.columnGap);
            int y = 0;
            for (int start = 0; start < visible.size(); start += columns) {
                int count = Math.min(columns, visible.size() - start);
                y += tracks.layoutRow(visible, start, count, children, placed, padding, padding + y);
                if (start + count < visible.size()) y += current.rowGap;
            }
            return new MeasuredSize(width, y);
        }

        @Override
        public void paint(SceneNode node, SceneGeometryView geometry, PaintPlanBuilder target) {}
    }
}
