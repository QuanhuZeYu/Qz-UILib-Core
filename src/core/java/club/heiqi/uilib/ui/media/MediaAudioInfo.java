package club.heiqi.uilib.ui.media;

import java.util.Objects;

/** 源音轨事实，和解码后的 PCM、设备混音规格无关。未报告的数值为 0，码率单位为 bit/s。 */
public final class MediaAudioInfo {
    public static final MediaAudioInfo UNKNOWN = new MediaAudioInfo("", 0, 0, 0, 0, false);
    public final String codec;
    public final int sampleRate, channels, bitsPerSample;
    public final long bitRate;
    public final boolean lossless;

    public MediaAudioInfo(String codec, int sampleRate, int channels, int bitsPerSample,
                          long bitRate, boolean lossless) {
        this.codec = Objects.requireNonNull(codec, "codec");
        if (sampleRate < 0 || channels < 0 || bitsPerSample < 0 || bitRate < 0) {
            throw new IllegalArgumentException("音轨规格不能为负");
        }
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.bitsPerSample = bitsPerSample;
        this.bitRate = bitRate;
        this.lossless = lossless;
    }
}
