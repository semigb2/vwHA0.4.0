package pl.vwha;
import org.json.JSONObject;
import org.w3c.dom.Document;

/** Platform operations supplied by the native Android application. */
public interface DeviceBackend {
    Document capture() throws Exception;
    JSONObject execute(String command) throws Exception;
    String appVersion();
    boolean ready();
    boolean prepareRead() throws Exception;
    boolean reopenApp() throws Exception;
    String screenshot(java.nio.file.Path destination) throws Exception;
}
