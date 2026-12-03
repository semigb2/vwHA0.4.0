package pl.vwha;

import java.util.*;
import java.util.regex.*;
import org.json.JSONObject;
import org.w3c.dom.*;

/** Controls mapped on the user's actual VW 4.10.1 Polish UI. */
final class Controls {
    static JSONObject failed(String reason, boolean submitted) throws Exception {
        return new JSONObject().put("status",submitted?"unknown":"failed")
            .put("error",reason).put("submitted",submitted);
    }
    static JSONObject ready(JSONObject state) throws Exception {
        return new JSONObject().put("status","ready").put("submitted",false).put("before",state);
    }
    static JSONObject confirmed(JSONObject state, boolean submitted) throws Exception {
        return new JSONObject().put("status","app_confirmed").put("submitted",submitted)
            .put("verification","official_app_readback_not_independent_vehicle_confirmation").put("values",state);
    }
    static Element find(Document doc,String id) {return PhoneBridge.find(doc,id,null);}
    static boolean tap(Element node) throws Exception {return PhoneBridge.tap(node);}
    static Document capture() throws Exception {return PhoneBridge.capture();}
    static int[] bounds(Element node) {
        if(node==null)return null;
        Matcher m=Pattern.compile("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]").matcher(node.getAttribute("bounds"));
        if(!m.matches())return null;
        return new int[]{Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)),Integer.parseInt(m.group(3)),Integer.parseInt(m.group(4))};
    }
    static Element descriptionPrefix(Document doc,String prefix) {
        if(doc==null)return null;
        NodeList list=doc.getElementsByTagName("node");
        for(int i=0;i<list.getLength();i++) {
            Element n=(Element)list.item(i);
            if("false".equals(n.getAttribute("visible")))continue;
            if(PhoneBridge.PACKAGE.equals(n.getAttribute("package")) && n.getAttribute("content-desc").replace('\u00a0',' ').startsWith(prefix))return n;
        }
        return null;
    }
    static boolean settings(Document doc) {
        Element title=find(doc,"vwd_title");
        return title!=null && title.getAttribute("text").equals("Ustawienia") && find(doc,"subtitle")!=null;
    }
    static boolean climate(Document doc) {return find(doc,"clima_compose_view")!=null && (find(doc,"cta_start")!=null || find(doc,"cta_stop")!=null);}
    static boolean pendingSave(Document doc) {
        Element save=find(doc,"vwd_save_button");
        return save!=null && "true".equals(save.getAttribute("enabled"));
    }
    static boolean syncing(Document doc) {
        Element label=find(doc,"vwd_progress_text");
        if(label!=null && !label.getAttribute("text").trim().isEmpty())return true;
        if(doc==null)return false;
        NodeList list=doc.getElementsByTagName("node");
        for(int i=0;i<list.getLength();i++) {
            Element n=(Element)list.item(i);
            if("false".equals(n.getAttribute("visible")))continue;
            String clazz=n.getAttribute("class").toLowerCase(Locale.ROOT);
            if(clazz.contains("progressbar") || clazz.contains("progressindicator"))return true;
        }
        return false;
    }
    static String overlayReason(Document doc) {
        if(doc==null)return null;
        boolean dialog=find(doc,"alertTitle")!=null || find(doc,"parentPanel")!=null
            || (find(doc,"button1")!=null && find(doc,"message")!=null);
        StringBuilder text=new StringBuilder();
        NodeList list=doc.getElementsByTagName("node");
        for(int i=0;i<list.getLength();i++) {
            Element n=(Element)list.item(i);
            if("false".equals(n.getAttribute("visible")))continue;
            text.append(' ').append(n.getAttribute("text")).append(' ').append(n.getAttribute("content-desc"));
        }
        String s=text.toString().toLowerCase(Locale.ROOT);
        boolean knownPage=settings(doc) || climate(doc) || find(doc,"rangeTile")!=null;
        if(dialog || !knownPage) {
            if((s.contains("ocen") || s.contains("opini") || s.contains("rate this")) && (s.contains("aplikacj") || s.contains("app")))return "rating_prompt_requires_attention";
            if((s.contains("zużyci") && (s.contains("energi") || s.contains("akumulator"))) || s.contains("energy consumption"))return "energy_warning_requires_attention";
        }
        return dialog?"app_dialog_requires_attention":null;
    }
    static Document home(Document doc) throws Exception {
        for(int attempt=0;attempt<4;attempt++) {
            if(doc==null || pendingSave(doc) || overlayReason(doc)!=null)return null;
            if(find(doc,"rangeTile")!=null)return doc;
            if(settings(doc) || climate(doc)) {
                if(!tap(find(doc,"vwd_navigation_button")))return null;
            } else if(find(doc,"vehicleHealthBack")!=null) {
                if(!tap(find(doc,"vehicleHealthBack")))return null;
            } else if(find(doc,"rangeArcBatterySoc")!=null) {
                if(!tap(PhoneBridge.find(doc,null,"Zamknij")))return null;
            } else if(find(doc,"vehicleCarPlus")!=null && find(doc,"composeView")!=null) {
                int[] view=bounds(find(doc,"composeView"));if(view==null)return null;
                PhoneBridge.run("input swipe "+view[2]/2+" "+view[3]/3+" "+view[2]/2+" "+view[3]*85/100+" 400");
                Thread.sleep(800);
            } else return null;
            doc=capture();
        }
        return null;
    }
    static Document openSettings(Document doc) throws Exception {
        if(settings(doc))return doc;
        doc=home(doc);if(doc==null)return null;
        Element row=descriptionPrefix(doc,"Ustawienia. Otwórz szczegóły");
        if(!PhoneBridge.hasUsableBounds(row)) {
            int[] view=bounds(find(doc,"composeView"));if(view==null)return null;
            PhoneBridge.run("input swipe "+view[2]/2+" "+view[3]*85/100+" "+view[2]/2+" "+view[3]/2+" 400");
            Thread.sleep(800);doc=capture();row=descriptionPrefix(doc,"Ustawienia. Otwórz szczegóły");
        }
        if(!tap(row))return null;
        doc=capture();return settings(doc)?doc:null;
    }
    static Document openClimate(Document doc) throws Exception {
        if(climate(doc))return doc;
        doc=home(doc);if(doc==null || !tap(find(doc,"climateTile")))return null;
        doc=capture();return climate(doc)?doc:null;
    }
    static boolean blocked(Document doc) {
        if(doc==null)return true;
        NodeList nodes=doc.getElementsByTagName("node");
        for(int i=0;i<nodes.getLength();i++) {
            Element n=(Element)nodes.item(i);
            if("false".equals(n.getAttribute("visible")))continue;
            String s=(n.getAttribute("text")+" "+n.getAttribute("content-desc")).toLowerCase(Locale.ROOT);
            if(s.contains("zbyt wiele") || s.contains("too many requests") || s.contains("przekroczono") || s.contains("nie można pobrać"))return true;
        }
        return false;
    }
    static JSONObject execute(JSONObject request) throws Exception {
        if(PhoneBridge.backend!=null && !PhoneBridge.backend.prepareRead())return failed("unlock_phone_and_enable_vwha_accessibility",false);
        if(!PhoneBridge.appVersion().equals("4.10.1"))return failed("unmapped_app_version",false);
        Document doc=capture();
        String overlay=overlayReason(doc);
        if(overlay!=null)return failed(overlay,false);
        if(blocked(doc))return failed("screen_unreadable_or_app_refused_requests",false);
        if(pendingSave(doc))return failed("existing_unsaved_change_finish_it_in_app",false);
        return request.getString("action").equals("charge_limit")?charge(request,doc):climateCommand(request,doc);
    }
    static JSONObject charge(JSONObject request,Document doc) throws Exception {
        doc=openSettings(doc);if(doc==null)return failed("settings_not_recognised",false);
        JSONObject before=PhoneBridge.parseDocument(doc);
        int target=request.getInt("percent");
        if(!before.has("charge_limit_soc"))return failed("charge_limit_unreadable",false);
        if(request.optBoolean("dry_run")){home(doc);return ready(before);}
        int current=before.getInt("charge_limit_soc");
        if(current==target){home(doc);return confirmed(before,false);}
        // Anchor the track to the current row, not to screen pixels.
        Element label=find(doc,"subtitle"), value=find(doc,"value");
        if(label==null || !label.getAttribute("text").startsWith("Ładowanie do (50–100%)"))return failed("unknown_charge_slider_layout",false);
        int[] l=bounds(label),v=bounds(value);
        if(l==null || v==null)return failed("unknown_charge_slider_bounds",false);
        double dp=l[0]/40.0,start=l[0]+6*dp,end=v[0]-26*dp;
        if(dp<=0 || end-start<100*dp || l[3]>v[1])return failed("unexpected_charge_slider_geometry",false);
        int x=(int)Math.round(start+(target-50)/50.0*(end-start));
        PhoneBridge.run("input tap "+x+" "+((v[1]+v[3])/2));Thread.sleep(900);
        doc=capture();JSONObject staged=PhoneBridge.parseDocument(doc);
        if(staged.optInt("charge_limit_soc",-1)!=target || !pendingSave(doc)) {
            // Return the staged thumb to the original value. Never save a mismatch.
            int restore=(int)Math.round(start+(current-50)/50.0*(end-start));
            if(settings(doc)) {PhoneBridge.run("input tap "+restore+" "+((v[1]+v[3])/2));Thread.sleep(900);doc=capture();}
            if(doc!=null && !pendingSave(doc))home(doc);
            return failed("slider_readback_mismatch_change_not_saved_check_app",false);
        }
        if(blocked(doc))return failed("app_refused_before_save_change_not_saved_check_app",false);
        if(!tap(find(doc,"vwd_save_button")))return failed("save_not_available_change_not_saved_check_app",false);
        return ChargeVerifier.verify(target,new ChargeVerifier.Screens(){
            public Document capture() throws Exception{return Controls.capture();}
            public Document reopen(Document current) throws Exception {
                Document overview=home(current);
                return overview==null?null:openSettings(overview);
            }
            public long now(){return System.nanoTime()/1000000;}
            public void pause(long millis) throws Exception{Thread.sleep(millis);}
        });
    }
    static List<Element> dialLabels(Document doc) {
        Element dial=find(doc,"clima_compose_view");List<Element> out=new ArrayList<>();
        if(dial==null)return out;
        NodeList nodes=dial.getElementsByTagName("node");
        for(int i=0;i<nodes.getLength();i++) {
            Element n=(Element)nodes.item(i);String s=n.getAttribute("text");
            if("false".equals(n.getAttribute("visible")))continue;
            if(s.matches("\\d{2}(?:[.,]5)?") && bounds(n)!=null)out.add(n);
        }
        out.sort((a,b)->Integer.compare(bounds(a)[0]+bounds(a)[2],bounds(b)[0]+bounds(b)[2]));
        return out;
    }
    static Element centreLabel(Document doc) {
        List<Element> labels=dialLabels(doc);int[] box=bounds(find(doc,"clima_compose_view"));
        if(box==null)return null;
        Element centre=labels.stream().min(Comparator.comparingInt(n->Math.abs(bounds(n)[0]+bounds(n)[2]-box[0]-box[2]))).orElse(null);
        if(centre!=null && Math.abs(bounds(centre)[0]+bounds(centre)[2]-box[0]-box[2])>(box[2]-box[0])*0.4)return null;
        return centre;
    }
    static double temperature(Document doc) {
        Element centre=centreLabel(doc);return centre==null?Double.NaN:Double.parseDouble(centre.getAttribute("text").replace(',','.'));
    }
    static boolean coolingMode(Document doc) {
        Element mode=find(doc,"clima_air_conditioning_pick");
        if(mode==null)return false;
        NodeList labels=mode.getElementsByTagName("node");
        for(int i=0;i<labels.getLength();i++)if(((Element)labels.item(i)).getAttribute("text").equals("Klimatyzowanie"))return true;
        return false;
    }
    static JSONObject climateState(Document doc) throws Exception {
        JSONObject values=PhoneBridge.parseDocument(doc);double temp=temperature(doc);
        if(Double.isFinite(temp))values.put("target_temperature_c",temp);
        if(find(doc,"cta_stop")!=null)values.put("climate_active",true);
        else if(find(doc,"cta_start")!=null)values.put("climate_active",false);
        return values;
    }
    static JSONObject climateCommand(JSONObject request,Document doc) throws Exception {
        doc=openClimate(doc);if(doc==null)return failed("climate_sheet_not_recognised",false);
        JSONObject before=climateState(doc);
        if(request.optBoolean("dry_run")){home(doc);return ready(before);}
        boolean submitted=false;
        if(request.has("temperature_c")) {
            if(!coolingMode(doc))return failed("climate_mode_not_recognised_no_temperature_change",false);
            double target=request.getDouble("temperature_c"),current=temperature(doc);
            if(!Double.isFinite(current))return failed("temperature_dial_unreadable",false);
            for(int i=0;current!=target && i<29;i++) {
                if(blocked(doc))return failed("app_refused_temperature_change",submitted);
                List<Element> labels=dialLabels(doc);Element centre=centreLabel(doc);
                int index=labels.indexOf(centre),next=index+(target>current?1:-1);
                if(index<0 || next<0 || next>=labels.size())return failed("next_temperature_not_visible",submitted);
                double expected=current+(target>current?0.5:-0.5);
                double adjacent=Double.parseDouble(labels.get(next).getAttribute("text").replace(',','.'));
                if(adjacent!=expected)return failed("unexpected_temperature_layout",submitted);
                // Each gesture is followed by fresh readback; never blind-correct a mismatch.
                if(!tap(labels.get(next)))return failed("temperature_tap_failed",submitted);
                submitted=true;Thread.sleep(1400);doc=capture();
                double actual=temperature(doc);
                if(actual!=expected)return failed("temperature_sent_dial_readback_mismatch",true);
                current=actual;
            }
            if(temperature(doc)!=target)return failed("temperature_not_confirmed",submitted);
        }
        if(request.getString("action").equals("temperature")) {
            JSONObject after=climateState(doc);home(doc);return confirmed(after,submitted);
        }
        boolean wanted=request.getBoolean("enabled"),running=find(doc,"cta_stop")!=null;
        if(wanted==running){JSONObject after=climateState(doc);home(doc);return confirmed(after,submitted);}
        if(wanted && !coolingMode(doc))return failed("start_mode_not_recognised",submitted);
        Element control=find(doc,wanted?"cta_start":"cta_stop");
        if(blocked(doc) || !tap(control))return failed("climate_button_not_available",submitted);
        submitted=true;
        for(int i=0;i<8;i++) {
            doc=capture();if(blocked(doc))return failed("climate_request_refused",true);
            if(find(doc,"rangeTile")!=null) {
                JSONObject state=PhoneBridge.parseDocument(doc);
                if(state.has("climate_active") && state.getBoolean("climate_active")==wanted)return confirmed(state,true);
                doc=openClimate(doc);
            }
            if(climate(doc) && (find(doc,"cta_stop")!=null)==wanted) {
                JSONObject state=climateState(doc);home(doc);return confirmed(state,true);
            }
            Thread.sleep(1200);
        }
        return failed("request_sent_app_state_not_confirmed_check_vw",true);
    }
}
