package com.lumina.engine.runtime.applog;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ResolveInfo;
import android.os.IBinder;
import android.os.Parcel;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * In-process log bridge of an exported debug game. It forwards the game's own logs to the editor over Binder.
 * Started by {@link IdeLogBridgeProvider} before {@code Application.onCreate()}.
 *
 * <p>Sources: this process's own logcat (no READ_LOGS needed), {@code System.out}/{@code System.err}, project
 * {@code debug()} output via {@link #forward(String, String)}, and uncaught exceptions. Everything stays inside
 * the game process; a missing editor simply leaves the bridge unbound and the game unaffected.
 */
public final class IdeLogBridge {

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final String SELF_TAG = "IdeLogBridge";
    private static final String TAG_SYSTEM_OUT = "System.out";
    private static final String TAG_SYSTEM_ERR = "System.err";
    private static final String TAG_ANDROID_RUNTIME = "AndroidRuntime";

    private static final int QUEUE_CAPACITY = 4096;
    private static final int SUBMIT_BATCH_MAX = 256;
    private static final long BIND_WAIT_MS = 8000L;

    private static volatile boolean started = false;
    private static volatile IdeLogBridge instance;

    private final String packageName;
    private final int pid;
    private final String token;
    private final LinkedBlockingQueue<String> queue = new LinkedBlockingQueue<String>(QUEUE_CAPACITY);

    private Context appContext;
    private final Object bindLock = new Object();
    private volatile IBinder sink;

    private IdeLogBridge(String packageName, int pid, String token) {
        this.packageName = packageName;
        this.pid = pid;
        this.token = token;
    }

    /** Boots the bridge once per process. Safe to call repeatedly. */
    public static synchronized void start(Context context) {
        if (started) return;
        started = true;
        String pkg = context != null ? context.getPackageName() : "";
        String tok = System.getProperty("com.lumina.engine.applog.token", "");
        IdeLogBridge bridge = new IdeLogBridge(pkg != null ? pkg : "", android.os.Process.myPid(),
                tok != null ? tok : "");
        bridge.appContext = context != null ? context.getApplicationContext() : null;
        instance = bridge;
        bridge.launch();
    }

    /**
     * Forwards project output written by {@code StageImp.debug()} / script logs. No-op in the editor process
     * (the bridge is only started by the exported game's provider).
     */
    public static void forward(String tag, String message) {
        IdeLogBridge bridge = instance;
        if (bridge == null) return;
        try {
            bridge.log(System.currentTimeMillis(), android.os.Process.myTid(), levelOf(message), tag, message);
        } catch (Throwable ignored) {
        }
    }

    private static char levelOf(String message) {
        String s = message == null ? "" : message.toLowerCase(java.util.Locale.ROOT);
        if (s.contains("fatal") || s.contains("exception") || s.contains("error") || s.contains("failed")) return 'E';
        if (s.contains("warn")) return 'W';
        if (s.contains("debug")) return 'D';
        return 'I';
    }

    private void launch() {
        bindToEditor();
        Thread sender = new Thread(new Runnable() {
            @Override public void run() { runSender(); }
        }, "lumina-applog-sender");
        sender.setDaemon(true);
        sender.start();

        installUncaughtHandler();
        installStdioTees();
        startLogcatReader();
    }

    /** Resolve the editor's exported sink service by [SINK_ACTION] and bind to it. */
    private void bindToEditor() {
        if (appContext == null) return;
        try {
            Intent intent = new Intent(AppLogProtocol.SINK_ACTION);
            ResolveInfo ri = appContext.getPackageManager().resolveService(intent, 0);
            if (ri == null || ri.serviceInfo == null) return;
            intent.setComponent(new ComponentName(ri.serviceInfo.packageName, ri.serviceInfo.name));
            ServiceConnection conn = new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                    synchronized (bindLock) {
                        sink = binder;
                        bindLock.notifyAll();
                    }
                }

                @Override public void onServiceDisconnected(ComponentName name) {
                    synchronized (bindLock) {
                        sink = null;
                    }
                }
            };
            appContext.bindService(intent, conn, Context.BIND_AUTO_CREATE);
        } catch (Throwable ignored) {
        }
    }

    private void installUncaughtHandler() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    PrintStream ps = new PrintStream(bos, true, "UTF-8");
                    ps.print("FATAL EXCEPTION: " + t.getName() + "\n");
                    e.printStackTrace(ps);
                    ps.flush();
                    log(System.currentTimeMillis(), (int) t.getId(), 'E', TAG_ANDROID_RUNTIME,
                            new String(bos.toByteArray(), UTF8));
                } catch (Throwable ignored) {
                } finally {
                    if (previous != null) previous.uncaughtException(t, e);
                }
            }
        });
    }

    private void installStdioTees() {
        try {
            System.setOut(new PrintStream(new LineForwardingStream(System.out, 'I', TAG_SYSTEM_OUT), true));
            System.setErr(new PrintStream(new LineForwardingStream(System.err, 'W', TAG_SYSTEM_ERR), true));
        } catch (Throwable ignored) {
        }
    }

    private void startLogcatReader() {
        Thread t = new Thread(new Runnable() {
            @Override public void run() { runLogcat(); }
        }, "lumina-applog-logcat");
        t.setDaemon(true);
        t.start();
    }

    private void runLogcat() {
        Process proc = null;
        try {
            proc = new ProcessBuilder("logcat", "-v", "tag", "-T", "1")
                    .redirectErrorStream(true).start();
            BufferedReader reader = new BufferedReader(new InputStreamReader(proc.getInputStream(), UTF8));
            char lastLevel = 'I';
            String lastTag = "";
            String line;
            while ((line = reader.readLine()) != null) {
                char level = lastLevel;
                String tag = lastTag;
                String message = line;
                if (line.length() > 2 && line.charAt(1) == '/') {
                    int colon = line.indexOf(':', 2);
                    if (colon > 2) {
                        level = line.charAt(0);
                        tag = line.substring(2, colon).trim();
                        message = line.length() > colon + 2 ? line.substring(colon + 2) : "";
                    }
                }
                lastLevel = level;
                lastTag = tag;
                if (SELF_TAG.equals(tag) || TAG_SYSTEM_OUT.equals(tag) || TAG_SYSTEM_ERR.equals(tag)
                        || TAG_ANDROID_RUNTIME.equals(tag)) continue;
                log(System.currentTimeMillis(), pid, level, tag, message);
            }
        } catch (Throwable blocked) {
            log(System.currentTimeMillis(), pid, 'W', SELF_TAG,
                    "android.util.Log output can't be captured on this device; println/System.err, "
                            + "project debug output and crashes are still forwarded.");
        } finally {
            if (proc != null) try { proc.destroy(); } catch (Throwable ignored) {}
        }
    }

    private void log(long timestampMs, int tid, char level, String tag, String message) {
        String safeTag = tag == null ? "" : tag.replace('\t', ' ');
        String payload = "L\t" + timestampMs + "\t" + pid + "\t" + tid + "\t" + level + "\t" + safeTag + "\t"
                + (message == null ? "" : message);
        if (!queue.offer(payload)) {
            queue.poll();
            queue.offer(payload);
        }
    }

    private void runSender() {
        IBinder binder = awaitSink();
        if (binder == null) return;
        boolean helloSent = false;
        List<String> batch = new ArrayList<String>();
        while (true) {
            try {
                IBinder b = sink;
                if (b == null) {
                    b = awaitSink();
                    if (b == null) return;
                    helloSent = false;
                }
                if (!helloSent) {
                    submit(b, new String[]{hello()});
                    helloSent = true;
                }
                String first = queue.poll(30, TimeUnit.SECONDS);
                if (first == null) continue;
                batch.clear();
                batch.add(first);
                queue.drainTo(batch, SUBMIT_BATCH_MAX - 1);
                submit(b, batch.toArray(new String[batch.size()]));
            } catch (InterruptedException e) {
                return;
            } catch (Throwable t) {
                sink = null;
            }
        }
    }

    private IBinder awaitSink() {
        synchronized (bindLock) {
            long deadline = System.currentTimeMillis() + BIND_WAIT_MS;
            while (sink == null) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) return null;
                try {
                    bindLock.wait(remaining);
                } catch (InterruptedException e) {
                    return null;
                }
            }
            return sink;
        }
    }

    private String hello() {
        return "H\t" + AppLogProtocol.VERSION + "\t" + packageName + "\t" + pid + "\t" + token;
    }

    private void submit(IBinder binder, String[] frames) throws Exception {
        Parcel data = Parcel.obtain();
        try {
            data.writeInterfaceToken(AppLogProtocol.BINDER_DESCRIPTOR);
            data.writeStringArray(frames);
            binder.transact(AppLogProtocol.TXN_SUBMIT, data, null, IBinder.FLAG_ONEWAY);
        } finally {
            data.recycle();
        }
    }

    private final class LineForwardingStream extends OutputStream {
        private final OutputStream delegate;
        private final char level;
        private final String tag;
        private final ByteArrayOutputStream line = new ByteArrayOutputStream(128);

        LineForwardingStream(OutputStream delegate, char level, String tag) {
            this.delegate = delegate;
            this.level = level;
            this.tag = tag;
        }

        @Override public void write(int b) throws java.io.IOException {
            delegate.write(b);
            if (b == '\n') {
                flushLine();
            } else if (b != '\r') {
                line.write(b);
            }
        }

        @Override public void flush() throws java.io.IOException {
            delegate.flush();
        }

        private void flushLine() {
            if (line.size() == 0) return;
            String text = new String(line.toByteArray(), UTF8);
            line.reset();
            log(System.currentTimeMillis(), android.os.Process.myTid(), level, tag, text);
        }
    }
}
