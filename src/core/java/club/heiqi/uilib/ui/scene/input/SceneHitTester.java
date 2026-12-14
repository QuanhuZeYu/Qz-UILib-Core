package club.heiqi.uilib.ui.scene.input;

import java.util.List;
import club.heiqi.uilib.ui.scene.control.SceneLayer;
import club.heiqi.uilib.ui.scene.layout.SceneGeometryView;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.runtime.SceneRuntime;

/** 按同代几何逆绘制序查找，子节点按自身区域与祖先裁剪核验。 */
public final class SceneHitTester {
    public SceneNode hit(SceneRuntime runtime, SceneGeometryView geometry, int x, int y) {
        Target target = target(runtime, geometry, x, y);
        return target == null ? null : target.node;
    }

    public SceneNode passive(SceneRuntime runtime, SceneGeometryView geometry, int x, int y) {
        return passiveTargets(runtime, geometry, x, y, node -> false).control;
    }
    /** 在一次正式查询中分别投影控件提示与祖先区域兴趣。 */
    public static final class PassiveTargets {
        public final SceneNode control, within;
        PassiveTargets(SceneNode control, SceneNode within) { this.control = control; this.within = within; }
    }
    public PassiveTargets passiveTargets(SceneRuntime runtime, SceneGeometryView geometry, int x, int y,
            java.util.function.Predicate<SceneNode> interested) {
        SceneNode within = null;
        List<SceneGeometryView.Entry> entries = geometry.ordered();
        for (int i = entries.size() - 1; i >= 0; i--) {
            SceneGeometryView.Entry entry = entries.get(i);
            if (!geometry.contains(entry.node, x, y)
                    || !runtime.interactive(entry.node)) continue;
            boolean control = entry.node.clickAction() != null
                    || entry.node.control() != null && entry.node.control().passiveHover();
            if (within == null && (control || interested.test(entry.node))) within = entry.node;
            if (control) return new PassiveTargets(entry.node, within);
        }
        return new PassiveTargets(null, within);
    }

    public static final class Target {
        public final SceneNode node;
        public final Object identity;

        Target(SceneNode node, Object identity) {
            this.node = node;
            this.identity = identity;
        }
    }

    /** 内部目标与普通 click 共用绘制序、有效范围及裁剪。 */
    public Target target(SceneRuntime runtime, SceneGeometryView geometry, int x, int y) {
        List<SceneGeometryView.Entry> entries = geometry.ordered();
        for (int i = entries.size() - 1; i >= 0; i--) {
            SceneGeometryView.Entry entry = entries.get(i);
            if (entry.node.control() == null && entry.node.clickAction() == null) continue;
            // 内部目标可伸出控件外盒，只以真实裁剪和交互资格过滤。
            if (!geometry.clipContains(entry.node, x, y) || !runtime.interactive(entry.node)) continue;
            Object internal =
                    entry.node.control() == null
                            ? null
                            : entry.node.control().pointerTarget(entry.node, geometry.asControl(entry.node),
                                    (int) Math.round(geometry.mapX(entry.node, x, y)), (int) Math.round(geometry.mapY(entry.node, x, y)));
            if (internal != null) return new Target(entry.node, internal);
            if (entry.node.clickAction() != null && geometry.contains(entry.node, x, y))
                return new Target(entry.node, entry.node);
        }
        return null;
    }

    public SceneNode hitScroll(SceneRuntime runtime, SceneGeometryView geometry, int x, int y) {
        List<SceneGeometryView.Entry> entries = geometry.ordered();
        for (int i = entries.size() - 1; i >= 0; i--) {
            SceneGeometryView.Entry entry = entries.get(i);
            SceneNode boundary = geometry.layerBoundary(entry.node);
            // 普通滚轮候选原本就要求命中外盒；层内仍按精确形状向上找滚动宿主。
            if (boundary == null && !entry.box.contains(x, y)) continue;
            if (!geometry.contains(entry.node, x, y) || !runtime.interactive(entry.node)) continue;
            if (boundary != null) {
                for (SceneNode node = entry.node; node != null; node = node.parent()) {
                    if (scrollTarget(node)) return node;
                    if (node == boundary) break;
                }
                // 局部参与只让实际滚动目标形成边界；默认交互层保留整区隔离。
                if (geometry.layerPolicy(boundary).participation == SceneLayer.Participation.INTERACTIVE) return null;
                continue;
            }
            if (scrollTarget(entry.node)) return entry.node;
        }
        return null;
    }

    private static boolean scrollTarget(SceneNode node) {
        return node.scrollable() || node.scrollAction() != null
                || node.control() != null && node.control().scrollableContent();
    }
}
