package club.heiqi.uilib.ui.settings;

import java.util.Collections;
import java.util.List;
import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.scene.control.*;
import club.heiqi.uilib.ui.scene.layout.*;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.paint.*;
import club.heiqi.uilib.ui.scene.runtime.NodeBinding;
import club.heiqi.uilib.ui.scene.motion.SceneMotion;
import club.heiqi.uilib.ui.scene.text.SceneTextMeasurer;

/** 仅保留主题缩略图；实际选中、焦点、按压和按钮绘制由 SceneAppearance 承担。 */
final class SettingsStyle {
    private SettingsStyle() {}

    static SceneNode themeChoice(SettingsUi ui, String label, boolean dark, Runnable choose) {
        ReadableSignal<Boolean> selected = () -> ui.model.theme().get().isDark() == dark;
        SceneNode preview =
                ui.stack(0)
                        .control(new ThemePreview(dark, selected, ui.scale))
                        .bind(
                                NodeBinding.value(
                                        () -> ui.px(ui.shortWindow.get() ? 50 : 90),
                                        (n, height) -> n.size(Size.fill(1), Size.fixed(height))));
        SceneNode mark =
                ui.icon(SceneIconButton.Symbol.CHECK)
                        .bind(NodeBinding.value(selected, SceneNode::visible));
        SceneNode caption = SceneAppearance.row(0)
                .add(ui.text(label, 13, false).size(Size.fill(1), Size.natural()))
                .add(mark);
        SceneNode content = ui.stack(8, 4).add(preview).add(caption);
        return ui.action(() -> label, content, choose, SceneAppearance.Role.ENTRY, selected)
                .size(Size.fill(1), Size.natural())
                .bind(
                        SceneMotion.translateY(
                                () -> selected.get() ? -(float) ui.px(2) : 0f, ui.motion.spatial));
    }

    private static final class ThemePreview implements SceneControl {
        private final SceneAppearance.Palette colors;
        private final ReadableSignal<Boolean> selected;
        private final ReadableSignal<Float> scale;

        ThemePreview(boolean dark, ReadableSignal<Boolean> selected, ReadableSignal<Float> scale) {
            colors = new SceneAppearance.Palette(dark);
            this.selected = selected;
            this.scale = scale;
        }

        public List<ReadableSignal<?>> paintDependencies(SceneNode n) {
            return java.util.Arrays.asList(selected, scale);
        }

        public MeasuredSize measure(SceneNode n, Constraints c, SceneTextMeasurer text) {
            return new MeasuredSize(c.availableWidth, c.availableHeight);
        }

        public ChildPlacements arrange(SceneNode n, LayoutBox b, SceneChildMeasurer children) {
            return new ChildPlacements(Collections.emptyList());
        }

        private LayoutBox bounds, clip;
        private List<PaintCommand> commands = Collections.emptyList();
        private boolean active;
        private int radius;

        @Override public void preparePaint(SceneNode node, SceneGeometryView geometry, SceneTextMeasurer text, long revision) {
            SceneGeometryView.Entry entry = geometry.get(node);
            int nextRadius = Math.round(SceneAppearance.CONTROL_RADIUS * scale.get());
            if (bounds == entry.box && clip == entry.clip && active == selected.get() && radius == nextRadius) return;
            bounds = entry.box;
            clip = entry.clip;
            active = selected.get();
            radius = nextRadius;
            PaintPlanBuilder plan = new PaintPlanBuilder();
            drawPreview(plan);
            commands = plan.build().commands();
        }

        @Override public void paint(SceneNode node, SceneGeometryView geometry, PaintPlanBuilder paint) {
            for (int i = 0; i < commands.size(); i++) paint.add(commands.get(i));
        }

        /** 小样只用目标主题本身的颜色，示意导航、标题、字段和主操作的真实层级。 */
        private void drawPreview(PaintPlanBuilder plan) {
            int w = bounds.width;
            int h = bounds.height;
            int edge = active ? Math.max(1, radius / 4) : 1;
            ScenePaintShapes.rounded(plan, bounds, clip, active ? colors.text : colors.border, radius);
            rect(plan, edge, edge, w - edge * 2, h - edge * 2, colors.background, radius - edge);
            int unit = Math.min(w / 18, h / 10);
            if (unit <= edge) return;

            int rail = w / 4;
            int line = unit / 2;
            rect(plan, unit, unit, rail, h - unit * 2, colors.surface, line);
            rect(plan, unit * 2, unit * 2, rail / 2, line, colors.text, line);
            rect(plan, unit * 2, unit * 4, rail - unit * 2, line, colors.border, line);
            rect(plan, unit * 2, unit * 6, rail / 2, line, colors.border, line);

            int start = rail + unit * 3;
            int body = w - start - unit * 2;
            rect(plan, start, unit * 2, body / 3, unit, colors.text, line);
            rect(plan, start, unit * 4, body * 3 / 4, line, colors.muted, line);
            rect(plan, start, unit * 5, body / 2, line, colors.border, line);
            rect(plan, start, h - unit * 3, body / 4, unit * 2, colors.primary, line);
        }

        private void rect(PaintPlanBuilder plan, int x, int y, int width, int height, int color, int rounding) {
            if (width <= 0 || height <= 0) return;
            LayoutBox box = new LayoutBox(bounds.x + x, bounds.y + y, width, height);
            ScenePaintShapes.rounded(plan, box, clip, color, rounding);
        }
    }
}
