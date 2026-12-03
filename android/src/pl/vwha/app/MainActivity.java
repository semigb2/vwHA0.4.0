package pl.vwha.app;

import android.app.*;
import android.content.*;
import android.os.*;
import android.provider.Settings;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.net.*;

public class MainActivity extends Activity {
    private TextView status;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable update=new Runnable(){public void run(){renderStatus();handler.postDelayed(this,2000);}};
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        try{BridgeService.prepare(this);}catch(Exception e){throw new RuntimeException(e);}
        // Only a one-time installer file is accepted; no exported intent can rotate the token.
        File pending=new File(getFilesDir(),"import-token");
        if(pending.exists())try{
            String token=new String(Files.readAllBytes(pending.toPath()),StandardCharsets.UTF_8).trim();
            if(token.matches("[a-fA-F0-9]{64}"))Files.write(new File(getFilesDir(),"token").toPath(),token.getBytes(StandardCharsets.UTF_8));
            pending.delete();
        }catch(Exception ignored){}
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(1);layout.setPadding(35,45,35,35);
        ScrollView scroll=new ScrollView(this);scroll.addView(layout);setContentView(scroll);
        TextView title=new TextView(this);title.setText("vwHA Most 0.4.3");title.setTextSize(28);layout.addView(title);
        status=new TextView(this);status.setTextSize(18);layout.addView(status);
        button(layout,"Uruchom most",()->BridgeService.start(this));
        button(layout,"Włącz dostępność vwHA",()->startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        button(layout,"Zezwól na pracę bez oszczędzania baterii",()->startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:"+getPackageName()))));
        button(layout,"Pokaż token",()->{
            try{String token=new String(Files.readAllBytes(new File(getFilesDir(),"token").toPath()),StandardCharsets.UTF_8);
                new AlertDialog.Builder(this).setTitle("Token API — zachowaj prywatnie").setMessage(token)
                    .setPositiveButton("Kopiuj",(d,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("vwHA API",token)))
                    .setNegativeButton("Zamknij",null).show();
            }catch(Exception ignored){}
        });
        button(layout,"Otwórz Volkswagen",()->{
            Intent app=getPackageManager().getLaunchIntentForPackage("com.volkswagen.weconnect");if(app!=null)startActivity(app);
        });
        TextView info=new TextView(this);info.setText("Autostart po uruchomieniu Androida jest włączony.\n\nJednorazowo włącz usługę dostępności vwHA. Na Xiaomi włącz także autostart aplikacji i ustaw baterię: Bez ograniczeń.\n\nPo restarcie odblokuj telefon, jeśli używasz PIN-u. Most nie omija blokady ekranu. Po poleceniu Wymuś zatrzymanie otwórz tę aplikację ponownie.");info.setTextSize(16);layout.addView(info);
        BridgeService.start(this);handler.post(update);
    }
    private void button(LinearLayout layout,String label,Runnable action){Button b=new Button(this);b.setText(label);b.setOnClickListener(v->action.run());layout.addView(b);}
    private void renderStatus(){
        String ip="brak Wi‑Fi";
        try{for(NetworkInterface nic:Collections.list(NetworkInterface.getNetworkInterfaces()))for(InetAddress addr:Collections.list(nic.getInetAddresses()))if(addr instanceof Inet4Address && !addr.isLoopbackAddress())ip=addr.getHostAddress();}catch(Exception ignored){}
        status.setText(BridgeService.status+"\nDostępność: "+(VwAccessibility.instance==null?"wyłączona":"aktywna")+"\nPanel: http://"+ip+":8129/");
    }
    @Override public void onDestroy(){handler.removeCallbacks(update);super.onDestroy();}
}
