package pl.vwha;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.json.*;
import org.w3c.dom.*;

/** One UI reopen per cycle; a failed retry defers automatic reads for 30 min. */
final class ReadRecovery {
    static final long WAIT_MS=30*60*1000;
    interface Operations {
        JSONObject read() throws Exception;
        Document current() throws Exception;
        boolean ready();
        boolean commandActive();
        boolean reopen() throws Exception;
        JSONObject diagnose(String phase,JSONObject result,Document doc) throws Exception;
        long now();
    }
    private final Path stateFile;
    private long nextAttempt;
    private String lastReason="read_failed";
    ReadRecovery(Path stateFile) throws Exception {
        this.stateFile=stateFile;
        if(stateFile!=null && Files.exists(stateFile)) {
            try {
                JSONObject state=new JSONObject(new String(Files.readAllBytes(stateFile),StandardCharsets.UTF_8));
                nextAttempt=state.optLong("next_attempt",0);lastReason=state.optString("last_reason","read_failed");
            } catch(Exception damaged){nextAttempt=0;}
        }
    }
    private void persist() throws Exception {
        if(stateFile!=null)Files.write(stateFile,new JSONObject().put("next_attempt",nextAttempt).put("last_reason",lastReason).toString().getBytes(StandardCharsets.UTF_8));
    }
    static boolean failed(JSONObject result) {
        if(!result.optBoolean("available"))return true;
        if(result.has("reason"))return true;
        JSONArray partial=result.optJSONArray("partial_read");
        if(partial!=null)for(int i=0;i<partial.length();i++) {
            String code=partial.optString(i);
            if(code.contains("return_failed") || code.equals("overview_not_restored") || code.equals("settings_not_recognised") || code.equals("charge_screen_not_recognised") || code.equals("climate_unreadable"))return true;
        }
        return false;
    }
    static boolean editing(Document doc) {
        if(doc==null)return false;
        NodeList nodes=doc.getElementsByTagName("node");
        for(int i=0;i<nodes.getLength();i++) {
            Element n=(Element)nodes.item(i);if("false".equals(n.getAttribute("visible")))continue;
            if("true".equals(n.getAttribute("password")) || ("true".equals(n.getAttribute("focused")) && n.getAttribute("class").contains("EditText")))return true;
        }
        return false;
    }
    private JSONObject waiting(long now) throws Exception {
        return new JSONObject().put("available",false).put("reason","recovery_waiting").put("values",new JSONObject())
            .put("recovery",new JSONObject().put("status","waiting").put("last_error",lastReason)
                .put("retry_at",Instant.ofEpochMilli(nextAttempt).toString()).put("retry_after_seconds",Math.max(0,(nextAttempt-now+999)/1000)));
    }
    private Document current(Operations ops){try{return ops.current();}catch(Exception unavailable){return null;}}
    private JSONObject diagnose(Operations ops,String phase,JSONObject result,Document doc) throws Exception {
        try{return ops.diagnose(phase,result,doc);}catch(Exception unavailable){return new JSONObject().put("error","diagnostic_unavailable");}
    }
    private JSONObject readSafely(Operations ops) throws Exception {
        try{return ops.read();}catch(Exception failure){return new JSONObject().put("available",false).put("reason","read_exception").put("values",new JSONObject());}
    }
    JSONObject run(boolean manual,Operations ops) throws Exception {
        if(!manual && ops.now()<nextAttempt)return waiting(ops.now());
        JSONObject first=readSafely(ops);
        if(!failed(first)){nextAttempt=0;persist();return first;}
        String reason=first.optString("reason", "blocked_partial_read");
        if(reason.equals("navigation_not_verified_for_app_version") || reason.equals("unlock_phone_and_enable_vwha_accessibility") || !ops.ready())return first;
        Document frame=current(ops);
        String skip=ops.commandActive()?"command_in_progress":Controls.pendingSave(frame)?"unsaved_changes":editing(frame)?"editing_or_login":Controls.settings(frame)&&Controls.syncing(frame)?"save_in_progress":null;
        if(skip!=null)return first.put("recovery",new JSONObject().put("status","skipped").put("reason",skip));
        JSONObject evidence=diagnose(ops,"before_reopen",first,frame);
        JSONObject second=first;boolean reopened=false;
        if(frame==null || !Controls.blocked(frame)) {
            try{reopened=ops.reopen();}catch(Exception unavailable){reopened=false;}
            if(reopened)second=readSafely(ops);
        }
        JSONObject recovery=new JSONObject().put("attempted",reopened).put("first_error",reason)
            .put("diagnostic_id",evidence.optString("id"));
        if(!failed(second)){nextAttempt=0;persist();return second.put("recovery",recovery.put("status","recovered"));}
        if(reopened) {
            JSONObject after=diagnose(ops,"after_reopen",second,current(ops));
            recovery.put("after_diagnostic_id",after.optString("id"));
        }
        lastReason=second.optString("reason","blocked_partial_read");nextAttempt=ops.now()+WAIT_MS;persist();
        return second.put("recovery",recovery.put("status","waiting").put("retry_at",Instant.ofEpochMilli(nextAttempt).toString()).put("retry_after_seconds",1800));
    }
}
