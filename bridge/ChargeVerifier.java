package pl.vwha;

import org.json.JSONObject;
import org.w3c.dom.Document;

/** Read-only confirmation after ONE Save tap. Never retries the write. */
final class ChargeVerifier {
    interface Screens {
        Document capture() throws Exception;
        Document reopen(Document current) throws Exception;
        long now();
        void pause(long milliseconds) throws Exception;
    }

    static JSONObject verify(int target,Screens screens) throws Exception {
        long started=screens.now(),deadline=started+45000,lastReopen=started;
        int samples=0,stable=0,reopens=0,lastObserved=-1;
        boolean targetReopened=false,sawSettings=false,pending=false;
        while(screens.now()<deadline) {
            Document doc=screens.capture();samples++;
            String overlay=Controls.overlayReason(doc);
            if(overlay!=null)return outcome(overlay,target,lastObserved,samples,reopens,pending);
            if(doc!=null && Controls.blocked(doc))return outcome("app_refused_after_save",target,lastObserved,samples,reopens,pending);
            if(Controls.settings(doc)) {
                sawSettings=true;
                JSONObject values=PhoneBridge.parseDocument(doc);
                lastObserved=values.optInt("charge_limit_soc",-1);
                pending=Controls.pendingSave(doc);
                boolean settled=!pending && !Controls.syncing(doc);
                stable=settled && lastObserved==target?stable+1:0;
                if(stable>=2) {
                    if(targetReopened) {
                        JSONObject result=Controls.confirmed(values,true);
                        result.put("requested_percent",target).put("observed_percent",lastObserved)
                            .put("verification_samples",samples).put("verification_reopens",reopens);
                        // Cleanup failure does not invalidate a completed readback.
                        try{Controls.home(doc);}catch(Exception ignored){}
                        return result;
                    }
                    if(reopens<3) {
                        Document fresh=screens.reopen(doc);reopens++;lastReopen=screens.now();stable=0;
                        targetReopened=Controls.settings(fresh);
                    }
                }else if(settled && lastObserved!=target && reopens<2 && screens.now()-lastReopen>=5000) {
                    // A stale pre-save value is not a failure. Re-read, without saving again.
                    screens.reopen(doc);reopens++;lastReopen=screens.now();stable=0;
                }
            } else {
                stable=0;
                if(Controls.find(doc,"rangeTile")!=null && reopens<2 && screens.now()-lastReopen>=1500) {
                    screens.reopen(doc);reopens++;lastReopen=screens.now();
                }
            }
            screens.pause(750);
        }
        return outcome(sawSettings?"save_sent_limit_not_confirmed":"save_sent_readback_unavailable",
            target,lastObserved,samples,reopens,pending);
    }

    private static JSONObject outcome(String reason,int target,int observed,int samples,int reopens,boolean pending) throws Exception {
        return Controls.failed(reason,true).put("requested_percent",target)
            .put("observed_percent",observed<0?JSONObject.NULL:observed)
            .put("verification_samples",samples).put("verification_reopens",reopens)
            .put("save_still_pending",pending);
    }
}
