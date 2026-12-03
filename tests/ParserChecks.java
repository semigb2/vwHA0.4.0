package pl.vwha;
import java.util.Arrays;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import javax.xml.parsers.DocumentBuilderFactory;
import org.json.JSONObject;

public class ParserChecks {
    static int checks;
    static void check(boolean ok) { checks++; if (!ok) throw new AssertionError("Parser check "+checks); }
    public static void main(String[] args) throws Exception {
        JSONObject data=PhoneBridge.parseDescriptions(Arrays.asList(
            "Status ładowania. Naładowanie akumulatora: 35 procent. Trwa ładowanie",
            "Szczegóły ładowania. Pozostało 4 godziny i. 15 minuty czasu ładowania. Prędkość ładowania: 59 kilometry(-ów) na godzinę. Moc ładowania: 11 kW"));
        check(data.getInt("battery_soc")==35);
        check(data.getInt("charging_remaining_minutes")==255);
        check(data.getDouble("charging_power_kw")==11);
        check(data.getInt("charging_rate_kmh")==59);
        check(!PhoneBridge.parseDescriptions(Arrays.asList("Ładowanie do (50–100%)", "Zalecane 80%", "100%" )).has("battery_soc"));
        check(!PhoneBridge.parseDescriptions(Arrays.asList("Naładowanie akumulatora: 135 procent")).has("battery_soc"));
        check(PhoneBridge.parseDescriptions(Arrays.asList("Szczegóły ładowania. Pozostało 15 minuty czasu ładowania. Moc ładowania: 7,4 kW")).getInt("charging_remaining_minutes")==15);
        check(PhoneBridge.parseDescriptions(Arrays.asList("Szczegóły ładowania. Pozostało 2 godziny czasu ładowania")).getInt("charging_remaining_minutes")==120);
        check(!PhoneBridge.parseDescriptions(Arrays.asList("Szczegóły ładowania. Brak czasu ładowania")).has("charging_remaining_minutes"));
        String prefix="<hierarchy><node package='com.volkswagen.weconnect' resource-id='com.volkswagen.weconnect:id/subtitle' text='Ładowanie do (50–100%)'/>";
        String suffix="<node package='com.volkswagen.weconnect' resource-id='com.volkswagen.weconnect:id/info' text='Zalecamy 80%'/></hierarchy>";
        String xml=prefix+"<node package='com.volkswagen.weconnect' resource-id='com.volkswagen.weconnect:id/value' text='100% '/>"+suffix;
        JSONObject settings=PhoneBridge.parseDocument(DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))));
        check(settings.getInt("charge_limit_soc")==100);
        check(!settings.has("battery_soc"));
        xml=prefix+"<node package='com.volkswagen.weconnect' resource-id='com.volkswagen.weconnect:id/value' text='55% '/>"+suffix;
        settings=PhoneBridge.parseDocument(DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))));
        check(!settings.has("charge_limit_soc"));
        xml="<hierarchy><node package='com.volkswagen.weconnect' resource-id='totalDistance'><node package='com.volkswagen.weconnect' text='Całkowity odcinek'/><node package='com.volkswagen.weconnect' text='181&#160;183 km'/></node><node package='com.volkswagen.weconnect' text='200 km'/></hierarchy>";
        JSONObject report=PhoneBridge.parseDocument(DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))));
        check(report.getLong("odometer_km")==181183);
        check(!report.has("electric_range_km"));
        xml="<hierarchy><node package='com.volkswagen.weconnect' resource-id='electricSocText' visible='true'><node package='com.volkswagen.weconnect' text='69% • 1:50 h' visible='true'/></node><node package='com.volkswagen.weconnect' content-desc='Naładowanie akumulatora: 99 procent' visible='false'/></hierarchy>";
        JSONObject compact=PhoneBridge.parseDocument(DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))));
        check(compact.getInt("battery_soc")==69);
        check(compact.getInt("charging_remaining_minutes")==110);
        xml="<hierarchy><node package='com.volkswagen.weconnect' resource-id='rangeTile' visible='false' enabled='true' bounds='[50,500][500,1000]'/></hierarchy>";
        org.w3c.dom.Document hidden=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        check(PhoneBridge.find(hidden,"rangeTile",null)==null);
        check(!PhoneBridge.tap((org.w3c.dom.Element)hidden.getElementsByTagName("node").item(0)));
        check(PhoneBridge.validateCommand(new JSONObject("{id:'checks_001',action:'charge_limit',percent:80}"))==null);
        check(PhoneBridge.validateCommand(new JSONObject("{id:'checks_002',action:'charge_limit',percent:55}"))!=null);
        check(PhoneBridge.validateCommand(new JSONObject("{id:'checks_003',action:'charge_limit',percent:101}"))!=null);
        check(PhoneBridge.validateCommand(new JSONObject("{id:'checks_004',action:'temperature',temperature_c:23.5}"))==null);
        check(PhoneBridge.validateCommand(new JSONObject("{id:'checks_005',action:'temperature',temperature_c:23.2}"))!=null);
        check(PhoneBridge.validateCommand(new JSONObject("{id:'checks_006',action:'climate',enabled:false,temperature_c:22}"))!=null);
        check(PhoneBridge.validateCommand(new JSONObject("{id:'checks_007',action:'climate',enabled:true,temperature_c:22}"))==null);
        check(PhoneBridge.validateCommand(new JSONObject("{id:'checks_008',action:'climate',enabled:'true'}"))!=null);
        check(PhoneBridge.validateCommand(new JSONObject("{id:'checks_009',action:'climate',enabled:true,dry_run:'false'}"))!=null);
        check(PhoneBridge.validateCommand(new JSONObject("{id:'checks_010',action:'charge_limit',percent:80,extra:1}"))!=null);
        System.out.println("Parser checks passed: "+checks);
    }
}
