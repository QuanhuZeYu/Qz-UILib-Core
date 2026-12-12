package club.heiqi.uilib.ui.settings;

import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.scene.control.SceneControl;
import club.heiqi.uilib.ui.scene.control.SceneAppearance;
import club.heiqi.uilib.ui.scene.control.SceneControlMetrics;
import club.heiqi.uilib.ui.scene.layout.*;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.paint.*;
import club.heiqi.uilib.ui.scene.text.SceneTextMeasurer;

import java.util.*;

/** 按当批约束与子内容测量分配具名区域。 */
final class SettingsLayout {
    private SettingsLayout() {}

    /** 导航、正文和页脚共用同一阅读边线；度量仅在窗口或主题变化时重新求值。 */
    static final class Metrics {
        final boolean compact, shortWindow;
        final int gap, gutter, margin, sectionGap, rail, bodyX, maxReading, asideWidth, minBody;

        Metrics(SceneAppearance.Palette palette, int width, int height) {
            float em = palette.textStyle.logicalEm;
            gap = palette.source.gap;
            compact = width < Math.round(em * 52) + gap * 6;
            shortWindow = shortWindow(em, height);
            gutter = palette.source.metrics(SceneControlMetrics.Kind.SCROLLBAR).scrollbarThickness + gap / 2;
            margin = compact ? gap : Math.max(gap * 2, Math.round(em * 1.5f));
            sectionGap = Math.round(gap * (shortWindow ? .75f : 1.5f));
            rail = compact ? 0 : Math.round(em * 12);
            bodyX = compact ? 0 : rail + gap * 2;
            maxReading = Math.round(em * 46);
            asideWidth = Math.round(em * 14);
            minBody = Math.round(em * 6);
        }

        static boolean shortWindow(float em, int height) {
            return height < Math.round(em * 35);
        }

        int asideSpace(SceneNode aside) {
            return aside != null && aside.visible() ? asideWidth + gap * 2 : 0;
        }
    }

    static SceneNode template(ReadableSignal<Metrics> metrics,
            SceneNode toolbar, SceneNode navigation, SceneNode body, SceneNode footer, SceneNode aside) {
        SceneNode document = new SceneNode().size(Size.fill(1), Size.fill(1)).clip(true).scrollable(true)
                .control(new TemplateDocument(metrics, toolbar, navigation, body, aside))
                .add(toolbar).add(navigation).add(body);
        if (aside != null) document.add(aside);
        return new SceneNode().size(Size.fill(1), Size.fill(1))
                .control(new TemplateWorkspace(metrics, document, footer, aside))
                .add(document).add(footer);
    }

    static SceneNode split(SettingsUi ui, SceneNode info, SceneNode actions) {
        return SceneLayouts.split(
                info, actions, () -> new SceneLayouts.SplitOptions(ui.px(200), ui.px(12)));
    }

    static final class Result {
        final MeasuredSize size;
        final ChildPlacements children;

        Result(int width, int height, List<ChildPlacements.Entry> children) {
            size = new MeasuredSize(Math.max(0, width), Math.max(0, height));
            this.children = new ChildPlacements(children);
        }
    }

    abstract static class Arrangement implements SceneControl {
        abstract Result layout(Constraints limits, SceneChildMeasurer children);

        public MeasuredSize measure(SceneNode n, Constraints c, SceneTextMeasurer text) {
            return new MeasuredSize(0, 0);
        }

        public MeasuredSize measure(
                SceneNode n, Constraints c, SceneTextMeasurer text, SceneChildMeasurer children) {
            return layout(c, children).size;
        }

        public ChildPlacements arrange(SceneNode n, LayoutBox b, SceneChildMeasurer children) {
            int pad = n.padding();
            Result r =
                    layout(
                            new Constraints(
                                    Math.max(0, b.width - pad * 2),
                                    Math.max(0, b.height - pad * 2)),
                            children);
            if (pad == 0) return r.children;
            List<ChildPlacements.Entry> result = new ArrayList<>();
            for (ChildPlacements.Entry e : r.children.entries()) {
                LayoutBox q = e.relativeBox;
                place(result, e.child, q.x + pad, q.y + pad, q.width, q.height);
            }
            return new ChildPlacements(result);
        }

        public void paint(SceneNode n, SceneGeometryView g, PaintPlanBuilder p) {
            if ((n.background() >>> 24) != 0) {
                SceneGeometryView.Entry e = g.get(n);
                p.add(PaintCommand.rect(e.box, e.clip, n.background()));
            }
        }

        static void place(
                List<ChildPlacements.Entry> result, SceneNode child, int x, int y, int w, int h) {
            result.add(
                    new ChildPlacements.Entry(
                            child, new LayoutBox(x, y, Math.max(0, w), Math.max(0, h))));
        }
    }

    /** 优先按宿主空间分配操作区，短窗的文档溢出由正式视口承接。 */
    private static final class TemplateWorkspace extends Arrangement {
        private final ReadableSignal<Metrics> metrics;
        private final SceneNode document, footer, aside;

        TemplateWorkspace(ReadableSignal<Metrics> metrics, SceneNode document, SceneNode footer, SceneNode aside) {
            this.metrics = metrics;
            this.document = document;
            this.footer = footer;
            this.aside = aside;
        }

        public List<ReadableSignal<?>> measureDependencies(SceneNode node) {
            return Collections.singletonList(metrics);
        }

        Result layout(Constraints limits, SceneChildMeasurer children) {
            Metrics m = metrics.get();
            int fixed = m.bodyX + m.asideSpace(aside);
            int width = Math.max(0, Math.min(limits.availableWidth - m.margin * 2, fixed + m.maxReading));
            int reading = Math.max(0, width - fixed);
            int x = Math.max(0, (limits.availableWidth - width) / 2);
            int footerHeight = Math.min(limits.availableHeight / 2,
                    children.measureChild(footer, new Constraints(reading, Integer.MAX_VALUE)).height);
            int remaining = limits.availableHeight - footerHeight;
            int spacing = Math.max(0, remaining - m.minBody);
            int separation = Math.min(m.sectionGap, spacing);
            int verticalMargin = Math.min(m.sectionGap, (spacing - separation) / 2);
            int footerY = limits.availableHeight - verticalMargin - footerHeight;
            int documentHeight = footerY - verticalMargin - separation;
            List<ChildPlacements.Entry> placed = new ArrayList<>();
            children.measureChild(document, new Constraints(width, documentHeight));
            place(placed, document, x, verticalMargin, width, documentHeight);
            children.measureChild(footer, new Constraints(reading, footerHeight));
            place(placed, footer, x + m.bodyX, footerY, reading, footerHeight);
            return new Result(limits.availableWidth, limits.availableHeight, placed);
        }
    }

    /** 排列头部、分类与正文，低窗保留固定控件高度并按内容范围滚动。 */
    private static final class TemplateDocument extends Arrangement {
        private final ReadableSignal<Metrics> metrics;
        private final SceneNode toolbar, navigation, body, aside;

        TemplateDocument(ReadableSignal<Metrics> metrics, SceneNode toolbar, SceneNode navigation,
                SceneNode body, SceneNode aside) {
            this.metrics = metrics;
            this.toolbar = toolbar;
            this.navigation = navigation;
            this.body = body;
            this.aside = aside;
        }

        public List<ReadableSignal<?>> measureDependencies(SceneNode node) {
            return Collections.singletonList(metrics);
        }

        Result layout(Constraints limits, SceneChildMeasurer children) {
            Metrics m = metrics.get();
            int side = m.asideSpace(aside);
            int reading = Math.max(0, limits.availableWidth - m.bodyX - side);
            Constraints fullWidth = new Constraints(limits.availableWidth, Integer.MAX_VALUE);
            int toolbarHeight = children.measureChild(toolbar, fullWidth).height;
            int start = toolbarHeight + (m.compact ? m.sectionGap : m.sectionGap + m.gap);
            int navigationHeight = m.compact ? children.measureChild(navigation, fullWidth).height : 0;
            int bodyY = start + (m.compact ? navigationHeight + m.sectionGap : 0);
            int bodyHeight = Math.max(m.minBody, limits.availableHeight - bodyY);
            List<ChildPlacements.Entry> placed = new ArrayList<>();
            place(placed, toolbar, 0, 0, limits.availableWidth, toolbarHeight);
            if (!m.compact) {
                children.measureChild(navigation, new Constraints(m.rail, bodyHeight));
            }
            place(placed, navigation, 0, start, m.compact ? limits.availableWidth : m.rail,
                    m.compact ? navigationHeight : bodyHeight);
            children.measureChild(body, new Constraints(reading, bodyHeight));
            place(placed, body, m.bodyX, bodyY, reading, bodyHeight);
            if (side > 0) {
                int height = children.measureChild(aside, new Constraints(m.asideWidth, bodyHeight)).height;
                place(placed, aside, limits.availableWidth - m.asideWidth, bodyY, m.asideWidth, Math.min(height, bodyHeight));
            }
            return new Result(limits.availableWidth, Math.max(limits.availableHeight, bodyY + bodyHeight), placed);
        }
    }

}
