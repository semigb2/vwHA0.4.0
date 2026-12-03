package pl.vwha;
import java.nio.file.*;
import org.json.*;
import org.w3c.dom.Document;
public class ReadRecoveryChecks {
 static int checks;
 static void check(boolean value){checks++;if(!value)throw new AssertionError("Recovery check "+checks);}
 static class Ops implements ReadRecovery.Operations {
  long time=1000000000000L;int reads,reopens,shots;boolean success,after,active;Document doc;
  public JSONObject read() throws Exception{reads++;return new JSONObject().put("available",success||(after&&reopens>0)).put("values",new JSONObject()).put("reason",success||(after&&reopens>0)?JSONObject.NULL:"open_vw_vehicle_overview");}
  public Document current(){return doc;}
  public boolean ready(){return true;}
  public boolean commandActive(){return active;}
  public boolean reopen(){reopens++;return true;}
  public JSONObject diagnose(String phase,JSONObject result,Document tree)throws Exception{shots++;return new JSONObject().put("id","test");}
  public long now(){return time;}
 }
 public static void main(String[] args)throws Exception{
  // Healthy results omit reason, as in the actual API.
  Ops ops=new Ops(){public JSONObject read()throws Exception{JSONObject r=super.read();if(r.optBoolean("available"))r.remove("reason");return r;}};
  Path file=Files.createTempFile("vwha-recovery", ".json");Files.delete(file);
  ReadRecovery policy=new ReadRecovery(file);
  JSONObject failed=policy.run(false,ops);
  check(ops.reads==2&&ops.reopens==1&&ops.shots==2);
  check(failed.getJSONObject("recovery").getInt("retry_after_seconds")==1800);
  policy.run(false,ops);check(ops.reads==2&&ops.shots==2);
  policy=new ReadRecovery(file);policy.run(false,ops);check(ops.reads==2);
  policy.run(true,ops);check(ops.reads==4&&ops.reopens==2);
  ops.time+=ReadRecovery.WAIT_MS;ops.after=true;
  JSONObject recovered=policy.run(false,ops);check(recovered.optBoolean("available"));
  int before=ops.reads;policy.run(false,ops);check(ops.reads==before+1);
  ops.after=false;ops.active=true;int reopen=ops.reopens;
  JSONObject busy=policy.run(true,ops);check(ops.reopens==reopen&&busy.getJSONObject("recovery").getString("status").equals("skipped"));
  ops.active=false;ops.doc=ChargeVerifierChecks.settings(80,true,false);
  policy.run(true,ops);check(ops.reopens==reopen);
  DiagnosticStore.folder=Files.createTempDirectory("vwha-diagnostics");
  for(int i=0;i<22;i++)DiagnosticStore.record("test",new JSONObject().put("reason","test"),null);
  check(DiagnosticStore.list().getJSONArray("items").length()==20);
  check(DiagnosticStore.image("../../etc/passwd")==null);
  check(!DiagnosticStore.list().getJSONArray("items").getJSONObject(0).getBoolean("screenshot"));
  for(Path record:DiagnosticStore.records())Files.delete(record);Files.delete(DiagnosticStore.folder);
  Files.deleteIfExists(file);System.out.println("ReadRecoveryChecks: "+checks+" passed");
 }
}
