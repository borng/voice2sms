package com.voice2sms.nativecompose;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;

import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Acceptance AC2 (R2, D63, F14, F23, OD65), source and manifest half:
 * <ul>
 *   <li>{@code NativeRoute} is pure (no Android imports) and reuses the existing
 *       {@code sendlater.voice.logic.PhoneNumbers} rule instead of its own normalizer;</li>
 *   <li>{@code SmsHandlerActivity.launchWebView} consults {@code NativeRoute.decide} only after the
 *       AutoSendAuth check, feeds it the presence of the force_auto_send extra (F23), hands NATIVE
 *       to {@code NativeComposeLauncher.start} and toasts on {@code toastUser};</li>
 *   <li>{@code NativeComposeLauncher.start(Context, String, String, String)} exists;</li>
 *   <li>no native-compose code puts force_auto_send on an intent (D63);</li>
 *   <li>the manifest declares a {@code <queries>} entry for Google Voice (OD65).</li>
 * </ul>
 * Comments are stripped before matching; string literals are kept.
 */
public class NativeRouteSourceTest {

    private static final Path PKG = Paths.get("src/main/java/com/voice2sms/nativecompose");
    private static final Path ROUTE = PKG.resolve("NativeRoute.java");
    private static final Path HANDLER = Paths.get("src/main/java/com/voice2sms/SmsHandlerActivity.java");
    private static final Path MANIFEST = Paths.get("src/main/AndroidManifest.xml");

    private static String read(Path p) throws IOException {
        assertTrue("missing " + p, Files.exists(p));
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    /** Removes // and block comments, keeping string and char literals. */
    static String code(String s) {
        StringBuilder out = new StringBuilder(s.length());
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                while (i < n && s.charAt(i) != '\n') i++;
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(s.charAt(i) == '*' && s.charAt(i + 1) == '/')) i++;
                i += 2;
                out.append(' ');
            } else if (c == '"' || c == '\'') {
                char q = c;
                out.append(c);
                i++;
                while (i < n && s.charAt(i) != q) {
                    if (s.charAt(i) == '\\' && i + 1 < n) {
                        out.append(s.charAt(i)).append(s.charAt(i + 1));
                        i += 2;
                    } else {
                        out.append(s.charAt(i++));
                    }
                }
                if (i < n) out.append(s.charAt(i++));
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** Body of the method whose declaration matches {@code name(}, braces balanced. */
    private static String methodBody(String src, String name) {
        Matcher m = Pattern.compile("(?:private|public|protected|static|\\s)[\\w<>\\[\\],\\s]*\\s"
                + Pattern.quote(name) + "\\s*\\([^)]*\\)\\s*(?:throws[\\w\\s,.]+)?\\{").matcher(src);
        assertTrue("method " + name + " not found", m.find());
        int start = m.end() - 1, depth = 0;
        for (int i = start; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return src.substring(start, i + 1);
        }
        fail("unbalanced braces in " + name);
        return null;
    }

    // ------------------------------------------------------------------ NativeRoute

    @Test public void nativeRouteIsPure_noAndroidImports() throws IOException {
        String src = code(read(ROUTE));
        assertFalse("NativeRoute must be pure JVM (no android.* imports)",
                Pattern.compile("^\\s*import\\s+(static\\s+)?android(x)?\\.", Pattern.MULTILINE).matcher(src).find());
        assertTrue("NativeRoute declares static decide(Input)",
                Pattern.compile("static\\s+[\\w.]*Decision\\s+decide\\s*\\(\\s*[\\w.]*Input\\s+\\w+\\s*\\)").matcher(src).find());
    }

    @Test public void nativeRouteReusesExistingPhoneNumbersRule() throws IOException {
        String src = code(read(ROUTE));
        assertTrue("NativeRoute normalizes via sendlater.voice.logic.PhoneNumbers (no new rule)",
                src.contains("PhoneNumbers.toE164(") || src.contains("PhoneNumbers.isPhoneNumber("));
        assertTrue("PhoneNumbers referenced from its existing package",
                src.contains("com.voice2sms.sendlater.voice.logic.PhoneNumbers"));
    }

    // ------------------------------------------------------------------ SmsHandlerActivity hook

    @Test public void launchWebViewConsultsRouteAfterAutoSendAuthCheck() throws IOException {
        String body = methodBody(code(read(HANDLER)), "launchWebView");
        int auth = body.indexOf("AutoSendAuth.isAuthorized(");
        int route = body.indexOf("NativeRoute.decide(");
        assertTrue("launchWebView still checks AutoSendAuth.isAuthorized", auth >= 0);
        assertTrue("launchWebView calls NativeRoute.decide (R2)", route >= 0);
        assertTrue("NativeRoute.decide is consulted after the AutoSendAuth check", route > auth);
    }

    /** SmsHandlerActivity plus every nativecompose source (an Input-building helper may live there). */
    private static String handlerAndPackage() throws IOException {
        StringBuilder sb = new StringBuilder(code(read(HANDLER)));
        try (Stream<Path> s = Files.walk(PKG)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java")).sorted().collect(Collectors.toList())) {
                sb.append('\n').append(code(read(p)));
            }
        }
        return sb.toString();
    }

    @Test public void handlerFeedsForceAutoSendPresenceNotTokenValidity() throws IOException {
        // F23: any force_auto_send extra at all keeps the compose off the native route.
        String src = handlerAndPackage();
        assertTrue("SmsHandlerActivity reads the presence of the force_auto_send extra",
                Pattern.compile("(?:hasExtra|containsKey)\\s*\\(\\s*(?:SmsHandlerActivity\\s*\\.\\s*)?"
                        + "(?:EXTRA_FORCE_AUTO_SEND|\"force_auto_send\")\\s*\\)").matcher(src).find());
        assertTrue("SmsHandlerActivity fills NativeRoute.Input.hasForceAutoSendExtra",
                src.contains("hasForceAutoSendExtra"));
    }

    @Test public void handlerHandsNativeToLauncherAndToastsOnToastUser() throws IOException {
        String src = code(read(HANDLER));
        assertTrue("on NATIVE the handler calls NativeComposeLauncher.start(...)",
                src.contains("NativeComposeLauncher.start("));
        String all = handlerAndPackage();
        assertTrue("on WEBVIEW the handler honours Decision.toastUser", all.contains(".toastUser"));
        assertTrue("a toast is shown for a failed precondition", all.contains("Toast.makeText("));
    }

    @Test public void nativeComposeLauncherStartSignature() throws Exception {
        Class<?> c;
        try {
            c = Class.forName("com.voice2sms.nativecompose.NativeComposeLauncher");
        } catch (ClassNotFoundException e) {
            fail("missing class com.voice2sms.nativecompose.NativeComposeLauncher");
            return;
        }
        Method m = c.getMethod("start", Context.class, String.class, String.class, String.class);
        assertTrue("start is public static", Modifier.isStatic(m.getModifiers()) && Modifier.isPublic(m.getModifiers()));
        assertTrue("start returns void", m.getReturnType() == void.class);
    }

    // ------------------------------------------------------------------ D63

    @Test public void nativeComposeCodeNeverSetsForceAutoSend() throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.walk(PKG)) {
            files = s.filter(p -> p.toString().endsWith(".java")).sorted().collect(Collectors.toList());
        }
        assertTrue("NativeRoute.java present", files.contains(ROUTE));
        Pattern put = Pattern.compile("putExtra\\s*\\(\\s*(?:SmsHandlerActivity\\s*\\.\\s*)?"
                + "(?:EXTRA_FORCE_AUTO_SEND|\"force_auto_send\")");
        for (Path p : files) {
            String src = code(read(p));
            assertFalse(p + " puts force_auto_send (D63)", put.matcher(src).find());
            assertFalse(p + " attaches an AutoSendAuth token (D63)", src.contains("AutoSendAuth.attach("));
        }
    }

    // ------------------------------------------------------------------ OD65

    @Test public void manifestQueriesGoogleVoicePackage() throws IOException {
        String xml = read(MANIFEST).replaceAll("(?s)<!--.*?-->", "");
        Matcher q = Pattern.compile("(?s)<queries>(.*?)</queries>").matcher(xml);
        boolean found = false;
        while (q.find()) {
            if (Pattern.compile("<package\\s+android:name=\"com\\.google\\.android\\.apps\\.googlevoice\"\\s*/>")
                    .matcher(q.group(1)).find()) {
                found = true;
            }
        }
        assertTrue("manifest <queries> lists <package android:name=\"com.google.android.apps.googlevoice\"/> (OD65)", found);
    }
}
