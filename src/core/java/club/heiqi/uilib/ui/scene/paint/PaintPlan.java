package club.heiqi.uilib.ui.scene.paint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PaintPlan {
    private final List<PaintCommand> commands;

    PaintPlan(List<PaintCommand> commands) {
        this.commands = commands.size() == 1
                ? Collections.singletonList(commands.get(0))
                : Collections.unmodifiableList(new ArrayList<>(commands));
    }

    public List<PaintCommand> commands() {
        return commands;
    }

    /** 外层仿射只组合一次；同一映射还覆盖备用片段与延后overlay的主图身份。 */
    public PaintPlan transformed(club.heiqi.uilib.ui.scene.geometry.SceneTransform transform,club.heiqi.uilib.ui.scene.geometry.SceneClipRegion clip){
        return transformation(transform,clip).apply(this);
    }
    public static Transformation transformation(club.heiqi.uilib.ui.scene.geometry.SceneTransform transform,club.heiqi.uilib.ui.scene.geometry.SceneClipRegion clip){
        return new Transformation(java.util.Objects.requireNonNull(transform),java.util.Objects.requireNonNull(clip));
    }
    public static final class Transformation {
        private final club.heiqi.uilib.ui.scene.geometry.SceneTransform transform;
        private final club.heiqi.uilib.ui.scene.geometry.SceneClipRegion clip;
        private final java.util.Map<PaintCommand, PaintCommand> mapped = new java.util.IdentityHashMap<>(2);
        private Transformation(club.heiqi.uilib.ui.scene.geometry.SceneTransform transform,club.heiqi.uilib.ui.scene.geometry.SceneClipRegion clip){this.transform=transform;this.clip=clip;}
        public PaintPlan apply(PaintPlan plan){return plan.transformed(transform,clip,mapped);}
    }
    PaintPlan transformed(club.heiqi.uilib.ui.scene.geometry.SceneTransform transform,club.heiqi.uilib.ui.scene.geometry.SceneClipRegion clip,java.util.Map<PaintCommand,PaintCommand> mapped){
        if(transform.identity()&&clip.unbounded()){boolean marked=true;for(PaintCommand command:commands)if(!command.sceneGeometry){marked=false;break;}if(marked)return this;}
        if (commands.isEmpty()) return this;
        List<PaintCommand> result = new ArrayList<>(commands.size());
        for (PaintCommand command : commands) result.add(command.withGeometry(transform, clip, mapped));
        return new PaintPlan(result);
    }

    /** 不可变呈现片段复用原资源与分支身份；只改变坐标、裁剪和合法 alpha。 */
    public PaintPlan presented(int dx, int dy, float opacity, club.heiqi.uilib.ui.scene.layout.LayoutBox clip) {
        if (!Float.isFinite(opacity) || opacity < 0 || opacity > 1) throw new IllegalArgumentException("片段透明度须在0到1之间");
        return presentation(dx, dy, opacity, clip).apply(this);
    }
    /** 同次呈现的所有值片段共用封闭对象映射，IMAGE分支指向实际发出的命令。 */
    public static Presentation presentation(int dx, int dy, float opacity, club.heiqi.uilib.ui.scene.layout.LayoutBox clip) {
        if (!Float.isFinite(opacity) || opacity < 0 || opacity > 1) throw new IllegalArgumentException("片段透明度须在0到1之间");
        if (dx == 0 && dy == 0 && opacity == 1 && clip == null) return Presentation.UNCHANGED;
        return new Presentation(dx, dy, opacity, clip);
    }
    public static final class Presentation {
        // 无变换时连分支身份也不变，不创建逐命令映射。
        private static final Presentation UNCHANGED = new Presentation(0, 0, 1, null);
        private final int dx, dy;
        private final float opacity;
        private final club.heiqi.uilib.ui.scene.layout.LayoutBox clip;
        private final java.util.Map<PaintCommand, PaintCommand> mapped = new java.util.IdentityHashMap<>(2);
        private Presentation(int dx, int dy, float opacity, club.heiqi.uilib.ui.scene.layout.LayoutBox clip) {
            this.dx = dx; this.dy = dy; this.opacity = opacity; this.clip = clip;
        }
        public PaintPlan apply(PaintPlan plan) {
            return this == UNCHANGED ? java.util.Objects.requireNonNull(plan) : plan.presented(dx, dy, opacity, clip, mapped);
        }
    }
    PaintPlan presented(int dx, int dy, float opacity, club.heiqi.uilib.ui.scene.layout.LayoutBox clip,
            java.util.Map<PaintCommand, PaintCommand> mapped) {
        if (dx == 0 && dy == 0 && opacity == 1 && clip == null) return this;
        if (commands.isEmpty()) return this;
        List<PaintCommand> result = new ArrayList<>(commands.size());
        for (PaintCommand command : commands) result.add(command.presented(dx, dy, opacity, clip, mapped));
        return new PaintPlan(result);
    }

    /** 唯一资源优先序：本层所有主命令及readyOverlay闭包先取得预算，pending/failed只进入下一层。
     * 字体需求与图像 pin/upload 共用这些值片段层，分支选择留给回放。
     * 同一片段引用只在最早可达层处理一次；资源owner仍按GlyphKey/内容identity去重。
     */
    public List<List<PaintCommand>> resourceLayers() {
        // branchSource只参与回放选择，不引入额外资源。
        if (!hasResourceBranches())
            return commands.isEmpty() ? Collections.emptyList() : Collections.singletonList(commands);

        List<List<PaintCommand>> layers = new ArrayList<>();
        java.util.Set<PaintPlan> visited =
                Collections.newSetFromMap(new java.util.IdentityHashMap<PaintPlan, Boolean>());
        List<PaintPlan> segments = new ArrayList<>();
        segments.add(this);
        while (!segments.isEmpty()) {
            List<PaintCommand> layer = new ArrayList<>();
            List<PaintPlan> next = new ArrayList<>();
            // readyOverlay追加到当前队列：所有根主命令在前，所有成功覆盖层在备用之前。
            for (int i = 0; i < segments.size(); i++) {
                PaintPlan segment = segments.get(i);
                if (!visited.add(segment)) continue;
                layer.addAll(segment.commands);
                for (PaintCommand command : segment.commands) {
                    if (command.readyOverlay != null) segments.add(command.readyOverlay);
                    if (command.pendingPaint != null) next.add(command.pendingPaint);
                    if (command.failedPaint != null && command.failedPaint != command.pendingPaint)
                        next.add(command.failedPaint);
                }
            }
            if (!layer.isEmpty()) layers.add(Collections.unmodifiableList(layer));
            segments = next;
        }
        return Collections.unmodifiableList(layers);
    }

    private boolean hasResourceBranches() {
        for (int i = 0; i < commands.size(); i++) {
            PaintCommand command = commands.get(i);
            if (command.readyOverlay != null || command.pendingPaint != null || command.failedPaint != null) return true;
        }
        return false;
    }

    public void visitResources(java.util.function.Consumer<PaintCommand> visitor) {
        for (List<PaintCommand> layer : resourceLayers())
            for (PaintCommand command : layer) visitor.accept(command);
    }

    public List<PaintCommand> resourceCommands() {
        List<List<PaintCommand>> layers = resourceLayers();
        if (layers.isEmpty()) return Collections.emptyList();
        if (layers.size() == 1) return layers.get(0);
        List<PaintCommand> resources = new ArrayList<>();
        for (List<PaintCommand> layer : layers) resources.addAll(layer);
        return Collections.unmodifiableList(resources);
    }
}
