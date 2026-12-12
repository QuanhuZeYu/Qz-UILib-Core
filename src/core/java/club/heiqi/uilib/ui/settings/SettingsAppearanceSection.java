package club.heiqi.uilib.ui.settings;

import java.util.Collections;
import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.scene.control.*;
import club.heiqi.uilib.ui.scene.edit.SceneEditState;
import club.heiqi.uilib.ui.scene.layout.Size;
import club.heiqi.uilib.ui.scene.node.SceneNode;
import club.heiqi.uilib.ui.scene.runtime.NodeBinding;
import club.heiqi.uilib.ui.scene.text.TextStyle;

/** 外观只呈现字段；候选编辑由字体编辑器承担，样本永远读取真实生效字体。 */
final class SettingsAppearanceSection {
    private static final String SAMPLE = "每一种语言，都值得被认真呈现。\nGood typography makes a difference.";
    private final SettingsUi ui;
    private final Runnable manage;

    SettingsAppearanceSection(SettingsUi ui, Runnable manage) {
        this.ui = ui;
        this.manage = manage;
    }

    SceneNode build() {
        SceneNode choices = SceneGrid.create(ui.context,
                        () -> new SceneGrid.Policy(ui.px(152), ui.px(16), ui.px(12)))
                .add(SettingsStyle.themeChoice(ui, "浅色外观", false, () -> ui.model.setTheme(ThemeMode.LIGHT)))
                .add(SettingsStyle.themeChoice(ui, "深色外观", true, () -> ui.model.setTheme(ThemeMode.DARK)));
        SceneNode theme = ui.fields.row(() -> "界面主题",
                () -> "选择后在此页预览，应用后全局生效。", choices, () -> "");
        SceneNode summary = ui.stack(6)
                .add(ui.text(() -> {
                    if (ui.model.sources().get().isEmpty()) return "未配置字体候选";
                    String declaration = ui.model.sources().get().get(0).declaration();
                    return ui.sourceName(declaration) + (declaration.startsWith("builtin:") ? " · 内置" : " · 文件");
                }, 15, false))
                .add(ui.text(ui::sourceCounts, 12, true))
                .add(ui.motion.reveal(ui.text("字体来源草稿 · 应用后生效", 12, true),
                        () -> !ui.declarations().equals(ui.configuration.current().candidates())));
        SceneNode fonts = ui.fields.row(() -> "字体来源",
                () -> "按列表顺序查找字形，缺字时使用下一个来源。",
                new SceneField.Content(summary, summary,
                        ui.actions(ui.button("管理字体来源", manage, SceneAppearance.Role.OUTLINE))),
                ui.model.fontError(), false);
        return ui.section().add(theme).add(ui.line()).add(fonts).add(ui.line()).add(sample());
    }

    private SceneNode sample() {
        SceneEditState sample = new SceneEditState(ui.context.domain(), SAMPLE, SceneEditState.Mode.MULTI_LINE);
        ReadableSignal<SceneTheme> theme = () -> ui.colors.get().editorTheme().withTextStyle(
                new TextStyle("default", ui.colors.get().textStyle.size, ui.colors.get().text));
        SceneNode editor = SceneTextArea.create(ui.context, sample, theme, () -> false,
                        s -> sample.accept(s, s.text), SceneTextField.SubmitPolicy.CONFIRM,
                        () -> SceneTextArea.TabMode.NAVIGATE, false)
                .bind(NodeBinding.value(ui.scale,
                        (n, scale) -> n.size(Size.fill(1), Size.fixed(Math.round(88 * scale)))));
        SceneNode field = ui.field(editor),
                unavailable = ui.text("未配置生效字体来源，当前没有可用的文字样本。", 14, true);
        ui.context.own(field::destroy);
        ui.context.own(unavailable::destroy);
        SceneNode display = ui.stack(0).bind(NodeBinding.children(() -> Collections.singletonList(
                ui.configuration.current().candidates().isEmpty() ? unavailable : field)));
        return ui.fields.row(() -> "文字样本", () -> "用当前生效字体试写，样本文字不会保存。",
                new SceneField.Content(display, editor,
                        ui.actions(ui.button("重置", () -> sample.reset(SAMPLE), SceneAppearance.Role.GHOST))),
                () -> "", false);
    }
}
