package pl.vwha.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.*;
import android.os.SystemClock;

/** An OS-owned, inexact alarm survives ordinary app process death. */
public class Watchdog extends BroadcastReceiver {
    private static PendingIntent alarm(Context context){
        return PendingIntent.getBroadcast(context,19,new Intent(context,Watchdog.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    }
    public static void arm(Context context){
        AlarmManager manager=(AlarmManager)context.getSystemService(Context.ALARM_SERVICE);
        manager.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP,SystemClock.elapsedRealtime()+60000,60000,alarm(context));
    }
    @Override public void onReceive(Context context,Intent intent){
        try{BridgeService.start(context);}catch(RuntimeException refused){BridgeService.status="Android zablokował wznowienie. Włącz autostart i baterię Bez ograniczeń.";}
    }
}
