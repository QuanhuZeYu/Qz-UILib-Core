package club.heiqi.uilib.ui.media.spi;

public final class MediaAudioPosition {
    public final long positionNanos, sampledNanos, outputLatencyNanos, queuedBytes, queuedNanos, queuedEndNanos;
    public final int queuedBuffers;
    public final boolean playing;
    private final double rate;

    public MediaAudioPosition(long positionNanos, long sampledNanos, long latency, long bytes, long nanos,
            long endNanos, int buffers, boolean playing) {
        this(positionNanos, sampledNanos, latency, bytes, nanos, endNanos, buffers, playing, 1.0);
    }

    public MediaAudioPosition(long positionNanos, long sampledNanos, long latency, long bytes, long nanos,
            long endNanos, int buffers, boolean playing, double rate) {
        this.rate = rate;
        this.positionNanos=positionNanos; this.sampledNanos=sampledNanos; this.outputLatencyNanos=latency;
        this.queuedBytes=bytes; this.queuedNanos=nanos; this.queuedEndNanos=endNanos;
        this.queuedBuffers=buffers; this.playing=playing;
    }
    public long at(long nanos) {
        long value = positionNanos + (playing ? Math.round((nanos - sampledNanos) * rate) : 0);
        return Math.max(0, Math.min(queuedEndNanos, value));
    }
}
