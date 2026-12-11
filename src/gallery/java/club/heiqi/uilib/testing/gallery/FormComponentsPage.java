package club.heiqi.uilib.testing.gallery;

import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.reactive.Signal;
import club.heiqi.uilib.ui.scene.control.*;
import club.heiqi.uilib.ui.scene.edit.SceneEditState;
import club.heiqi.uilib.ui.scene.host.ScenePageContext;
import club.heiqi.uilib.ui.scene.input.SceneKey;
import club.heiqi.uilib.ui.scene.input.SceneShortcut;
import club.heiqi.uilib.ui.scene.layout.SceneLayouts;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.runtime.NodeBinding;
import club.heiqi.uilib.ui.settings.SettingsFields;
import club.heiqi.uilib.ui.settings.SettingsStringList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

final class FormComponentsPage {
    private FormComponentsPage() {}

    static SceneNode create(ScenePageContext p, ReadableSignal<SceneTheme> theme, Runnable back, GalleryCompositeLabels labels) {
        ComponentExamples e =
                new ComponentExamples(p, theme, "表单与搜索", "标签、说明、校验结果与附属动作使用同一公共字段组合。", back);
        SceneEditState name = new SceneEditState(p.domain(), "");
        Signal<String> accepted = p.domain().signal("尚未提交");
        SceneNode editor =
                SceneTextField.create(
                        p,
                        name,
                        theme,
                        () -> false,
                        submission -> {
                            String value = submission.text.trim();
                            if (value.isEmpty()) name.reject(submission, "请填写名称后再提交。");
                            else if (name.accept(submission, value)) accepted.set(value);
                        },
                        SceneTextField.SubmitPolicy.CONFIRM,
                        () -> "输入名称后按 Enter",
                        false);
        SceneNode reset =
                e.style.action(
                        "恢复示例", null, () -> name.reset("示例项目"), SceneAppearance.Role.OUTLINE);
        e.section(
                "表单字段",
                "提交空白名称会显示错误，错误保留在原编辑状态中。",
                SceneField.create(
                        p,
                        theme,
                        () ->
                                new SceneField.Labels(
                                        "项目名称",
                                        "名称会在确认时去掉首尾空白。",
                                        name.snapshot().get().error == null
                                                ? ""
                                                : name.snapshot().get().error),
                        new SceneField.Content(e.style.field(editor), editor, reset)),
                e.style.label(() -> "已接受：" + accepted.get(), 1, true));
        Signal<Boolean> automatic = p.domain().signal(true);
        SceneNode toggle = SceneSwitch.create(p, automatic, () -> "自动保存", theme, automatic::set);
        e.section(
                "自适应设置行",
                "宽窗口并列说明与控件，空间不足时自然堆叠。",
                SceneField.create(
                        p,
                        theme,
                        () -> new SceneField.Labels("自动保存", "保存策略由业务选择；组件只组合说明与开关。", "", true),
                        toggle));
        SceneEditState query = new SceneEditState(p.domain(), "");
        Signal<String> filter = p.domain().signal("");
        SceneSearchField.View search =
                SceneSearchField.create(
                        p,
                        query,
                        theme,
                        s -> {
                            if (query.accept(s, s.text)) filter.set(s.text);
                        },
                        SceneTextField.SubmitPolicy.INPUT,
                        () -> "搜索示例内容",
                        labels.clearSearch,
                        () -> {
                            query.reset("");
                            filter.set("");
                        });
        e.section(
                "搜索框",
                "输入立即更新结果；清空发布同一查询意图。使用 Primary+F 聚焦搜索。",
                search.node,
                e.style.label(
                        () -> filter.get().isEmpty() ? "全部示例内容" : "搜索结果：" + filter.get(),
                        1,
                        false));
        orderedStrings(p, theme, e);
        colors(p, theme, e);
        e.root.bind(
                NodeBinding.shortcuts(
                        SceneShortcut.Scope.PAGE, SceneShortcut.primary(SceneKey.F, search.focus)));
        return e.root;
    }

    private static void colors(ScenePageContext page, ReadableSignal<SceneTheme> theme, ComponentExamples e) {
        Signal<String> raw = page.domain().signal("#3B82F6");
        Signal<Integer> preview = page.domain().signal(null);
        SettingsFields fields = new SettingsFields(page, theme);
        SceneNode sample = e.style.card(SceneAppearance.column(8)
                .add(e.style.label(() -> "局部样例：拾色中实时预览，取消撤下覆盖。", 1, false))
                .add(new SceneNode().size(club.heiqi.uilib.ui.scene.layout.Size.fill(1),
                        club.heiqi.uilib.ui.scene.layout.Size.fixed(48))
                        .bind(NodeBinding.value(() -> {
                            if (preview.get() != null) return 0xff000000 | preview.get();
                            try {
                                return 0xff000000 | club.heiqi.uilib.ui.settings.SettingsColors.parseRgb(raw.get());
                            } catch (IllegalArgumentException failure) {
                                return 0;
                            }
                        }, SceneNode::background))));
        e.section("色相环与三角拾色器",
                "打开色块，使用真实三角板和 HEX/RGB/HSV 输入；灰黑保留 hue。确认才写草稿，松开与取消都不保存。",
                fields.color(() -> "样例颜色", () -> "非法 HEX 保留原文，原色与工作色独立。",
                        raw, raw::set, () -> true, () -> {
                            try {
                                club.heiqi.uilib.ui.settings.SettingsColors.parseRgb(raw.get());
                                return "";
                            } catch (IllegalArgumentException failure) {
                                return "HEX 尚未有效。";
                            }
                        }, preview::set),
                sample,
                SceneLayouts.wrap(8)
                        .add(e.style.action("外部重置", null, () -> raw.set("#3B82F6"), SceneAppearance.Role.OUTLINE))
                        .add(e.style.action("设为灰色", null, () -> raw.set("#808080"), SceneAppearance.Role.OUTLINE))
                        .add(e.style.action("设为黑色", null, () -> raw.set("#000000"), SceneAppearance.Role.OUTLINE))
                        .add(e.style.action("保留非法草稿", null, () -> raw.set("#12"), SceneAppearance.Role.OUTLINE)),
                e.style.label(() -> "外部草稿：" + raw.get(), .9f, true));
    }

    private static void orderedStrings(ScenePageContext page, ReadableSignal<SceneTheme> theme, ComponentExamples e) {
        Signal<List<String>> values = page.domain().signal(Arrays.asList("第一项", "重复项", "重复项", "第四项", "第五项"));
        Signal<Boolean> accepting = page.domain().signal(true);
        Signal<String> error = page.domain().signal("");
        SettingsFields fields = new SettingsFields(page, theme);
        SettingsStringList list = new SettingsStringList(page, values, next -> {
            if (accepting.get()) {
                values.set(next);
                error.set("");
            } else {
                error.set("业务拒绝本次更改，列表继续显示来源值。");
            }
        }).theme(theme).title(() -> "有序条目").pageSize(3).error(error)
                .rowError(index -> values.get().get(index).isEmpty() ? "条目尚未完成，可继续编辑。" : "");
        SceneNode actions = SceneLayouts.wrap(8)
                .add(e.style.action("替换外部来源", null, () -> {
                    values.set(Arrays.asList("外部第一项", "重复项", "重复项", "外部第四项", "外部第五项"));
                    error.set("");
                }, SceneAppearance.Role.OUTLINE))
                .add(e.style.action("清空列表", null, () -> {
                    values.set(Collections.emptyList());
                    error.set("");
                }, SceneAppearance.Role.OUTLINE))
                .add(e.style.action(() -> "定位第五项", null,
                        SceneCommand.of(() -> values.get().size() >= 5, () -> list.reveal(4)),
                        SceneAppearance.Role.GHOST));
        e.section("受控有序文本列表",
                "每页只准备三行；重复文本各有身份。编辑、排序和增删都向业务递交完整候选；关闭接受后立即回显原值。",
                fields.toggle(() -> "接受编辑", () -> "关闭后仍可操作，用于观察业务拒绝和草稿回显。",
                        accepting, () -> true, () -> ""),
                list.create(), actions,
                fields.readOnlyText(() -> "当前来源（可复制）", () -> "只读字段保留选择、复制和键盘浏览。",
                        () -> String.join("；", values.get()), () -> true, () -> ""));
    }
}
