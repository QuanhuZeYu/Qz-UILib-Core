package club.heiqi.uilib.ui.media.spi;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** core 所有的不可变交错 PCM；sink 在 queue 返回前接管数据或明确返回背压。 */
public final class MediaPcm {
    public enum Format {
        SIGNED16(Short.BYTES), FLOAT32(Float.BYTES);

        public final int bytes;

        Format(int bytes) {
            this.bytes = bytes;
        }

        long duration(int sampleRate, int channels, int length) {
            if (sampleRate < 1 || channels < 1 || channels > 2 || length % (channels * bytes) != 0) {
                throw new IllegalArgumentException("无效 PCM");
            }
            return (long) (length / (channels * bytes)) * 1_000_000_000L / sampleRate;
        }
    }

    public final long generation, presentationNanos, durationNanos;
    public final int sampleRate, channels;
    public final Format format;
    private final byte[] bytes;

    public MediaPcm(long generation, long pts, int sampleRate, int channels, ByteBuffer data) {
        this(generation, pts, sampleRate, channels, Format.SIGNED16, data);
    }

    public MediaPcm(long generation, long pts, int sampleRate, int channels, Format format, ByteBuffer data) {
        durationNanos = format.duration(sampleRate, channels, data.remaining());
        this.generation = generation;
        this.presentationNanos = pts;
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.format = format;
        bytes = new byte[data.remaining()];
        data.duplicate().get(bytes);
    }

    public ByteBuffer samples() {
        return ByteBuffer.wrap(bytes).asReadOnlyBuffer().order(ByteOrder.nativeOrder());
    }

    public int bytes() {
        return bytes.length;
    }
}
