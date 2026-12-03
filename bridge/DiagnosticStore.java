package pl.vwha;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import org.json.*;
import org.w3c.dom.*;

/** Local, authenticated failure evidence. No uploads; at most 20 records. */
final class DiagnosticStore {
    static Path folder;
    static synchronized JSONObject record(String phase,JSONObject reading,Document doc) throws Exception {
        Files.createDirectories(folder);
        String id=System.currentTimeMillis()+"_"+UUID.randomUUID().toString().substring(0,8);
        JSONObject entry=new JSONObject().put("id",id).put("captured_at",Instant.now().toString())
            .put("phase",phase).put("reason",reading.optString("reason","blocked_partial_read"));
        boolean vw=false,sensitive=false;
        if(doc!=null) {
            NodeList nodes=doc.getElementsByTagName("node");
            for(int i=0;i<nodes.getLength();i++) {
                Element node=(Element)nodes.item(i);
                if("false".equals(node.getAttribute("visible")))continue;
                String pkg=node.getAttribute("package");
                if(PhoneBridge.PACKAGE.equals(pkg) || "com.android.vending".equals(pkg))vw=true;
                if("true".equals(node.getAttribute("password")) || ("true".equals(node.getAttribute("focused")) && node.getAttribute("class").contains("EditText")))sensitive=true;
            }
        }
        String failure="no_vw_window";
        if(sensitive)failure="sensitive_input_not_captured";
        else if(vw && PhoneBridge.backend!=null) {
            try{failure=PhoneBridge.backend.screenshot(folder.resolve(id+".png"));}
            catch(Exception unavailable){failure="screenshot_unavailable";}
        }
        boolean image=failure==null && Files.isRegularFile(folder.resolve(id+".png"));
        entry.put("screenshot",image);
        if(!image){entry.put("screenshot_error",failure==null?"screenshot_missing":failure);Files.deleteIfExists(folder.resolve(id+".png"));}
        Files.write(folder.resolve(id+".json"),entry.toString().getBytes(StandardCharsets.UTF_8));
        List<Path> records=records();
        for(int i=20;i<records.size();i++) {
            Path old=records.get(i);String stem=old.getFileName().toString().replace(".json","");
            Files.deleteIfExists(folder.resolve(stem+".png"));Files.deleteIfExists(old);
        }
        return entry;
    }
    static List<Path> records() throws Exception {
        List<Path> paths=new ArrayList<>();
        if(folder!=null && Files.isDirectory(folder))try(DirectoryStream<Path> stream=Files.newDirectoryStream(folder,"*.json")){for(Path p:stream)paths.add(p);}
        paths.sort((a,b)->b.getFileName().toString().compareTo(a.getFileName().toString()));return paths;
    }
    static synchronized JSONObject list() throws Exception {
        JSONArray items=new JSONArray();for(Path file:records())items.put(new JSONObject(new String(Files.readAllBytes(file),StandardCharsets.UTF_8)));
        return new JSONObject().put("items",items).put("retention_limit",20);
    }
    static synchronized Path image(String id) {
        if(folder==null || !id.matches("[0-9]{10,16}_[a-f0-9-]{8}"))return null;
        Path file=folder.resolve(id+".png");return Files.isRegularFile(file)?file:null;
    }
}
