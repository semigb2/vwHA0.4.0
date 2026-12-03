package pl.vwha;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;
import org.json.JSONObject;

/** Local, token-protected bridge running as the Android shell user. */
public final class PhoneBridge {
    static final String VERSION = "0.4.3";
    static final String PACKAGE = "com.volkswagen.weconnect";
    static final int MAX_BODY = 65536, MAX_OUTPUT = 8 * 1024 * 1024;
    static final Object COMMAND_LOCK = new Object();
    static final long STARTED = System.currentTimeMillis();
    static byte[] token;
    static final Map<String, JSONObject> JOBS = new LinkedHashMap<>();
    static final ExecutorService COMMANDS = Executors.newSingleThreadExecutor();
    static boolean commandActive;
    static Path jobsFile;
    static ReadRecovery recovery;
    static String phoneId;
    public static volatile DeviceBackend backend;
    static final ExecutorService CLIENTS = new ThreadPoolExecutor(2, 4, 30,
        TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(8),
        new ThreadPoolExecutor.AbortPolicy());

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("token-file port");
        token = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8)
            .trim().getBytes(StandardCharsets.UTF_8);
        if (token.length < 32) throw new IllegalArgumentException("Token too short");
        jobsFile=Paths.get(args[0]).resolveSibling("commands.json");
        recovery=new ReadRecovery(jobsFile.resolveSibling("read-recovery.json"));
        DiagnosticStore.folder=jobsFile.resolveSibling("diagnostics");
        Path identity=jobsFile.resolveSibling("bridge-id");
        if(!Files.exists(identity))Files.write(identity,UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        phoneId="vwha-"+new String(Files.readAllBytes(identity),StandardCharsets.UTF_8).trim();
        loadJobs();
        ServerSocket server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress("0.0.0.0", Integer.parseInt(args[1])), 8);
        System.out.println("vwHA " + VERSION + " listening; token authentication required");
        while (true) {
            final Socket socket = server.accept();
            InetAddress peer = socket.getInetAddress();
            if (!(peer.isLoopbackAddress() || peer.isSiteLocalAddress() || peer.isLinkLocalAddress())) {
                socket.close(); continue;
            }
            try { CLIENTS.execute(() -> serve(socket)); }
            catch (RejectedExecutionException full) { socket.close(); }
        }
    }

    static String line(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') return out.toString("US-ASCII").replace("\r", "");
            if (out.size() >= 8192) throw new IOException("Header too long");
            out.write(c);
        }
        throw new EOFException();
    }

    static void respond(Socket socket, int code, JSONObject payload) throws Exception {
        byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
        String header = "HTTP/1.1 " + code + " " + (code == 200 ? "OK" : "Error")
            + "\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: " + body.length
            + "\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n";
        socket.getOutputStream().write(header.getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().write(body);
        socket.getOutputStream().flush();
    }

    static JSONObject error(String reason) throws Exception {
        return new JSONObject().put("error", reason);
    }

    static void serve(Socket socket) {
        try (Socket client = socket) {
            client.setSoTimeout(10000);
            InputStream in = new BufferedInputStream(client.getInputStream());
            String[] request = line(in).split(" ");
            if (request.length != 3) { respond(client, 400, error("invalid_request")); return; }
            Map<String, String> headers = new HashMap<>();
            int headerBytes = 0;
            for (int i = 0; ; i++) {
                String row = line(in);
                if (row.isEmpty()) break;
                headerBytes += row.length();
                if (i >= 40 || headerBytes > 16384) { respond(client, 431, error("headers_too_large")); return; }
                int colon = row.indexOf(':');
                if (colon < 1) { respond(client, 400, error("invalid_header")); return; }
                String name = row.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                if (headers.put(name, row.substring(colon + 1).trim()) != null) {
                    respond(client, 400, error("duplicate_header")); return;
                }
            }
            if (request[0].equals("GET") && request[1].equals("/")) {
                byte[] page=Files.readAllBytes(jobsFile.resolveSibling("dashboard.html"));
                String head="HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "+page.length
                    +"\r\nCache-Control: no-store\r\nContent-Security-Policy: default-src 'self'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n";
                client.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));client.getOutputStream().write(page);return;
            }
            if (!MessageDigest.isEqual(token, headers.getOrDefault("x-token", "").getBytes(StandardCharsets.UTF_8))) {
                respond(client, 403, error("invalid_token")); return;
            }
            if (headers.containsKey("transfer-encoding")) {
                respond(client, 400, error("chunked_requests_not_supported")); return;
            }
            int length;
            try { length = Integer.parseInt(headers.getOrDefault("content-length", "0")); }
            catch (NumberFormatException bad) { respond(client, 400, error("invalid_length")); return; }
            if (length < 0 || length > MAX_BODY) {
                // Drain a bounded, already-sent body before close. Otherwise TCP can
                // reset the connection and discard the 413 response on Wi-Fi.
                client.setSoTimeout(1000);
                int remaining=Math.min(Math.max(length,0),MAX_BODY*2);
                byte[] discard=new byte[4096];
                try { while(remaining>0) {int n=in.read(discard,0,Math.min(discard.length,remaining));if(n<0)break;remaining-=n;} }
                catch(SocketTimeoutException ignored) { }
                respond(client, 413, error("body_too_large")); return;
            }
            byte[] body = new byte[length];
            for (int offset = 0; offset < length; ) {
                int n = in.read(body, offset, length - offset);
                if (n < 0) throw new EOFException();
                offset += n;
            }
            String method = request[0], path = request[1];
            if (method.equals("GET") && path.equals("/health")) {
                respond(client, 200, new JSONObject().put("connected", true)
                    .put("serial", phoneId).put("version", VERSION)
                    .put("transport", backend==null?"on-device-shell":"android-accessibility")
                    .put("accessibility_ready",backend!=null && backend.ready())
                    .put("uptime_s", (System.currentTimeMillis()-STARTED)/1000)
                    .put("last_error", JSONObject.NULL));
            } else if (method.equals("GET") && path.equals("/v1/device")) {
                synchronized (COMMAND_LOCK) {
                    respond(client, 200, new JSONObject().put("android", run("getprop ro.build.version.release").getString("stdout").trim())
                        .put("app_version", appVersion()).put("bridge_version", VERSION)
                        .put("restart_after_reboot", backend==null?"USB activation required":"automatic_android_boot_service"));
                }
            } else if (method.equals("POST") && path.equals("/v1/commands")) {
                try {
                    JSONObject input=new JSONObject(new String(body,StandardCharsets.UTF_8));
                    String invalid=validateCommand(input);
                    if (invalid!=null) { respond(client,400,error(invalid)); return; }
                    synchronized (JOBS) {
                        String id=input.getString("id");
                        JSONObject previous=JOBS.get(id);
                        if (previous!=null) {
                            if (!previous.getJSONObject("request").toString().equals(input.toString())) {
                                respond(client,409,error("id_already_used_with_different_request")); return;
                            }
                            respond(client,200,previous); return;
                        }
                        if (commandActive) { respond(client,409,error("another_command_is_running")); return; }
                        if (JOBS.size()>=128) JOBS.remove(JOBS.keySet().iterator().next());
                        JSONObject job=new JSONObject().put("id",id).put("status","pending")
                            .put("request",input).put("created_at",Instant.now().toString());
                        JOBS.put(id,job); persistJobs(); commandActive=true;
                        COMMANDS.execute(() -> executeJob(id));
                        respond(client,202,job);
                    }
                } catch (org.json.JSONException invalid) { respond(client,400,error("invalid_json")); }
            } else if (method.equals("GET") && path.startsWith("/v1/commands/")) {
                synchronized (JOBS) {
                    JSONObject job=JOBS.get(path.substring("/v1/commands/".length()));
                    respond(client,job==null?404:200,job==null?error("unknown_command"):job);
                }
            } else if (method.equals("POST") && path.equals("/shell")) {
                if(backend!=null){respond(client,501,error("shell_unavailable_use_native_vwha_integration"));return;}
                String command = new String(body, StandardCharsets.UTF_8);
                if (command.trim().isEmpty() || command.indexOf('\0') >= 0) {
                    respond(client, 400, error("empty_or_invalid_command")); return;
                }
                synchronized (COMMAND_LOCK) { respond(client, 200, run(command)); }
            } else if (method.equals("GET") && path.equals("/v1/diagnostics")) {
                respond(client,200,DiagnosticStore.list());
            } else if (method.equals("GET") && path.startsWith("/v1/diagnostics/") && path.endsWith(".png")) {
                Path image=DiagnosticStore.image(path.substring(16,path.length()-4));
                if(image==null){respond(client,404,error("not_found"));return;}
                byte[] png=Files.readAllBytes(image);
                client.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: "+png.length+"\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                client.getOutputStream().write(png);
            } else if(method.equals("POST") && path.equals("/v1/diagnostics/capture")) {
                synchronized(COMMAND_LOCK){respond(client,200,DiagnosticStore.record("manual",new JSONObject().put("reason","manual_capture"),capture()));}
            } else if (method.equals("GET") && (path.equals("/v1/state") || path.equals("/v1/state/full") || path.equals("/v1/state/full/manual"))) {
                synchronized (COMMAND_LOCK) {
                    respond(client, 200, path.equals("/v1/state") ? snapshot() : fullSnapshot(path.endsWith("/manual")));
                }
            } else { respond(client, 404, error("not_found")); }
        } catch (Exception failure) {
            // Never log headers, tokens, shell text, XML, VINs or account data.
            System.err.println("Request ended: " + failure.getClass().getSimpleName());
        }
    }

    static String appVersion() throws Exception {
        if(backend!=null)return backend.appVersion();
        String output = run("dumpsys package " + PACKAGE + " | grep versionName").getString("stdout");
        Matcher m = Pattern.compile("versionName=([^\\s]+)").matcher(output);
        return m.find() ? m.group(1) : "unknown";
    }

    static JSONObject run(String command) throws Exception {
        if(backend!=null)return backend.execute(command);
        Process process = new ProcessBuilder("/system/bin/sh", "-c", command).start();
        ExecutorService readers = Executors.newFixedThreadPool(2);
        Future<String> stdout = readers.submit(() -> boundedRead(process.getInputStream()));
        Future<String> stderr = readers.submit(() -> boundedRead(process.getErrorStream()));
        try {
            if (!process.waitFor(32, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return new JSONObject().put("stdout", "").put("stderr", "command_timeout").put("rc", 124);
            }
            try {
                return new JSONObject().put("stdout", stdout.get(2, TimeUnit.SECONDS))
                    .put("stderr", stderr.get(2, TimeUnit.SECONDS)).put("rc", process.exitValue());
            } catch (ExecutionException | TimeoutException failed) {
                return new JSONObject().put("stdout", "").put("stderr", "output_limit_or_stream_failure").put("rc", 125);
            }
        } finally {
            process.destroy();
            process.getInputStream().close(); process.getErrorStream().close(); process.getOutputStream().close();
            readers.shutdownNow();
        }
    }

    static String boundedRead(InputStream in) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] block = new byte[8192];
        int size;
        while ((size = in.read(block)) != -1) {
            if (output.size() + size > MAX_OUTPUT) throw new IOException("Output too large");
            output.write(block, 0, size);
        }
        return output.toString("UTF-8");
    }

    static Document capture() throws Exception {
        if(backend!=null)return backend.capture();
        String file = "/data/local/tmp/vwha-state.xml";
        JSONObject dump = run("rm -f " + file + "; uiautomator dump " + file + " >/dev/null 2>&1 && cat " + file);
        String xml = dump.getString("stdout");
        if (dump.getInt("rc") != 0 || !xml.contains("<hierarchy")) return null;
        if (xml.contains("<!DOCTYPE") || xml.contains("<!ENTITY")) return null;
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setExpandEntityReferences(false);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    static JSONObject envelope() throws Exception {
        return new JSONObject().put("source", "visible_app_screen")
            .put("observed_at", Instant.now().toString()).put("vehicle_reported_at", JSONObject.NULL)
            .put("app_version", appVersion()).put("available", false);
    }

    static JSONObject snapshot() throws Exception {
        JSONObject result = envelope();
        Document doc = capture();
        if (doc == null) return result.put("reason", "screen_unreadable");
        JSONObject values = parseDocument(doc);
        result.put("available", values.length() > 0).put("values", values);
        if (values.length() == 0) result.put("reason", "no_supported_values_on_screen");
        return result;
    }

    public static JSONObject parseDocument(Document doc) throws Exception {
        NodeList nodes = doc.getElementsByTagName("node");
        List<String> descriptions = new ArrayList<>();
        boolean vwVisible = false;
        for (int i=0; i<nodes.getLength(); i++) {
            Element node = (Element) nodes.item(i);
            if("false".equals(node.getAttribute("visible")))continue;
            if (PACKAGE.equals(node.getAttribute("package"))) {
                vwVisible = true;
                descriptions.add(node.getAttribute("content-desc"));
                descriptions.add(node.getAttribute("text"));
            }
        }
        if (!vwVisible) return new JSONObject();
        JSONObject values = parseDescriptions(descriptions);
        Element compact=find(doc,"electricSocText",null);
        if(compact!=null) {
            NodeList entries=compact.getElementsByTagName("node");
            for(int i=0;i<entries.getLength();i++) {
                Element entry=(Element)entries.item(i);
                if("false".equals(entry.getAttribute("visible")))continue;
                String text=entry.getAttribute("text").replace('\u00a0',' ').trim();
                Matcher percent=Pattern.compile("^(\\d{1,3})%[\\s•·].*").matcher(text);
                if(percent.matches() && Integer.parseInt(percent.group(1))<=100)values.put("battery_soc",Integer.parseInt(percent.group(1)));
                Matcher remaining=Pattern.compile(".*[•·]\\s*(\\d{1,3}):(\\d{2})\\s*h$").matcher(text);
                if(remaining.matches() && Integer.parseInt(remaining.group(2))<60)values.put("charging_remaining_minutes",Integer.parseInt(remaining.group(1))*60+Integer.parseInt(remaining.group(2)));
            }
        }
        Element distance=find(doc,"totalDistance",null);
        if(distance!=null) {
            NodeList entries=distance.getElementsByTagName("node");
            for(int i=0;i<entries.getLength();i++) {
                String text=((Element)entries.item(i)).getAttribute("text").replace('\u00a0',' ').replace('\u202f',' ').trim();
                if(text.matches("\\d[\\d ]* km"))values.put("odometer_km",Long.parseLong(text.replace(" km","").replace(" ","")));
            }
        }
        if(find(doc,"clima_compose_view",null)!=null) {
            double temperature=Controls.temperature(doc);
            if(Double.isFinite(temperature))values.put("target_temperature_c",temperature);
            if(find(doc,"cta_stop",null)!=null)values.put("climate_active",true);
            else if(find(doc,"cta_start",null)!=null)values.put("climate_active",false);
        }
        boolean limitLabel = false;
        for (int i=0; i<nodes.getLength(); i++) {
            Element node = (Element) nodes.item(i);
            if("false".equals(node.getAttribute("visible")))continue;
            if (!PACKAGE.equals(node.getAttribute("package"))) continue;
            String id = node.getAttribute("resource-id");
            String text = node.getAttribute("text").trim();
            if (id.endsWith("/subtitle")) {
                limitLabel = text.startsWith("Ładowanie do") || text.startsWith("Charge to");
            } else if (limitLabel && id.endsWith("/value")) {
                Matcher percent = Pattern.compile("^(\\d{2,3})%$").matcher(text);
                if (percent.matches()) {
                    int limit = Integer.parseInt(percent.group(1));
                    if (limit >= 50 && limit <= 100 && limit % 10 == 0) {
                        values.put("charge_limit_soc", limit);
                    }
                }
                limitLabel = false;
            } else if (id.endsWith("/category_name")) { limitLabel = false; }
        }
        return values;
    }

    static Element find(Document doc, String idSuffix, String description) {
        if (doc == null) return null;
        NodeList nodes = doc.getElementsByTagName("node");
        for (int i=0; i<nodes.getLength(); i++) {
            Element node = (Element) nodes.item(i);
            if("false".equals(node.getAttribute("visible")))continue;
            if (!PACKAGE.equals(node.getAttribute("package"))) continue;
            String id = node.getAttribute("resource-id");
            if ((idSuffix != null && (id.equals(idSuffix) || id.endsWith("/"+idSuffix)))
                || (description != null && description.equals(node.getAttribute("content-desc")))) return node;
        }
        return null;
    }

    static boolean tap(Element node) throws Exception {
        if (node == null || "false".equals(node.getAttribute("visible")) || !"true".equals(node.getAttribute("enabled"))) return false;
        Matcher bounds = Pattern.compile("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]").matcher(node.getAttribute("bounds"));
        if (!bounds.matches()) return false;
        int left=Integer.parseInt(bounds.group(1)), top=Integer.parseInt(bounds.group(2));
        int right=Integer.parseInt(bounds.group(3)), bottom=Integer.parseInt(bounds.group(4));
        if (right-left<20 || bottom-top<20) return false;
        boolean ok=run("input tap "+((left+right)/2)+" "+((top+bottom)/2)).getInt("rc") == 0;
        Thread.sleep(800);
        return ok;
    }

    static void merge(JSONObject destination, JSONObject source) throws Exception {
        for (Iterator<String> it=source.keys(); it.hasNext();) {
            String key=it.next(); destination.put(key, source.get(key));
        }
    }

    static JSONObject fullSnapshot(boolean manual) throws Exception {
        if(backend==null || recovery==null)return fullSnapshotOnce();
        return recovery.run(manual,new ReadRecovery.Operations(){
            public JSONObject read() throws Exception{return fullSnapshotOnce();}
            public Document current() throws Exception{return capture();}
            public boolean ready(){return backend.ready();}
            public boolean commandActive(){synchronized(JOBS){return commandActive;}}
            public boolean reopen() throws Exception{return backend.reopenApp();}
            public JSONObject diagnose(String phase,JSONObject result,Document doc) throws Exception{return DiagnosticStore.record(phase,result,doc);}
            public long now(){return System.currentTimeMillis();}
        });
    }

    static JSONObject fullSnapshotOnce() throws Exception {
        JSONObject result = envelope();
        if(backend!=null && !backend.prepareRead())return result.put("reason","unlock_phone_and_enable_vwha_accessibility");
        if (!"4.10.1".equals(result.getString("app_version"))) {
            return result.put("reason", "navigation_not_verified_for_app_version");
        }
        Document initial=capture();
        String overlay=Controls.overlayReason(initial);
        if(overlay!=null)return result.put("reason",overlay);
        Document home = Controls.home(initial);
        // Restore only known app screens. Never dismiss an arbitrary dialog.
        Element range = find(home, "rangeTile", null);
        if (range == null) return result.put("reason", "open_vw_vehicle_overview");
        JSONObject values = parseDocument(home);
        List<String> incomplete = new ArrayList<>();
        if (tap(range)) {
            Document charge = capture();
            if (find(charge, "rangeArcBatterySoc", null) != null) merge(values, parseDocument(charge));
            else incomplete.add("charge_screen_not_recognised");
            // Explicit sheet close: Android BACK exits VW on this observed build.
            if (!tap(find(charge, null, "Zamknij"))) {
                return result.put("available", values.length()>0).put("values", values)
                    .put("reason", "charge_sheet_close_not_found");
            }
            home = capture();
        } else { incomplete.add("charge_tile_not_accessible"); }
        if (find(home, "rangeTile", null) != null) {
            Element settings = find(home, null, "Ustawienia. Otwórz szczegóły");
            // The initially clipped row is not a target. Scroll only inside the known overview.
            if (!hasUsableBounds(settings)) {
                Element viewport = find(home, "composeView", null);
                if (viewport != null) {
                    Matcher b=Pattern.compile("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]").matcher(viewport.getAttribute("bounds"));
                    if (b.matches()) {
                        int w=Integer.parseInt(b.group(3)), h=Integer.parseInt(b.group(4));
                        run("input swipe "+w/2+" "+(h*85/100)+" "+w/2+" "+(h*50/100)+" 400");
                        home=capture(); settings=find(home,null,"Ustawienia. Otwórz szczegóły");
                    }
                }
            }
            if (tap(settings)) {
                Document config=capture();
                Element title=find(config,"vwd_title",null);
                if (title!=null && "Ustawienia".equals(title.getAttribute("text"))) {
                    merge(values,parseDocument(config));
                    if (!tap(find(config,"vwd_navigation_button",null))) incomplete.add("settings_return_failed");
                } else { incomplete.add("settings_not_recognised"); }
            } else { incomplete.add("settings_not_accessible"); }
        } else { incomplete.add("overview_not_restored"); }
        home=capture();
        if(find(home,"rangeTile",null)!=null) {
            Element report=Controls.descriptionPrefix(home,"Raport o stanie pojazdu.");
            if(tap(report)) {
                Document health=capture();
                if(find(health,"totalDistance",null)!=null)merge(values,parseDocument(health));
                else incomplete.add("odometer_unreadable");
                if(!tap(find(health,"vehicleHealthBack",null)))incomplete.add("report_return_failed");
            } else incomplete.add("report_not_accessible");
        }
        home=capture();
        if(find(home,"rangeTile",null)!=null) {
            Document climate=Controls.openClimate(home);
            if(climate!=null) {merge(values,parseDocument(climate));if(Controls.home(climate)==null)incomplete.add("climate_return_failed");}
            else incomplete.add("climate_unreadable");
        }
        String startedAt=result.getString("observed_at");
        result.put("available",values.length()>0).put("values",values)
            .put("observed_at",Instant.now().toString())
            .put("read_started_at",startedAt);
        if (!incomplete.isEmpty()) result.put("partial_read",new org.json.JSONArray(incomplete));
        return result;
    }

    static boolean hasUsableBounds(Element node) {
        if (node==null) return false;
        Matcher b=Pattern.compile("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]").matcher(node.getAttribute("bounds"));
        return b.matches() && Integer.parseInt(b.group(4))-Integer.parseInt(b.group(2))>=20;
    }

    public static String validateCommand(JSONObject input) throws Exception {
        String id=input.optString("id","");
        if (!id.matches("[A-Za-z0-9_-]{8,80}")) return "id_required_8_to_80_characters";
        String action=input.optString("action","");
        Set<String> allowed=new HashSet<>(Arrays.asList("id","action","dry_run"));
        if (input.has("dry_run") && !(input.get("dry_run") instanceof Boolean)) return "dry_run_must_be_boolean";
        if (action.equals("charge_limit")) {
            allowed.add("percent");
            if (!(input.opt("percent") instanceof Number)) return "percent_must_be_number";
            double p=input.getDouble("percent");
            if (!Double.isFinite(p) || p<50 || p>100 || p%10!=0) return "charge_limit_must_be_50_60_70_80_90_or_100";
        } else if (action.equals("climate")) {
            allowed.add("enabled"); allowed.add("temperature_c");
            if (!(input.opt("enabled") instanceof Boolean)) return "enabled_must_be_boolean";
            if (input.has("temperature_c") && !input.getBoolean("enabled")) return "temperature_not_allowed_when_stopping";
        } else if (action.equals("temperature")) {
            allowed.add("temperature_c");
            if (!input.has("temperature_c")) return "temperature_required";
        } else return "unsupported_action";
        if (input.has("temperature_c")) {
            if (!(input.get("temperature_c") instanceof Number)) return "temperature_must_be_number";
            double t=input.getDouble("temperature_c");
            if (!Double.isFinite(t) || t<16 || t>29.5 || t*2!=Math.rint(t*2)) return "temperature_must_be_16_to_29_5_in_half_degree_steps";
        }
        for (Iterator<String> it=input.keys();it.hasNext();) if (!allowed.contains(it.next())) return "unexpected_field";
        return null;
    }

    static void persistJobs() throws Exception {
        org.json.JSONArray list=new org.json.JSONArray();
        for (JSONObject job:JOBS.values()) list.put(job);
        Path temporary=jobsFile.resolveSibling("commands.tmp");
        Files.write(temporary,list.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(temporary,jobsFile,StandardCopyOption.REPLACE_EXISTING);
    }

    static void loadJobs() throws Exception {
        if (!Files.exists(jobsFile)) return;
        org.json.JSONArray list=new org.json.JSONArray(new String(Files.readAllBytes(jobsFile),StandardCharsets.UTF_8));
        for (int i=0;i<list.length();i++) {
            JSONObject job=list.getJSONObject(i);
            if (job.optString("status").equals("pending") || job.optString("status").equals("running")) {
                job.put("status","unknown_after_restart").put("error","not_replayed_check_app_before_new_request");
            }
            JOBS.put(job.getString("id"),job);
        }
        persistJobs();
    }

    static void executeJob(String id) {
        try {
            JSONObject request;
            synchronized (JOBS) {
                JSONObject job=JOBS.get(id);job.put("status","running");persistJobs();
                request=job.getJSONObject("request");
            }
            JSONObject result;
            synchronized (COMMAND_LOCK) { result=Controls.execute(request); }
            synchronized (JOBS) {
                JOBS.get(id).put("status",result.optString("status","failed"))
                    .put("result",result).put("finished_at",Instant.now().toString());
                persistJobs();
            }
        } catch (Exception failure) {
            synchronized (JOBS) {
                try { JOBS.get(id).put("status","unknown").put("error","exception_check_app_before_new_request").put("detail",failure.getClass().getSimpleName());persistJobs(); }
                catch (Exception ignored) { System.err.println("Command persistence failure"); }
            }
        } finally { synchronized (JOBS) {commandActive=false;} }
    }

    public static JSONObject parseDescriptions(List<String> descriptions) throws Exception {
        JSONObject values = new JSONObject();
        for (String original : descriptions) {
            String text = original.toLowerCase(Locale.ROOT).replace('\u00a0', ' ');
            Matcher range = Pattern.compile("(?:zasięg akumulatorowy|electric range|battery range|elektrische reichweite)\\s*:?\\s*(\\d+)\\s*km").matcher(text);
            if (range.find()) values.put("electric_range_km", Integer.parseInt(range.group(1)));
            if (text.startsWith("przegląd zasięgu") || text.startsWith("range overview")) {
                if (text.contains("trwa ładowanie") || text.contains("charging in progress")) values.put("charging", true);
                else if (text.contains("nie ładuje") || text.contains("not charging")) values.put("charging", false);
            }
            if (text.startsWith("twój pojazd:") || text.startsWith("your vehicle:")) {
                if (text.contains("pojazd jest odblokowany") || text.contains("vehicle is unlocked")) values.put("locked", false);
                else if (text.contains("pojazd jest zablokowany") || text.contains("vehicle is locked")) values.put("locked", true);
            }
            if (text.startsWith("wstępne klimatyzowanie.") || text.startsWith("pre-climatisation.")) {
                if (text.contains("wył.") || text.contains("off.")) values.put("climate_active", false);
            }
            Matcher soc = Pattern.compile("(?:poziom (?:naładowania )?akumulatora|naładowanie akumulatora|stan naładowania|battery (?:level|state of charge))\\s*:?\\s*(\\d{1,3})\\s*(?:%|procent|per cent|percent)").matcher(text);
            if (soc.find()) {
                int number = Integer.parseInt(soc.group(1));
                if (number <= 100) values.put("battery_soc", number);
            }
            if (text.startsWith("szczegóły ładowania.")) {
                Matcher time=Pattern.compile("pozostało (?:(\\d+) godzin\\p{L}* i\\.?\\s*)?(\\d+) minut\\p{L}* czasu ładowania").matcher(text);
                if (time.find()) values.put("charging_remaining_minutes",
                    (time.group(1)==null?0:Integer.parseInt(time.group(1))*60)+Integer.parseInt(time.group(2)));
                else {
                    Matcher hours=Pattern.compile("pozostało (\\d+) godzin\\p{L}* czasu ładowania").matcher(text);
                    if (hours.find()) values.put("charging_remaining_minutes",Integer.parseInt(hours.group(1))*60);
                }
                Matcher power=Pattern.compile("moc ładowania: (\\d+(?:[.,]\\d+)?) kw").matcher(text);
                if (power.find()) values.put("charging_power_kw",Double.parseDouble(power.group(1).replace(',','.')));
                Matcher rate=Pattern.compile("prędkość ładowania: (\\d+) kilometr").matcher(text);
                if (rate.find()) values.put("charging_rate_kmh",Integer.parseInt(rate.group(1)));
            }
        }
        return values;
    }
}
