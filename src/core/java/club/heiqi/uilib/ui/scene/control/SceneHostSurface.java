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
import club.heiqi.uilib.ui.scene.paint.PaintCommand;
import club.heiqi.uilib.ui.scene.paint.PaintPlanBuilder;
import club.heiqi.uilib.ui.scene.surface.HostSurfaceContent;
import club.heiqi.uilib.ui.scene.text.SceneTextMeasurer;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** 宿主内容使用原布局、裁剪及输入树；绘制只发布封闭命令。 */
public final class SceneHostSurface {
    private SceneHostSurface() {}

    public static SceneNode create(ScenePageContext page, ReadableSignal<HostSurfaceContent> content) {
        Objects.requireNonNull(page, "页面").domain().checkWrite();
        return new SceneNode().control(new Control(Objects.requireNonNull(content, "宿主内容来源")))
                .size(Size.fill(1), Size.fill(1));
    }

    private static final class Control implements SceneControl {
        private final ReadableSignal<HostSurfaceContent> content;

        private Control(ReadableSignal<HostSurfaceContent> content) {
            this.content = content;
        }

        @Override public List<ReadableSignal<?>> paintDependencies(SceneNode node) {
            return Collections.singletonList(content);
        }

        @Override public MeasuredSize measure(SceneNode node, Constraints constraints, SceneTextMeasurer text) {
            return new MeasuredSize(0, 0);
        }

        @Override public ChildPlacements arrange(SceneNode node, LayoutBox box, SceneChildMeasurer children) {
            return new ChildPlacements(Collections.emptyList());
        }

        @Override public void paint(SceneNode node, SceneGeometryView geometry, PaintPlanBuilder target) {
            SceneGeometryView.Entry entry = geometry.get(node);
            if (entry != null && entry.box.width > 0 && entry.box.height > 0) {
                target.add(PaintCommand.hostSurface(entry.box, entry.clip,
                        Objects.requireNonNull(content.get(), "宿主内容值")));
            }
        }
    }
}
