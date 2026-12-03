package pl.vwha.app;

import android.app.*;
import android.content.*;
import android.os.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.io.*;
import java.security.SecureRandom;
import pl.vwha.PhoneBridge;

public class BridgeService extends Service {
    public static volatile String status="Uruchamianie";
    private static volatile Thread worker;
    private PowerManager.WakeLock cpu;
    public static void start(Context context){context.startForegroundService(new Intent(context,BridgeService.class));}
    public static void prepare(Context context) throws Exception {
        File token=new File(context.getFilesDir(),"token");
        if(!token.exists()){
            byte[] random=new byte[32];new SecureRandom().nextBytes(random);StringBuilder text=new StringBuilder();
            for(byte b:random)text.append(String.format("%02x",b));
            Files.write(token.toPath(),text.toString().getBytes(StandardCharsets.UTF_8));
        }
        try(InputStream in=context.getAssets().open("dashboard.html")){Files.copy(in,new File(context.getFilesDir(),"dashboard.html").toPath(),StandardCopyOption.REPLACE_EXISTING);}
    }
    @Override public void onCreate(){
        super.onCreate();
        NotificationManager manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("bridge","Most VW do Home Assistant",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
        Notification notification=new Notification.Builder(this,"bridge").setContentTitle("vwHA — most działa")
            .setContentText("Lokalne API Home Assistant · port 8129").setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentIntent(open).setOngoing(true).build();
        startForeground(1,notification);
        Watchdog.arm(this);
        cpu=((PowerManager)getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"vwha:bridge");
        cpu.acquire();
        synchronized(BridgeService.class){
            if(worker==null || !worker.isAlive()){
                worker=new Thread(()->{
                    try{prepare(this);PhoneBridge.backend=new NativeBackend(this);status="API działa na porcie 8129";
                        PhoneBridge.main(new String[]{new File(getFilesDir(),"token").getAbsolutePath(),"8129"});
                    }catch(Exception e){status="Błąd startu: "+e.getClass().getSimpleName();}
                },"vwha-http");worker.start();
            }
        }
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){return START_STICKY;}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onDestroy(){if(cpu!=null && cpu.isHeld())cpu.release();super.onDestroy();}
}
