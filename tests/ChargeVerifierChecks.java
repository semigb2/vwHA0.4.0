package pl.vwha;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.json.JSONObject;

/** Deterministic delayed/stale/pending save regressions. No taps or car requests. */
public class ChargeVerifierChecks {
    static int checks;
    static void check(boolean ok){checks++;if(!ok)throw new AssertionError("Charge verifier check "+checks);}
    static Document xml(String inner) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(("<hierarchy>"+inner+"</hierarchy>").getBytes(StandardCharsets.UTF_8)));
    }
    static String node(String id,String text,boolean enabled,String clazz) {
        if(!id.contains(":"))id="com.volkswagen.weconnect:id/"+id;
        return "<node package='com.volkswagen.weconnect' resource-id='"+id+"' text='"+text+"' enabled='"+enabled+"' class='"+clazz+"' visible='true'/>";
    }
    static Document settings(int percent,boolean save,boolean progress) throws Exception {
        return xml(node("vwd_title","Ustawienia",true,"")+node("subtitle","Ładowanie do (50–100%)",true,"")
            +node("value",percent+"%",true,"")+node("vwd_save_button","Zapisz",save,"")
            +(progress?node("vwd_progress_text","Synchronizacja",true,"android.widget.ProgressBar"):""));
    }
    static abstract class Screens implements ChargeVerifier.Screens {
        long clock;int reopens;
        public long now(){return clock;}
        public void pause(long millis){clock+=millis;}
        public Document reopen(Document current) throws Exception {reopens++;return capture();}
    }
    public static void main(String[] args) throws Exception {
        Screens delayed=new Screens(){public Document capture() throws Exception {
            if(clock<3000)return settings(100,true,true);
            return settings(clock<12000?90:100,false,false);
        }};
        JSONObject result=ChargeVerifier.verify(100,delayed);
        check(result.getString("status").equals("app_confirmed"));
        check(delayed.clock>=12000);
        check(result.getInt("observed_percent")==100 && delayed.reopens>0);
        check(!Controls.pendingSave(settings(100,false,false)));

        Screens mismatch=new Screens(){public Document capture() throws Exception{return settings(90,false,false);}};
        result=ChargeVerifier.verify(100,mismatch);
        check(result.getString("status").equals("unknown"));
        check(result.getString("error").equals("save_sent_limit_not_confirmed"));
        check(result.getInt("requested_percent")==100 && result.getInt("observed_percent")==90);
        check(mismatch.clock>=45000 && mismatch.reopens<=3);

        Screens reverted=new Screens(){public Document capture() throws Exception{return settings(reopens==0?100:90,false,false);}};
        result=ChargeVerifier.verify(100,reverted);
        check(result.getString("status").equals("unknown"));
        check(result.getInt("observed_percent")==90);

        Screens pending=new Screens(){public Document capture() throws Exception{return settings(100,true,false);}};
        result=ChargeVerifier.verify(100,pending);
        check(result.getString("status").equals("unknown"));
        check(result.getBoolean("save_still_pending"));
        check(pending.reopens==0);

        Screens loading=new Screens(){public Document capture() throws Exception{return settings(100,false,true);}};
        result=ChargeVerifier.verify(100,loading);
        check(result.getString("status").equals("unknown") && loading.reopens==0);

        Screens popup=new Screens(){public Document capture() throws Exception {
            return xml(node("android:id/alertTitle","Większe zużycie energii",true,"")+node("android:id/button1","OK",true,""));
        }};
        result=ChargeVerifier.verify(100,popup);
        check(result.getString("error").equals("energy_warning_requires_attention"));
        check(popup.reopens==0);
        check(result.getBoolean("submitted"));
        System.out.println("Charge verification checks passed: "+checks);
    }
}
