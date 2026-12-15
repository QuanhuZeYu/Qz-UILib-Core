package club.heiqi.uilib.ui.scene.layout;

import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.scene.control.SceneControl;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.paint.PaintCommand;
import club.heiqi.uilib.ui.scene.paint.PaintPlanBuilder;
import club.heiqi.uilib.ui.scene.text.SceneTextMeasurer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** 按同批约束排列常用区域，合同见通用界面组合规格。 */
public final class SceneLayouts {
    private SceneLayouts() {}

    public static final class SplitOptions {
        public final int minimumInfoWidth, gap;

        public SplitOptions(int minimumInfoWidth, int gap) {
            if (minimumInfoWidth < 0 || gap < 0) throw new IllegalArgumentException("区域宽度与间距不能为负");
            this.minimumInfoWidth = minimumInfoWidth;
            this.gap = gap;
        }
    }

    public static SceneNode wrap(ReadableSignal<Integer> gap) {
        return new SceneNode()
                .size(Size.fill(1), Size.natural())
                .control(new Wrap(Objects.requireNonNull(gap)));
    }

    public static SceneNode wrap(int gap) {
        return wrap(() -> gap);
    }

    /** 按真实子内容求自然宽，再以共同中线排列各行。 */
    public static SceneNode centeredColumn(ReadableSignal<Integer> gap) {
        return new SceneNode().size(Size.natural(), Size.natural())
                .control(new CenteredColumn(Objects.requireNonNull(gap, "列间距")));
    }

    public static SceneNode overlay() {
        return new SceneNode().size(Size.fill(1), Size.fill(1)).control(new Overlay());
    }

    public static SceneNode center(SceneNode content) {
        return new SceneNode()
                .size(Size.fill(1), Size.fill(1))
                .control(new Center(0))
                .add(Objects.requireNonNull(content));
    }

    /** 以正文宽度和宽高比确定自然高度，内容沿居中容器的尺寸意图排列。 */
    public static SceneNode aspectRatio(SceneNode content, double widthOverHeight) {
        if (!Double.isFinite(widthOverHeight) || widthOverHeight <= 0) {
            throw new IllegalArgumentException("宽高比须为有限正数");
        }
        return new SceneNode()
                .size(Size.fill(1), Size.natural())
                .control(new Center(widthOverHeight))
                .add(Objects.requireNonNull(content));
    }

    public static SceneNode frame(SceneNode header, SceneNode body, SceneNode footer) {
        Objects.requireNonNull(header);
        Objects.requireNonNull(body);
        Objects.requireNonNull(footer);
        return new SceneNode()
                .size(Size.fill(1), Size.fill(1))
                .control(new Frame(header, body, footer))
                .add(header)
                .add(body)
                .add(footer);
    }

    public static SceneNode split(
            SceneNode info, SceneNode actions, ReadableSignal<SplitOptions> options) {
        Objects.requireNonNull(info);
        Objects.requireNonNull(actions);
        return new SceneNode()
                .size(Size.fill(1), Size.natural())
                .control(new Split(info, actions, Objects.requireNonNull(options)))
                .add(info)
                .add(actions);
    }

    private static final class Result {
        final MeasuredSize size;
        final List<ChildPlacements.Entry> children;

        Result(int width, int height, List<ChildPlacements.Entry> children) {
            this.size = new MeasuredSize(Math.max(0, width), Math.max(0, height));
            this.children = children;
        }
    }

    private abstract static class Arrangement implements SceneControl {
        abstract Result layout(Constraints limits, SceneChildMeasurer children);

        public MeasuredSize measure(SceneNode node, Constraints limits, SceneTextMeasurer text) {
            return new MeasuredSize(0, 0);
        }

        public MeasuredSize measure(
                SceneNode node,
                Constraints limits,
                SceneTextMeasurer text,
                SceneChildMeasurer children) {
            return layout(limits, children).size;
        }

        public ChildPlacements arrange(
                SceneNode node, LayoutBox allocated, SceneChildMeasurer children) {
            int padding = node.padding();
            Result result =
                    layout(
                            new Constraints(
                                    Math.max(0, allocated.width - padding * 2),
                                    Math.max(0, allocated.height - padding * 2)),
                            children);
            if (padding == 0) return new ChildPlacements(result.children);
            List<ChildPlacements.Entry> placed = new ArrayList<>();
            for (ChildPlacements.Entry entry : result.children) {
                LayoutBox box = entry.relativeBox;
                place(placed, entry.child, box.x + padding, box.y + padding, box.width, box.height);
            }
            return new ChildPlacements(placed);
        }

        public void paint(SceneNode node, SceneGeometryView geometry, PaintPlanBuilder paint) {
            if ((node.background() >>> 24) != 0) {
                SceneGeometryView.Entry entry = geometry.get(node);
                paint.add(PaintCommand.rect(entry.box, entry.clip, node.background()));
            }
        }
    }

    private static void place(
            List<ChildPlacements.Entry> entries,
            SceneNode child,
            int x,
            int y,
            int width,
            int height) {
        entries.add(
                new ChildPlacements.Entry(
                        child, new LayoutBox(x, y, Math.max(0, width), Math.max(0, height))));
    }

    private static int resolve(Size size, int available, int natural) {
        return size.constrain(
                size.mode == Size.Mode.FIXED
                        ? size.value
                        : size.mode == Size.Mode.FILL && available != Integer.MAX_VALUE
                                ? available
                                : natural);
    }

    private static final class Wrap extends Arrangement {
        final ReadableSignal<Integer> gap;

        Wrap(ReadableSignal<Integer> gap) {
            this.gap = gap;
        }

        public List<ReadableSignal<?>> measureDependencies(SceneNode node) {
            return Collections.singletonList(gap);
        }

        Result layout(Constraints limits, SceneChildMeasurer children) {
            int spacing = gap.get();
            if (spacing < 0) throw new IllegalArgumentException("换行间距不能为负");
            int x = 0, y = 0, line = 0, width = 0;
            List<ChildPlacements.Entry> placed = new ArrayList<>();
            for (SceneNode child : children.flowChildren()) {
                MeasuredSize size =
                        children.measureChild(
                                child, new Constraints(limits.availableWidth, Integer.MAX_VALUE));
                if (x > 0 && (long) x + size.width > limits.availableWidth) {
                    x = 0;
                    y += line + spacing;
                    line = 0;
                }
                place(placed, child, x, y, size.width, size.height);
                x += size.width + spacing;
                width = Math.max(width, x - spacing);
                line = Math.max(line, size.height);
            }
            return new Result(width, y + line, placed);
        }
    }

    private static final class CenteredColumn extends Arrangement {
        private final ReadableSignal<Integer> gap;
        CenteredColumn(ReadableSignal<Integer> gap) { this.gap = gap; }
        public List<ReadableSignal<?>> measureDependencies(SceneNode node) { return Collections.singletonList(gap); }
        @Override public ChildPlacements arrange(SceneNode node, LayoutBox box, SceneChildMeasurer children) {
            int padding = node.padding(), width = Math.max(0, box.width - padding * 2);
            int height = Math.max(0, box.height - padding * 2), spacing = gap.get();
            if (spacing < 0) throw new IllegalArgumentException("列间距不能为负");
            List<SceneNode> nodes = children.flowChildren();
            List<int[]> measured = new ArrayList<>();
            for (SceneNode child : nodes) {
                MeasuredSize size = children.measureChild(child, new Constraints(width, Integer.MAX_VALUE));
                measured.add(new int[] {size.width, size.height});
            }
            int[] heights = SceneFlowLayout.allocate(children, nodes, measured,
                    Math.max(0, height - Math.max(0, nodes.size() - 1) * spacing), false);
            List<ChildPlacements.Entry> placed = new ArrayList<>();
            int y = padding;
            for (int i = 0; i < nodes.size(); i++) {
                SceneNode child = nodes.get(i);
                MeasuredSize size = children.measureChild(child, new Constraints(width, heights[i]));
                int w = SceneFlowLayout.cross(children.sizeIntent(child, SceneNode.Axis.ROW), size.width, width);
                place(placed, child, padding + (width - w) / 2, y, w, heights[i]);
                y += heights[i] + spacing;
            }
            return new ChildPlacements(placed);
        }
        Result layout(Constraints limits, SceneChildMeasurer children) {
            int spacing = gap.get();
            if (spacing < 0) throw new IllegalArgumentException("列间距不能为负");
            List<SceneNode> nodes = children.flowChildren();
            List<int[]> measured = new ArrayList<>();
            for (SceneNode child : nodes) {
                MeasuredSize size = children.measureChild(child, new Constraints(limits.availableWidth, Integer.MAX_VALUE));
                measured.add(new int[] {size.width, size.height});
            }
            int gaps = Math.max(0, nodes.size() - 1) * spacing;
            // 有限高度先分配 FILL，再按该高度测量图像等比例内容的自然宽。
            int[] heights = limits.availableHeight == Integer.MAX_VALUE ? null
                    : SceneFlowLayout.allocate(children, nodes, measured, Math.max(0, limits.availableHeight - gaps), false);
            int width = 0, height = gaps;
            for (int i = 0; i < nodes.size(); i++) {
                SceneNode child = nodes.get(i);
                MeasuredSize size = children.measureChild(child, new Constraints(limits.availableWidth,
                        heights == null ? Integer.MAX_VALUE : heights[i]));
                width = Math.max(width, size.width);
                height += heights == null ? size.height : heights[i];
            }
            return new Result(width, height, Collections.emptyList());
        }
    }

    private static final class Overlay extends Arrangement {
        Result layout(Constraints limits, SceneChildMeasurer children) {
            int width = 0, height = 0;
            List<ChildPlacements.Entry> placed = new ArrayList<>();
            for (SceneNode child : children.flowChildren()) {
                MeasuredSize size = children.measureChild(child, limits);
                int w = resolve(children.sizeIntent(child, SceneNode.Axis.ROW), limits.availableWidth, size.width),
                        h = resolve(children.sizeIntent(child, SceneNode.Axis.COLUMN), limits.availableHeight, size.height);
                place(placed, child, 0, 0, w, h);
                width = Math.max(width, w);
                height = Math.max(height, h);
            }
            return new Result(width, height, placed);
        }
    }

    private static final class Center extends Arrangement {
        private final double ratio;

        Center(double ratio) {
            this.ratio = ratio;
        }

        @Override
        public MeasuredSize measure(SceneNode node, Constraints limits, SceneTextMeasurer text,
                SceneChildMeasurer children) {
            if (ratio == 0) return super.measure(node, limits, text, children);
            int width = limits.availableWidth == Integer.MAX_VALUE
                    ? super.measure(node, limits, text, children).width : limits.availableWidth;
            long height = Math.round(width / ratio);
            if (height > Integer.MAX_VALUE) throw new IllegalArgumentException("比例容器高度超出像素范围");
            return new MeasuredSize(width, (int) height);
        }

        Result layout(Constraints limits, SceneChildMeasurer children) {
            List<ChildPlacements.Entry> placed = new ArrayList<>();
            int width = 0, height = 0;
            for (SceneNode child : children.flowChildren()) {
                MeasuredSize size = children.measureChild(child, limits);
                int w = resolve(children.sizeIntent(child, SceneNode.Axis.ROW), limits.availableWidth, size.width),
                        h = resolve(children.sizeIntent(child, SceneNode.Axis.COLUMN), limits.availableHeight, size.height);
                place(
                        placed,
                        child,
                        Math.max(0, (limits.availableWidth - w) / 2),
                        Math.max(0, (limits.availableHeight - h) / 2),
                        w,
                        h);
                width = Math.max(width, w);
                height = Math.max(height, h);
            }
            return new Result(width, height, placed);
        }
    }

    private static final class Frame extends Arrangement {
        final SceneNode header, body, footer;

        Frame(SceneNode header, SceneNode body, SceneNode footer) {
            this.header = header;
            this.body = body;
            this.footer = footer;
        }

        Result layout(Constraints limits, SceneChildMeasurer children) {
            List<SceneNode> flow = children.flowChildren();
            Constraints chromeLimits = new Constraints(limits.availableWidth, Integer.MAX_VALUE);
            MeasuredSize headerSize = flow.contains(header) ? children.measureChild(header, chromeLimits) : null;
            MeasuredSize footerSize = flow.contains(footer) ? children.measureChild(footer, chromeLimits) : null;
            int hh = headerSize == null ? 0 : resolve(children.sizeIntent(header, SceneNode.Axis.COLUMN),
                    Integer.MAX_VALUE, headerSize.height);
            int fh = footerSize == null ? 0 : resolve(children.sizeIntent(footer, SceneNode.Axis.COLUMN),
                    Integer.MAX_VALUE, footerSize.height);
            int remaining =
                    limits.availableHeight == Integer.MAX_VALUE
                            ? Integer.MAX_VALUE
                            : Math.max(0, limits.availableHeight - hh - fh);
            MeasuredSize bodySize = flow.contains(body)
                    ? children.measureChild(body, new Constraints(limits.availableWidth, remaining)) : null;
            int bh = bodySize == null ? 0 : resolve(children.sizeIntent(body, SceneNode.Axis.COLUMN), remaining, bodySize.height);
            List<ChildPlacements.Entry> placed = new ArrayList<>();
            // 宽高均消费当前尺寸投影；固定区保留自然高度，正文只获得扣除后的剩余空间。
            if (headerSize != null) place(placed, header, 0, 0,
                    resolve(children.sizeIntent(header, SceneNode.Axis.ROW), limits.availableWidth, headerSize.width), hh);
            if (bodySize != null) place(placed, body, 0, hh,
                    resolve(children.sizeIntent(body, SceneNode.Axis.ROW), limits.availableWidth, bodySize.width), bh);
            if (footerSize != null) place(placed, footer, 0, hh + bh,
                    resolve(children.sizeIntent(footer, SceneNode.Axis.ROW), limits.availableWidth, footerSize.width), fh);
            return new Result(limits.availableWidth, hh + bh + fh, placed);
        }
    }

    private static final class Split extends Arrangement {
        final SceneNode info, actions;
        final ReadableSignal<SplitOptions> options;

        Split(SceneNode info, SceneNode actions, ReadableSignal<SplitOptions> options) {
            this.info = info;
            this.actions = actions;
            this.options = options;
        }

        public List<ReadableSignal<?>> measureDependencies(SceneNode node) {
            return Collections.singletonList(options);
        }

        Result layout(Constraints limits, SceneChildMeasurer children) {
            SplitOptions policy = options.get();
            MeasuredSize action =
                    children.measureChild(
                            actions, new Constraints(limits.availableWidth, Integer.MAX_VALUE));
            boolean stacked =
                    limits.availableWidth - action.width - policy.gap < policy.minimumInfoWidth;
            int width =
                    stacked
                            ? limits.availableWidth
                            : Math.max(0, limits.availableWidth - action.width - policy.gap);
            MeasuredSize text =
                    children.measureChild(info, new Constraints(width, Integer.MAX_VALUE));
            List<ChildPlacements.Entry> placed = new ArrayList<>();
            place(placed, info, 0, 0, width, text.height);
            place(
                    placed,
                    actions,
                    stacked ? 0 : width + policy.gap,
                    stacked ? text.height + policy.gap : 0,
                    action.width,
                    action.height);
            return new Result(
                    limits.availableWidth,
                    stacked
                            ? text.height + policy.gap + action.height
                            : Math.max(text.height, action.height),
                    placed);
        }
    }
}
