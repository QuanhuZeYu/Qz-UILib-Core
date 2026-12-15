package club.heiqi.uilib.ui.scene.control;

import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.scene.layout.LayoutBox;
import club.heiqi.uilib.ui.scene.layout.SceneGeometryView;
import club.heiqi.uilib.ui.scene.layout.Size;
import club.heiqi.uilib.ui.scene.motion.MotionSpec;
import club.heiqi.uilib.ui.scene.motion.SceneMotion;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.paint.PaintCommand;
import club.heiqi.uilib.ui.scene.paint.PaintPlanBuilder;
import club.heiqi.uilib.ui.scene.runtime.NodeBinding;
import club.heiqi.uilib.ui.scene.semantics.SceneSemantics;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** 数值只影响绘制与语义，不用子节点的尺寸变化触发布局。 */
final class SceneProgressBar extends SceneAppearance.Flow {
    private final ReadableSignal<String> name;
    private final ReadableSignal<Integer> percent;
    private int indicator;

    private SceneProgressBar(ReadableSignal<String> name, ReadableSignal<Integer> percent) {
        this.name = Objects.requireNonNull(name, "进度名称");
        this.percent = Objects.requireNonNull(percent, "百分比");
    }

    static SceneNode create(ReadableSignal<SceneAppearance.Palette> colors,
            ReadableSignal<String> name, ReadableSignal<Integer> percent) {
        SceneProgressBar bar = new SceneProgressBar(name, percent);
        SceneNode node = SceneAppearance.column(0).control(bar);
        ReadableSignal<MotionSpec> feedback = () -> node.feedbackMotion() != null
                ? node.feedbackMotion() : colors.get().source.feedbackMotion;
        return node.bind(NodeBinding.value(
                        () -> Math.max(3, Math.round(colors.get().source.textStyle.logicalEm) / 3),
                        (self, height) -> self.size(Size.fill(1), Size.fixed(height))))
                .bind(SceneMotion.background(() -> colors.get().border, feedback))
                .bind(SceneMotion.color(() -> colors.get().primary, feedback, "progress.indicator", (self, color) -> {
                    bar.indicator = color;
                    self.runtime().invalidatePaint(self);
                }));
    }

    private int value() {
        return Math.max(0, Math.min(100, percent.get()));
    }

    @Override
    public SceneSemantics semantics(SceneNode node) {
        return SceneSemantics.builder(SceneSemantics.Role.PROGRESS_BAR)
                .name(name.get()).readOnly(true).range(0, 100, value()).build();
    }

    @Override
    public List<ReadableSignal<?>> paintDependencies(SceneNode node) {
        return Collections.singletonList(percent);
    }

    @Override
    public void paint(SceneNode node, SceneGeometryView geometry, PaintPlanBuilder paint) {
        SceneGeometryView.Entry entry = geometry.get(node);
        if (entry == null) return;
        LayoutBox box = entry.box;
        paint.add(PaintCommand.rect(box, entry.clip, node.background()));
        int width = (int) ((long) box.width * value() / 100);
        if (width > 0) {
            LayoutBox fill = new LayoutBox(box.x, box.y, width, box.height);
            paint.add(PaintCommand.rect(fill, entry.clip, indicator));
        }
    }
}
