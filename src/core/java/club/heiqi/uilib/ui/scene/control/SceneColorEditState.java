package club.heiqi.uilib.ui.scene.control;

import club.heiqi.uilib.ui.reactive.ReadableSignal;
import club.heiqi.uilib.ui.reactive.ReactiveDomain;
import club.heiqi.uilib.ui.reactive.Signal;
import java.math.BigDecimal;
import java.util.Objects;

/** 独立颜色草稿；RGB 是输出值，HSV 保留灰黑处无法由 RGB 反求的编辑意图。 */
public final class SceneColorEditState {
    public enum Channel { RED, GREEN, BLUE, HUE, SATURATION, VALUE }

    public static final class Snapshot {
        public final int rgb;
        public final double hue, saturation, value;
        public final String hex;
        public final boolean hexValid;
        private final String[] channels;
        private final boolean[] valid;

        private Snapshot(int rgb, double hue, double saturation, double value, String hex,
                boolean hexValid, String[] channels, boolean[] valid) {
            this.rgb = rgb;
            this.hue = hue;
            this.saturation = saturation;
            this.value = value;
            this.hex = hex;
            this.hexValid = hexValid;
            this.channels = channels;
            this.valid = valid;
        }

        public String text(Channel channel) { return channels[channel.ordinal()]; }
        public boolean valid(Channel channel) { return valid[channel.ordinal()]; }
        public boolean valid() {
            if (!hexValid) return false;
            for (boolean accepted : valid) if (!accepted) return false;
            return true;
        }
    }

    private final Signal<Snapshot> value;
    private final ReadableSignal<Snapshot> view;

    public SceneColorEditState(ReactiveDomain domain, String initial) {
        Objects.requireNonNull(domain, "domain").checkWrite();
        value = domain.signal(canonical(0, 1, 1));
        view = value::get;
        reset(initial);
    }

    public ReadableSignal<Snapshot> snapshot() { return view; }

    /** 原文可非法；重开时不把灰色或黑色中的 hue 记忆清零。 */
    public void reset(String raw) {
        Objects.requireNonNull(raw, "raw");
        Snapshot previous = value.get();
        Integer rgb = SceneColorMath.parse(raw);
        Snapshot next = rgb == null ? canonical(previous.hue, previous.saturation, previous.value)
                : fromRgb(rgb, previous);
        value.set(new Snapshot(next.rgb, next.hue, next.saturation, next.value, raw, rgb != null,
                next.channels, next.valid));
    }

    public void editHex(String raw) {
        Objects.requireNonNull(raw, "raw");
        Snapshot previous = value.get();
        Integer rgb = SceneColorMath.parse(raw);
        Snapshot next = rgb == null ? previous : retainInvalid(fromRgb(rgb, previous), previous);
        value.set(new Snapshot(next.rgb, next.hue, next.saturation, next.value, raw, rgb != null,
                next.channels, next.valid));
    }

    public void edit(Channel channel, String raw) {
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(raw, "raw");
        Snapshot previous = value.get();
        double number;
        try {
            number = Double.parseDouble(raw);
        } catch (NumberFormatException failure) {
            number = Double.NaN;
        }
        int ordinal = channel.ordinal();
        double maximum = ordinal < 3 ? 255 : channel == Channel.HUE ? 360 : 100;
        boolean accepted = !raw.isEmpty() && raw.equals(raw.trim()) && Double.isFinite(number)
                && number >= 0 && number <= maximum && (ordinal >= 3 || number == Math.rint(number));
        Snapshot next = previous;
        if (accepted) {
            if (ordinal < 3) {
                int shift = (2 - ordinal) * 8;
                int rgb = previous.rgb & ~(255 << shift) | (int) number << shift;
                next = fromRgb(rgb, previous);
            } else {
                double h = channel == Channel.HUE ? number : previous.hue;
                double s = channel == Channel.SATURATION ? number / 100 : previous.saturation;
                double v = channel == Channel.VALUE ? number / 100 : previous.value;
                next = canonical(h, s, v);
            }
            next = retainInvalid(next, previous);
        }
        String[] texts = next.channels.clone();
        boolean[] valid = next.valid.clone();
        texts[ordinal] = raw;
        valid[ordinal] = accepted;
        value.set(new Snapshot(next.rgb, next.hue, next.saturation, next.value, next.hex, next.hexValid, texts, valid));
    }

    /** 板、环或预设是一次明确选色，替换所有尚未完成的文字投影。 */
    public void hsv(double hue, double saturation, double brightness) {
        if (!Double.isFinite(hue) || !Double.isFinite(saturation) || !Double.isFinite(brightness))
            throw new IllegalArgumentException("颜色通道必须有限");
        value.set(canonical(hue, SceneColorMath.clamp(saturation), SceneColorMath.clamp(brightness)));
    }

    public void rgb(int rgb) {
        if (rgb < 0 || rgb > 0xffffff) throw new IllegalArgumentException("RGB 超出范围");
        value.set(fromRgb(rgb, value.get()));
    }

    /** 只恢复本编辑器的手势起点，不修改业务权威或提交基线。 */
    public void restore(Snapshot snapshot) { value.set(Objects.requireNonNull(snapshot)); }

    private static Snapshot fromRgb(int rgb, Snapshot previous) {
        double[] hsv = SceneColorMath.hsv(rgb, previous.hue, previous.saturation);
        return canonical(hsv[0], hsv[1], hsv[2]);
    }

    private static Snapshot canonical(double hue, double saturation, double brightness) {
        double h = SceneColorMath.hue(hue);
        int rgb = SceneColorMath.rgb(h, saturation, brightness);
        String[] channels = {Integer.toString(rgb >> 16 & 255), Integer.toString(rgb >> 8 & 255),
                Integer.toString(rgb & 255), decimal(h), decimal(saturation * 100), decimal(brightness * 100)};
        return new Snapshot(rgb, h, saturation, brightness, SceneColorMath.hex(rgb), true, channels,
                new boolean[] {true, true, true, true, true, true});
    }

    private static Snapshot retainInvalid(Snapshot next, Snapshot previous) {
        String[] channels = next.channels.clone();
        boolean[] valid = next.valid.clone();
        for (int i = 0; i < valid.length; i++) {
            if (!previous.valid[i]) {
                channels[i] = previous.channels[i];
                valid[i] = false;
            }
        }
        return new Snapshot(next.rgb, next.hue, next.saturation, next.value,
                previous.hexValid ? next.hex : previous.hex, previous.hexValid, channels, valid);
    }

    private static String decimal(double number) {
        return BigDecimal.valueOf(Math.round(number * 100d) / 100d).stripTrailingZeros().toPlainString();
    }
}
