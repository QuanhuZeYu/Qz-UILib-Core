package club.heiqi.uilib.ui.scene.control;

/** 标准主题与现代外观共用的中性色阶。只保存色值，字体、密度和动效仍由当前主题决定。 */
final class SceneColors {
    static final SceneColors LIGHT = new SceneColors(false);
    static final SceneColors DARK = new SceneColors(true);
    static final SceneColors WORKBENCH_LIGHT = new SceneColors(false, true);
    static final SceneColors WORKBENCH_DARK = new SceneColors(true, true);

    final int background, surface, border, text, muted, accent, error;
    final int hover, selected, pressed, primaryHover;
    final int primary, onPrimary, primaryPressed;

    private SceneColors(boolean dark) {
        this(dark, false);
    }

    private SceneColors(boolean dark, boolean workbench) {
        if (workbench) {
            background = dark ? 0xff202328 : 0xffe6e9ee;
            surface = dark ? 0xff2c3037 : 0xfff8f9fb;
            border = dark ? 0xff484e58 : 0xffc2c9d2;
            text = dark ? 0xffedf0f5 : 0xff20262f;
            muted = dark ? 0xffb1bac8 : 0xff515d6b;
            accent = dark ? 0xff9ecbff : 0xff134f90;
            error = dark ? 0xffffa196 : 0xffa6282f;
            hover = dark ? 0xff3d434e : 0xffdce2e9;
            selected = dark ? 0xff314e70 : 0xffccdef6;
            pressed = dark ? 0xff3a5371 : 0xffb7d2ef;
            primary = dark ? 0xff94c2fa : 0xff245e9e;
            primaryHover = dark ? 0xffafd6ff : 0xff194d89;
            primaryPressed = dark ? 0xff78aae4 : 0xff133d70;
            onPrimary = dark ? 0xff102238 : 0xffffffff;
            return;
        }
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
        primary = text;
        onPrimary = background;
        primaryPressed = accent;
    }
}
