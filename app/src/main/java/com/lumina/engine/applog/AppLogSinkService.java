package com.lumina.engine.applog;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

import com.lumina.engine.runtime.applog.AppLogProtocol;

/**
 * Exported Binder service that receives log frames from an exported debug game. The game is signed with a
 * different key, so a signature permission can't gate it; the sink only renders frames while a project Logcat
 * console is open in this editor.
 */
public class AppLogSinkService extends Service {

    private final Binder binder = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == AppLogProtocol.TXN_SUBMIT) {
                data.enforceInterface(AppLogProtocol.BINDER_DESCRIPTOR);
                String[] frames = data.createStringArray();
                AppLogSinkRegistry.Sink sink = AppLogSinkRegistry.active();
                if (sink != null && frames != null && frames.length > 0) sink.onAppLogFrames(frames);
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }
}
