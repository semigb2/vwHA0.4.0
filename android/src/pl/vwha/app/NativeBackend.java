package pl.vwha.app;

import android.content.Context;
import android.content.Intent;
import android.app.KeyguardManager;
import android.os.Build;
import java.util.regex.*;
import org.json.JSONObject;
import org.w3c.dom.Document;
import pl.vwha.DeviceBackend;

public class NativeBackend implements DeviceBackend {
    private final Context context;
    public NativeBackend(Context context){this.context=context;}
    public boolean ready(){return VwAccessibility.instance!=null;}
    public boolean reopenApp() throws Exception {
        if(!ready() || ((KeyguardManager)context.getSystemService(Context.KEYGUARD_SERVICE)).isKeyguardLocked())return false;
        Intent launch=context.getPackageManager().getLaunchIntentForPackage("com.volkswagen.weconnect");
        if(launch==null)return false;
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK);
        context.startActivity(launch);Thread.sleep(2000);return true;
    }
    public String screenshot(java.nio.file.Path destination) throws Exception {
        if(!ready())return "accessibility_not_ready";
        if(((KeyguardManager)context.getSystemService(Context.KEYGUARD_SERVICE)).isKeyguardLocked())return "phone_locked";
        return VwAccessibility.instance.screenshot(destination);
    }
    public boolean prepareRead() throws Exception {
        if(!ready() || ((KeyguardManager)context.getSystemService(Context.KEYGUARD_SERVICE)).isKeyguardLocked())return false;
        Document doc=capture();
        boolean vw=false;
        if(doc!=null){org.w3c.dom.NodeList list=doc.getElementsByTagName("node");for(int i=0;i<list.getLength();i++)if("com.volkswagen.weconnect".equals(((org.w3c.dom.Element)list.item(i)).getAttribute("package"))){vw=true;break;}}
        if(!vw){execute("monkey -p com.volkswagen.weconnect -c android.intent.category.LAUNCHER 1");Thread.sleep(1500);}
        return true;
    }
    public String appVersion(){try{return context.getPackageManager().getPackageInfo("com.volkswagen.weconnect",0).versionName;}catch(Exception e){return "unknown";}}
    public Document capture() throws Exception {
        KeyguardManager keyguard=(KeyguardManager)context.getSystemService(Context.KEYGUARD_SERVICE);
        if(keyguard.isKeyguardLocked() || !ready())return null;
        return VwAccessibility.instance.capture();
    }
    public JSONObject execute(String command) throws Exception {
        String out="",error="";int rc=0;
        Matcher tap=Pattern.compile("input tap (\\d+) (\\d+)").matcher(command);
        Matcher swipe=Pattern.compile("input swipe (\\d+) (\\d+) (\\d+) (\\d+) (\\d+)").matcher(command);
        if(command.equals("getprop ro.build.version.release"))out=Build.VERSION.RELEASE;
        else if(command.startsWith("monkey -p com.volkswagen.weconnect ")){
            Intent launch=context.getPackageManager().getLaunchIntentForPackage("com.volkswagen.weconnect");
            if(launch==null){rc=1;error="vw_app_not_installed";}
            else{launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);context.startActivity(launch);}
        }else if(!ready()){rc=1;error="enable_accessibility_service";}
        else if(tap.matches()){
            if(!VwAccessibility.instance.gesture(Integer.parseInt(tap.group(1)),Integer.parseInt(tap.group(2)),Integer.parseInt(tap.group(1)),Integer.parseInt(tap.group(2)),70)){rc=1;error="gesture_failed";}
        }else if(swipe.matches()){
            if(!VwAccessibility.instance.gesture(Integer.parseInt(swipe.group(1)),Integer.parseInt(swipe.group(2)),Integer.parseInt(swipe.group(3)),Integer.parseInt(swipe.group(4)),Long.parseLong(swipe.group(5)))){rc=1;error="gesture_failed";}
        }else{rc=126;error="shell_disabled_in_native_app";}
        return new JSONObject().put("stdout",out).put("stderr",error).put("rc",rc);
    }
}
