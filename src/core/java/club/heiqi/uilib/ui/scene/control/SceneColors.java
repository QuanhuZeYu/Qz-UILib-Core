package club.heiqi.uilib.ui.scene.control;

/** 标准主题与现代外观共用的中性色阶。只保存色值，字体、密度和动效仍由当前主题决定。 */
final class SceneColors {
    static final SceneColors LIGHT = new SceneColors(false);
    static final SceneColors DARK = new SceneColors(true);

    final int background, surface, border, text, muted, accent, error;
    final int hover, selected, pressed, primaryHover;

    private SceneColors(boolean dark) {
        background = dark ? 0xff09090b : 0xffffffff;
        surface = dark ? 0xff18181b : 0xfff4f4f5;
        border = dark ? 0xff323237 : 0xffdcdce1;
        text = dark ? 0xfffafafa : 0xff18181b;
        muted = dark ? 0xffa9a9b3 : 0xff666670;
        accent = dark ? 0xffd4d4d8 : 0xff52525b;
        error = dark ? 0xffff8585 : 0xffc5222a;
        hover = dark ? 0xff222226 : 0xfff1f1f4;
        selected = dark ? 0xff303036 : 0xffe6e6eb;
        pressed = dark ? 0xff3f3f46 : 0xffd4d4d8;
        primaryHover = dark ? 0xffe4e4e7 : 0xff3f3f46;
    }
}
