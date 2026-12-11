package club.heiqi.uilib.ui.scene.control;

import java.util.Locale;
import java.util.regex.Pattern;

/** sRGB 编码通道上的拾色计算；与 coloredPath 的非预乘插值约定一致。 */
final class SceneColorMath {
    private static final Pattern HEX = Pattern.compile("#?[0-9a-fA-F]{6}");

    private SceneColorMath() {}

    static Integer parse(String text) {
        if (text == null || !HEX.matcher(text).matches()) return null;
        return Integer.parseInt(text.charAt(0) == '#' ? text.substring(1) : text, 16);
    }

    static String hex(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb & 0xffffff);
    }

    static double clamp(double value) {
        return Math.max(0, Math.min(1, value));
    }

    static double hue(double value) {
        return (value % 360 + 360) % 360;
    }

    static int rgb(double hue, double saturation, double value) {
        double h = hue(hue) / 60;
        double chroma = clamp(saturation) * clamp(value);
        double secondary = chroma * (1 - Math.abs(h % 2 - 1));
        double base = clamp(value) - chroma;
        double red = 0, green = 0, blue = 0;
        switch ((int) h) {
            case 0:
                red = chroma;
                green = secondary;
                break;
            case 1:
                red = secondary;
                green = chroma;
                break;
            case 2:
                green = chroma;
                blue = secondary;
                break;
            case 3:
                green = secondary;
                blue = chroma;
                break;
            case 4:
                red = secondary;
                blue = chroma;
                break;
            default:
                red = chroma;
                blue = secondary;
                break;
        }
        int r = (int) Math.round((red + base) * 255);
        int g = (int) Math.round((green + base) * 255);
        int b = (int) Math.round((blue + base) * 255);
        return r << 16 | g << 8 | b;
    }

    static double[] hsv(int rgb, double previousHue, double previousSaturation) {
        double r = (rgb >> 16 & 255) / 255d;
        double g = (rgb >> 8 & 255) / 255d;
        double b = (rgb & 255) / 255d;
        double maximum = Math.max(r, Math.max(g, b));
        double delta = maximum - Math.min(r, Math.min(g, b));
        double h = previousHue;
        if (delta > 0) {
            if (maximum == r) h = 60 * ((g - b) / delta % 6);
            else if (maximum == g) h = 60 * ((b - r) / delta + 2);
            else h = 60 * ((r - g) / delta + 4);
        }
        double saturation = maximum == 0 ? previousSaturation : delta / maximum;
        return new double[] {hue(h), saturation, maximum};
    }

    /** 返回纯色、白、黑的重心权重；三角外取最近边，不作矩形截断。 */
    static double[] triangle(double x, double y, double[] vertices) {
        double ax = vertices[0], ay = vertices[1];
        double bx = vertices[2], by = vertices[3];
        double cx = vertices[4], cy = vertices[5];
        double denominator = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy);
        if (denominator == 0) return new double[] {0, 0, 1};
        double a = ((by - cy) * (x - cx) + (cx - bx) * (y - cy)) / denominator;
        double b = ((cy - ay) * (x - cx) + (ax - cx) * (y - cy)) / denominator;
        double c = 1 - a - b;
        if (a >= 0 && b >= 0 && c >= 0) return new double[] {a, b, c};
        double best = Double.POSITIVE_INFINITY;
        double[] result = new double[3];
        for (int edge = 0; edge < 3; edge++) {
            int next = (edge + 1) % 3;
            double ex = vertices[edge * 2], ey = vertices[edge * 2 + 1];
            double dx = vertices[next * 2] - ex, dy = vertices[next * 2 + 1] - ey;
            double length = dx * dx + dy * dy;
            double t = length == 0 ? 0 : clamp(((x - ex) * dx + (y - ey) * dy) / length);
            double distanceX = ex + t * dx - x, distanceY = ey + t * dy - y;
            double distance = distanceX * distanceX + distanceY * distanceY;
            if (distance < best) {
                best = distance;
                result = new double[3];
                result[edge] = 1 - t;
                result[next] = t;
            }
        }
        return result;
    }
}
