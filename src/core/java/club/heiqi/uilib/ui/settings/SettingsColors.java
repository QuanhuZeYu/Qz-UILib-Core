package club.heiqi.uilib.ui.settings;

import java.util.Locale;
import java.util.regex.Pattern;

/** RGB 草稿的共同格式边界；持久化类型与提交仍由业务决定。 */
public final class SettingsColors {
    private static final Pattern RGB = Pattern.compile("#?[0-9a-fA-F]{6}");

    private SettingsColors() {}

    /** 仅接受可选 # 前缀的六位 ASCII HEX，不接受 alpha、短格式或空白。 */
    public static int parseRgb(String raw) {
        if (raw == null || !RGB.matcher(raw).matches()) {
            throw new IllegalArgumentException("RGB 颜色须使用 #RRGGBB 或 RRGGBB 六位十六进制格式");
        }
        return Integer.parseInt(raw.charAt(0) == '#' ? raw.substring(1) : raw, 16);
    }

    /** 将不含 alpha 的 RGB 数值显示为大写 #RRGGBB。 */
    public static String formatRgb(int rgb) {
        if (rgb < 0 || rgb > 0xffffff) {
            throw new IllegalArgumentException("RGB 数值必须位于 0x000000 至 0xFFFFFF");
        }
        return String.format(Locale.ROOT, "#%06X", rgb);
    }
}
