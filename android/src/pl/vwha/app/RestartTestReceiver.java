package pl.vwha.app;
import android.content.*;
import android.os.*;

/** Debug-only process-death test, callable only by the OS/authorised ADB shell. */
public class RestartTestReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent){
        if(!"pl.vwha.TEST_PROCESS_RESTART".equals(intent.getAction()) || (context.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)==0)return;
        new Handler(Looper.getMainLooper()).postDelayed(()->android.os.Process.killProcess(android.os.Process.myPid()),1000);
    }
}
