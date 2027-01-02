package org.telegram.utils.recorder.audio;

import org.telegram.messenger.FileLog;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Solegram: ready samples (the voice effects) written as a voice message with Telegram's own encoder. */
public final class SolegramOpusWriter {

    private static final int SAMPLE_RATE = 48000, FRAME_SAMPLES = 960;

    private SolegramOpusWriter() {
    }

    /** 48 kHz mono samples into {@code path}; false when the file could not be written. Off the UI thread. */
    public static boolean write(String path, short[] pcm, int length) {
        AudioRecorderNative encoder = null;
        try {
            encoder = AudioRecorderNative.create(new File(path), SAMPLE_RATE, null, 0, 0);
            if (encoder == null) {
                return false;
            }
            final ByteBuffer frame = ByteBuffer.allocateDirect(FRAME_SAMPLES * 2).order(ByteOrder.nativeOrder());
            for (int at = 0; at < length; at += FRAME_SAMPLES) {
                final int n = Math.min(FRAME_SAMPLES, length - at);
                frame.clear();
                for (int i = 0; i < n; i++) {
                    frame.putShort(pcm[at + i]);
                }
                frame.flip();
                if (encoder.writeFrame(frame, n * 2) == 0) {
                    return false;
                }
            }
            return encoder.finish();
        } catch (Throwable e) {
            FileLog.e(e);
            return false;
        } finally {
            if (encoder != null) {
                encoder.recycle(); // nothing after finish()
            }
        }
    }
}
