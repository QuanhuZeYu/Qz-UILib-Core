package club.heiqi.uilib.ui.media.spi;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** decoder 借出的单项数据，只在下次 read/seek/close 前有效。core 必须在该边界前复制。 */
public final class MediaDecoded {
    public static final MediaDecoded YIELD = new MediaDecoded(false, 0, 0, 0, 0, 0, 0, null, ByteBuffer.allocate(0));
    public final boolean video;
    public final long presentationNanos, durationNanos;
    public final int width, height, sampleRate, channels;
    public final MediaPcm.Format format;
    public final ByteBuffer data;

    private MediaDecoded(boolean video, long pts, long duration, int width, int height,
            int sampleRate, int channels, MediaPcm.Format format, ByteBuffer data) {
        this.video = video;
        this.presentationNanos = pts;
        this.durationNanos = duration;
        this.width = width;
        this.height = height;
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.format = format;
        this.data = data.asReadOnlyBuffer().order(ByteOrder.nativeOrder());
    }

    public static MediaDecoded video(long pts, long duration, int width, int height, ByteBuffer rgba) {
        return new MediaDecoded(true, pts, duration, width, height, 0, 0, null, rgba);
    }

    public static MediaDecoded audio(long pts, int sampleRate, int channels, ByteBuffer pcm) {
        return audio(pts, sampleRate, channels, MediaPcm.Format.SIGNED16, pcm);
    }

    /** 单声道或立体声，按本机字节序交错存储。 */
    public static MediaDecoded audio(long pts, int sampleRate, int channels, MediaPcm.Format format, ByteBuffer pcm) {
        long duration = format.duration(sampleRate, channels, pcm.remaining());
        return new MediaDecoded(false, pts, duration, 0, 0, sampleRate, channels, format, pcm);
    }
}
