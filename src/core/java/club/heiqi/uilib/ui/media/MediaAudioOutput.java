package club.heiqi.uilib.ui.media;

import java.util.Objects;

/** 本代实际打开的输出端。混音采样率与提交格式不代表硬件最终位深。 */
public final class MediaAudioOutput {
    public static final MediaAudioOutput UNKNOWN = new MediaAudioOutput("", 0, "", false);
    public final String device, resampler;
    public final int mixerRate;
    public final boolean floatingPoint;

    public MediaAudioOutput(String device, int mixerRate, String resampler, boolean floatingPoint) {
        this.device = Objects.requireNonNull(device, "device");
        this.mixerRate = mixerRate;
        this.resampler = Objects.requireNonNull(resampler, "resampler");
        this.floatingPoint = floatingPoint;
    }
}
