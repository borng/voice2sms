package com.voice2sms.autosend;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/**
 * Acceptance AC7 / R9 (OD74, OD76, OD78, OD84), page half: the two new top-level inject.js
 * functions {@code v2sAutoSendArm(id, phone, body)} and {@code v2sAutoSendFire(id)}.
 *
 * <ul>
 *   <li>Arm waits for the filled composer and reports {@code V2SBridge.autoSendReady(nonce, id)}
 *       with the live page nonce ({@code _v2sBridgeNonce}).</li>
 *   <li>Fire refuses unless the page was armed with that id, the composer holds exactly the body
 *       and the recipient chip digits equal the request number.</li>
 *   <li>Fire clicks Send <b>once</b> if enabled now (logging {@code [Voice2SMS] Clicking send})
 *       and reports {@code autoSendClicked(nonce, id)}; otherwise it logs
 *       {@code [Voice2SMS] Could not find send button} and reports
 *       {@code autoSendFailed(nonce, id, reason)}. No retry afterwards.</li>
 * </ul>
 *
 * <p>JS-level: inject.js runs in node over the existing fake-DOM harness
 * ({@code src/test/resources/js/newcompose-dom-harness.js}); the expression instruments the page
 * (Send button clicks, a fake {@code V2SBridge}, console.log, a manual timer queue that is
 * flushed after each step) and returns what happened. The page is GV's new-message compose as in
 * {@code NewComposeChipDomTest} (recorded GV shape: mat-chip-row in mat-chip-grid, "Add recipients"
 * input, "Type a message" textarea, {@code button[aria-label*="Send"]}). Numbers are fictional
 * (555-01xx); the body is generic text.
 */
public class AutoSendFireDomTest {

    private static final Path INJECT = Paths.get("src/main/assets/inject.js");
    private static final Path HARNESS = Paths.get("src/test/resources/js/newcompose-dom-harness.js");

    private static final String PHONE = "2025550123";
    private static final String OTHER_DIGITS = "2025550124";
    private static final String BODY = "Running 5 min late";
    private static final String NONCE = "0123456789abcdef0123456789abcdef";
    private static final String ID = "req-a1";
    private static final String OTHER_ID = "req-b2";

    // ------------------------------------------------------------------ fixtures (GV-shaped)

    private static String chip(String digits) {
        return "<mat-chip-row id=\"mat-mdc-chip-0\" class=\"mat-mdc-chip mat-mdc-chip-row mdc-evolution-chip"
                + " mdc-evolution-chip--with-trailing-action\" role=\"row\">"
                + "<span role=\"gridcell\" class=\"mdc-evolution-chip__cell mdc-evolution-chip__cell--primary\">"
                + "<span class=\"mdc-evolution-chip__action mat-mdc-chip-action mdc-evolution-chip__action--primary\""
                + " role=\"button\" tabindex=\"-1\">"
                + "<span class=\"mdc-evolution-chip__text-label mat-mdc-chip-action-label\">" + digits + "</span>"
                + "</span></span>"
                + "<span role=\"gridcell\" class=\"mdc-evolution-chip__cell mdc-evolution-chip__cell--trailing\">"
                + "<button class=\"mat-mdc-chip-remove mat-mdc-chip-trailing-icon mdc-evolution-chip__action--trailing\""
                + " aria-label=\"Remove\"><mat-icon>cancel</mat-icon></button>"
                + "</span></mat-chip-row>";
    }

    /** GV new-message compose: To field with one chip, the message box and the Send button. */
    private static String page(String chipDigits, boolean sendButton, boolean sendDisabled) {
        return "<html><body><gv-side-nav></gv-side-nav>"
                + "<header><input id=\"gv-search\" type=\"text\" placeholder=\"Search Google Voice\"></header>"
                + "<gv-new-message>"
                + "<gv-recipient-picker><mat-form-field class=\"mat-mdc-form-field\">"
                + "<div class=\"mat-mdc-text-field-wrapper\">"
                + "<mat-chip-grid class=\"mat-mdc-chip-grid mdc-evolution-chip-set\" role=\"grid\">"
                + "<div class=\"mdc-evolution-chip-set__chips\" role=\"presentation\">" + chip(chipDigits) + "</div>"
                + "<input id=\"mat-input-0\" class=\"mat-mdc-chip-input mat-mdc-input-element\" type=\"text\""
                + " placeholder=\"Add recipients\">"
                + "</mat-chip-grid></div></mat-form-field></gv-recipient-picker>"
                + "<gv-message-entry><div class=\"message-row\">"
                + "<textarea placeholder=\"Type a message\" aria-label=\"Type a message\">" + BODY + "</textarea>"
                + (sendButton
                        ? "<button class=\"send-button\" aria-label=\"Send message\""
                                + (sendDisabled ? " disabled=\"\" aria-disabled=\"true\"" : "") + ">"
                                + "<mat-icon>send</mat-icon></button>"
                        : "")
                + "</div></gv-message-entry>"
                + "</gv-new-message></body></html>";
    }

    // ------------------------------------------------------------------ harness

    private static File node() {
        List<File> c = new ArrayList<>();
        String env = System.getenv("V2S_NODE");
        if (env != null && !env.isEmpty()) c.add(new File(env));
        String path = System.getenv("PATH");
        if (path != null) for (String d : path.split(File.pathSeparator)) c.add(new File(d, "node"));
        File nvm = new File(System.getProperty("user.home"), ".nvm/versions/node");
        File[] vs = nvm.listFiles();
        if (vs != null) {
            Arrays.sort(vs);
            for (int i = vs.length - 1; i >= 0; i--) c.add(new File(vs[i], "bin/node"));
        }
        c.add(new File("/usr/bin/node"));
        c.add(new File("/usr/local/bin/node"));
        for (File f : c) if (f.isFile() && f.canExecute()) return f;
        fail("node not found (PATH, ~/.nvm, /usr/bin, /usr/local/bin; or set V2S_NODE): "
                + "this JS-level test evaluates inject.js with node");
        return null;
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String js(String s) {
        return JSONObject.quote(s);
    }

    /**
     * Runs {@code steps} (JS statements using arm(id), fire(id), flush(), and the page handles
     * ta / send) on {@code html}, returning {hasArm, hasFire, clicks, bridge[], logs[], err}.
     */
    private static JSONObject run(String html, String steps) throws Exception {
        assertTrue("missing " + INJECT.toAbsolutePath(), Files.isRegularFile(INJECT));
        assertTrue("missing " + HARNESS.toAbsolutePath(), Files.isRegularFile(HARNESS));
        String expr = "(function(){"
                + "var R={hasArm:typeof v2sAutoSendArm==='function',hasFire:typeof v2sAutoSendFire==='function',"
                + "clicks:0,bridge:[],logs:[],err:null};"
                + "var q=[],dead={},seq=0;"
                + "window.setTimeout=function(f){var id=++seq;if(typeof f==='function')q.push({id:id,f:f,rep:false});return id;};"
                + "window.setInterval=function(f){var id=++seq;if(typeof f==='function')q.push({id:id,f:f,rep:true});return id;};"
                + "window.clearTimeout=function(id){dead[id]=true;};window.clearInterval=function(id){dead[id]=true;};"
                + "window.requestAnimationFrame=window.setTimeout;"
                + "console.log=function(){R.logs.push(Array.prototype.join.call(arguments,' '));};"
                + "console.warn=console.log;console.info=console.log;"
                + "window.V2SBridge={"
                + "autoSendReady:function(n,i){R.bridge.push(['ready',String(n),String(i)]);},"
                + "autoSendClicked:function(n,i){R.bridge.push(['clicked',String(n),String(i)]);},"
                + "autoSendFailed:function(n,i,r){R.bridge.push(['failed',String(n),String(i),String(r)]);},"
                + "requestShowKeyboard:function(){}};"
                + "_v2sBridgeNonce=" + js(NONCE) + ";"
                + "var send=document.querySelector('button[aria-label*=\"Send\"]');"
                + "if(send)send.click=function(){R.clicks++;};"
                + "var ta=document.querySelector('textarea');"
                + "if(ta)ta.value=" + js(BODY) + ";"
                + "function flush(){for(var k=0;k<400&&q.length;k++){var t=q.shift();if(dead[t.id])continue;"
                + "try{t.f();}catch(e){R.err=String(e);}if(t.rep&&!dead[t.id])q.push(t);}}"
                + "function arm(id){v2sAutoSendArm(id," + js(PHONE) + "," + js(BODY) + ");flush();}"
                + "function fire(id){v2sAutoSendFire(id);flush();}"
                + "try{" + steps + "}catch(e){R.err=String(e);}"
                + "return R;})()";
        JSONObject tc = new JSONObject();
        tc.put("html", html);
        tc.put("search", "");
        tc.put("expr", expr);
        Path f = Files.createTempFile("autosend-fire-case", ".json");
        try {
            Files.write(f, tc.toString().getBytes(StandardCharsets.UTF_8));
            ProcessBuilder pb = new ProcessBuilder(node().getAbsolutePath(),
                    HARNESS.toAbsolutePath().toString(), INJECT.toAbsolutePath().toString(), f.toString());
            Process p = pb.start();
            p.getOutputStream().close();
            String out = readAll(p.getInputStream());
            String err = readAll(p.getErrorStream());
            if (!p.waitFor(60, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                fail("node harness timed out");
            }
            assertEquals("node harness failed: " + err, 0, p.exitValue());
            JSONObject r = new JSONObject(out);
            assertTrue("inject.js defines top-level v2sAutoSendArm(id, phone, body)", r.getBoolean("hasArm"));
            assertTrue("inject.js defines top-level v2sAutoSendFire(id)", r.getBoolean("hasFire"));
            assertTrue("page code threw: " + r.opt("err"), r.isNull("err"));
            return r;
        } finally {
            Files.deleteIfExists(f);
        }
    }

    private static int count(JSONObject r, String kind, String id) throws Exception {
        JSONArray b = r.getJSONArray("bridge");
        int n = 0;
        for (int i = 0; i < b.length(); i++) {
            JSONArray e = b.getJSONArray(i);
            if (e.getString(0).equals(kind) && (id == null || e.getString(2).equals(id))) n++;
        }
        return n;
    }

    private static JSONArray first(JSONObject r, String kind) throws Exception {
        JSONArray b = r.getJSONArray("bridge");
        for (int i = 0; i < b.length(); i++) if (b.getJSONArray(i).getString(0).equals(kind)) return b.getJSONArray(i);
        return null;
    }

    private static boolean logged(JSONObject r, String text) throws Exception {
        JSONArray l = r.getJSONArray("logs");
        for (int i = 0; i < l.length(); i++) if (l.getString(i).contains(text)) return true;
        return false;
    }

    private static void assertNoSend(String why, JSONObject r) throws Exception {
        assertEquals(why + ": Send must not be clicked", 0, r.getInt("clicks"));
        assertEquals(why + ": autoSendClicked must not be reported", 0, count(r, "clicked", null));
    }

    // ------------------------------------------------------------------ arm

    @Test
    public void arm_onFilledCompose_reportsReadyWithLiveNonceAndId_withoutClicking() throws Exception {
        JSONObject r = run(page(PHONE, true, false), "arm(" + js(ID) + ");");
        JSONArray ready = first(r, "ready");
        assertTrue("arm reports V2SBridge.autoSendReady once the composer holds the body", ready != null);
        assertEquals("ready carries the live page nonce", NONCE, ready.getString(1));
        assertEquals("ready carries the armed request id", ID, ready.getString(2));
        assertNoSend("arming alone", r);
    }

    // ------------------------------------------------------------------ fire: happy path

    @Test
    public void fire_armedMatchingEnabled_clicksSendExactlyOnce_andReportsClicked() throws Exception {
        JSONObject r = run(page(PHONE, true, false), "arm(" + js(ID) + "); fire(" + js(ID) + ");");
        assertEquals("Send clicked exactly once", 1, r.getInt("clicks"));
        JSONArray clicked = first(r, "clicked");
        assertTrue("autoSendClicked reported", clicked != null);
        assertEquals("clicked carries the live nonce", NONCE, clicked.getString(1));
        assertEquals("clicked carries the request id", ID, clicked.getString(2));
        assertEquals("no failure reported on a successful click", 0, count(r, "failed", null));
        assertTrue("logs '[Voice2SMS] Clicking send'", logged(r, "[Voice2SMS] Clicking send"));
    }

    // ------------------------------------------------------------------ fire: refusals

    @Test
    public void fire_withoutArm_refuses() throws Exception {
        JSONObject r = run(page(PHONE, true, false), "fire(" + js(ID) + ");");
        assertNoSend("fire on a page never armed", r);
    }

    @Test
    public void fire_withAnIdOtherThanTheArmedOne_refuses() throws Exception {
        JSONObject r = run(page(PHONE, true, false), "arm(" + js(ID) + "); fire(" + js(OTHER_ID) + ");");
        assertNoSend("fire with a different id", r);
    }

    @Test
    public void fire_whenTheComposerTextDiffersFromTheBody_refuses() throws Exception {
        JSONObject r = run(page(PHONE, true, false),
                "arm(" + js(ID) + "); ta.value = " + js(BODY + " and more") + "; fire(" + js(ID) + ");");
        assertNoSend("composer no longer holds exactly the body", r);
    }

    @Test
    public void fire_whenTheComposerIsEmpty_refuses() throws Exception {
        JSONObject r = run(page(PHONE, true, false),
                "arm(" + js(ID) + "); ta.value = ''; fire(" + js(ID) + ");");
        assertNoSend("composer emptied", r);
    }

    @Test
    public void fire_whenTheRecipientChipIsAnotherNumber_refuses() throws Exception {
        JSONObject r = run(page(OTHER_DIGITS, true, false), "arm(" + js(ID) + "); fire(" + js(ID) + ");");
        assertNoSend("chip digits differ from the request number", r);
    }

    // ------------------------------------------------------------------ fire: no button / disabled, no retry

    @Test
    public void fire_sendDisabled_logsCouldNotFind_reportsFailed_andNeverRetries() throws Exception {
        JSONObject r = run(page(PHONE, true, true),
                "arm(" + js(ID) + "); fire(" + js(ID) + ");"
                        // the button becomes enabled after the fire: a retry timer would click now
                        + "send.removeAttribute('disabled'); send.removeAttribute('aria-disabled');"
                        + "flush(); flush();");
        assertNoSend("Send disabled at the fire, enabled afterwards (no retry)", r);
        assertTrue("logs '[Voice2SMS] Could not find send button'",
                logged(r, "[Voice2SMS] Could not find send button"));
        JSONArray failed = first(r, "failed");
        assertTrue("autoSendFailed reported", failed != null);
        assertEquals("failed carries the live nonce", NONCE, failed.getString(1));
        assertEquals("failed carries the request id", ID, failed.getString(2));
        assertFalse("failed carries a reason", failed.getString(3).isEmpty() || failed.getString(3).equals("undefined"));
    }

    @Test
    public void fire_noSendButton_logsCouldNotFind_andReportsFailed() throws Exception {
        JSONObject r = run(page(PHONE, false, false), "arm(" + js(ID) + "); fire(" + js(ID) + ");");
        assertNoSend("no Send button on the page", r);
        assertTrue("logs '[Voice2SMS] Could not find send button'",
                logged(r, "[Voice2SMS] Could not find send button"));
        assertEquals("autoSendFailed reported once for the id", 1, count(r, "failed", ID));
    }
}
