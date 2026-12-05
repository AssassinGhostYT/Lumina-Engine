package com.lumina.engine.runtime.applog;

/**
 * Wire contract between an exported debug game and the editor's log sink service.
 *
 * <p>The game hosts {@link IdeLogBridgeProvider}, which starts {@link IdeLogBridge} at process creation. The
 * bridge resolves the editor's exported {@link #SINK_ACTION} service over Binder and submits batches of
 * tab-separated frames through {@link #TXN_SUBMIT}. Binder is used because a normal app cannot read another
 * package's logcat and SELinux blocks local sockets between untrusted apps.
 *
 * <p>Frames:
 * <pre>
 *   H \t version \t package \t pid \t token
 *   L \t timestampMs \t pid \t tid \t level \t tag \t message
 * </pre>
 * The message is the remainder after the sixth tab and may contain tabs and newlines.
 */
public final class AppLogProtocol {

    /** Intent action the editor's exported log-sink service is resolvable by. */
    public static final String SINK_ACTION = "com.lumina.engine.applog.SINK";
    /** Interface token written into the submit transaction's Parcel. */
    public static final String BINDER_DESCRIPTOR = "com.lumina.engine.applog.IAppLogSink";
    /** Submit transaction code: a batch of wire payloads as a String[]. */
    public static final int TXN_SUBMIT = 1;
    /** Wire protocol version, bumped on any framing change. */
    public static final int VERSION = 1;

    private AppLogProtocol() {
    }
}
