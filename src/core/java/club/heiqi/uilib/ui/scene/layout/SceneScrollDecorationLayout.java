package club.heiqi.uilib.ui.scene.layout;

import club.heiqi.uilib.ui.scene.node.SceneNode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** 内容定位完成后将原生条插入宿主子树末尾；唯一Entry同时供绘制和命中。 */
final class SceneScrollDecorationLayout {
    private SceneScrollDecorationLayout() {}
    static List<SceneGeometryView.Entry> project(List<SceneGeometryView.Entry> content, LayoutBox viewport) {
        // 只跟踪有装饰的宿主。原生条仍读取加条前的完整几何，并在所属子树之后插入。
        SceneGeometryView facts = null;
        List<SceneGeometryView.Entry> result = null;
        ArrayDeque<SceneGeometryView.Entry> open = new ArrayDeque<>();
        for (int i = 0; i < content.size(); i++) {
            SceneGeometryView.Entry entry = content.get(i);
            while (!open.isEmpty() && !within(entry.node, open.peek().node)) {
                append(open.pop(), facts, result);
            }
            if (entry.node.runtime() != null && !entry.node.runtime().scrollDecorations(entry.node).isEmpty()) {
                if (facts == null) {
                    facts = new SceneGeometry(content, viewport);
                    result = new ArrayList<>(content.size() + 2);
                    result.addAll(content.subList(0, i));
                }
                open.push(entry);
            }
            if (result != null) result.add(entry);
        }
        if (result == null) return content;
        while (!open.isEmpty()) append(open.pop(), facts, result);
        return result;
    }
    private static void append(SceneGeometryView.Entry host, SceneGeometryView facts, List<SceneGeometryView.Entry> entries) {
        for (SceneNode bar : host.node.runtime().scrollDecorations(host.node)) {
            LayoutBox box = bar.control().placeScrollDecoration(bar, facts.asControl(host.node));
            entries.add(new SceneGeometryView.Entry(bar, box, null, null).projected(host.transform, host.worldClip.intersect(club.heiqi.uilib.ui.scene.geometry.SceneClipRegion.rectangle(host.layoutBox).transformed(host.transform))));
        }
    }
    private static boolean within(SceneNode node, SceneNode ancestor) {
        for (SceneNode cursor = node; cursor != null; cursor = cursor.parent()) if (cursor == ancestor) return true;
        return false;
    }
}
