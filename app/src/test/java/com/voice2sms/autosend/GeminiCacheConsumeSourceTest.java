package com.voice2sms.autosend;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AC9a (R12a, OD88), source side. A review SENDTO reaching {@code SmsHandlerActivity} notifies
 * {@code GeminiSmsInterceptService} through a static hook that is null-safe when the service is not
 * running; the service asks {@code GeminiCachePolicy.consumeOnReview} with its cached values and,
 * when it says so, clears cachedPhone/cachedBody and cancels its watchdog. The values are never
 * logged.
 *
 * <p>The hook's name is not pinned by the spec: it is read from the call in SmsHandlerActivity.
 */
public class GeminiCacheConsumeSourceTest {

    private static final Path JAVA = Paths.get("src/main/java/com/voice2sms");
    private static final Path HANDLER = JAVA.resolve("SmsHandlerActivity.java");
    private static final Path SERVICE = JAVA.resolve("GeminiSmsInterceptService.java");
    private static final Path POLICY = JAVA.resolve("autosend/GeminiCachePolicy.java");

    private static final Pattern HOOK_CALL =
            Pattern.compile("GeminiSmsInterceptService\\s*\\.\\s*(\\w+)\\s*\\(");

    private static String code(Path p) throws IOException {
        return AutoSendWiringSourceTest.stripCode(AutoSendWiringSourceTest.read(p));
    }

    /** The hook name SmsHandlerActivity calls, or null when it calls none. */
    private static String hookName(String handler) {
        Matcher m = HOOK_CALL.matcher(handler);
        return m.find() ? m.group(1) : null;
    }

    private static String handlerMethod(String src, String name) {
        return AutoSendWiringSourceTest.javaMethod(src,
                "(?m)^\\s*(?:private|protected|public)?\\s*(?:static\\s+)?void\\s+" + name + "\\s*\\(");
    }

    @Test
    public void handler_reviewSmsPath_notifiesGeminiService() throws IOException {
        String src = code(HANDLER);
        String hook = hookName(src);
        assertNotNull("SmsHandlerActivity must call a static hook on GeminiSmsInterceptService "
                + "from its review SENDTO path (R12a)", hook);
        // The review SENDTO path is handleSmsIntent -> launchWebView.
        String path = handlerMethod(src, "handleSmsIntent") + handlerMethod(src, "launchWebView");
        Matcher m = HOOK_CALL.matcher(path);
        boolean found = false;
        while (m.find()) {
            int argsStart = m.end();
            int close = matchingParen(path, argsStart - 1);
            String args = path.substring(argsStart, close);
            if ((args.contains("recipient") || args.contains("e164")) && args.contains("body")) found = true;
        }
        assertTrue("handleSmsIntent/launchWebView must pass the parsed recipient and body to "
                + "GeminiSmsInterceptService." + hook + "(...)", found);
    }

    @Test
    public void handler_shareAndLauncherPaths_doNotNotifyGeminiService() throws IOException {
        String src = code(HANDLER);
        assertFalse("ACTION_SEND shares are not review SENDTOs",
                HOOK_CALL.matcher(handlerMethod(src, "handleShareIntent")).find());
        assertFalse("the launcher start is not a review SENDTO",
                HOOK_CALL.matcher(handlerMethod(src, "handleLauncherStart")).find());
    }

    @Test
    public void service_hookIsStaticAndNullSafeWithoutRunningService() throws Exception {
        String hook = hookName(code(HANDLER));
        assertNotNull("SmsHandlerActivity calls no GeminiSmsInterceptService hook", hook);
        Class<?> svc = Class.forName("com.voice2sms.GeminiSmsInterceptService");
        Method target = null;
        for (Method m : svc.getDeclaredMethods()) {
            if (m.getName().equals(hook)) { target = m; break; }
        }
        assertNotNull("GeminiSmsInterceptService." + hook + " not declared", target);
        assertTrue(hook + " must be static", Modifier.isStatic(target.getModifiers()));
        assertFalse(hook + " must be callable from SmsHandlerActivity",
                Modifier.isPrivate(target.getModifiers()));
        Class<?>[] types = target.getParameterTypes();
        Object[] args = new Object[types.length];
        int s = 0;
        for (int i = 0; i < types.length; i++) {
            if (types[i] == String.class) args[i] = (s++ == 0) ? "+12025550123" : "Running late";
            else if (types[i] == boolean.class) args[i] = false;
            else if (types[i] == int.class) args[i] = 0;
            else if (types[i] == long.class) args[i] = 0L;
            else args[i] = null;
        }
        target.setAccessible(true);
        try {
            target.invoke(null, args);
        } catch (InvocationTargetException e) {
            throw new AssertionError("GeminiSmsInterceptService." + hook
                    + " must be a no-op when the service is not running", e.getCause());
        }
    }

    @Test
    public void service_asksPolicyWithItsCache_thenClearsCacheAndWatchdog() throws IOException {
        String src = code(SERVICE);
        int at = src.indexOf("GeminiCachePolicy.consumeOnReview(");
        assertTrue("GeminiSmsInterceptService must ask GeminiCachePolicy.consumeOnReview (R12a)",
                at >= 0);
        String method = AutoSendWiringSourceTest.enclosingMethod(src, at);
        assertTrue("the policy is asked with the cached phone", method.contains("cachedPhone"));
        assertTrue("the policy is asked with the cached body", method.contains("cachedBody"));
        boolean clearsViaHelper = method.contains("clearSmsCache()")
                && clearSmsCacheClearsEverything(src);
        boolean clearsInline = method.matches("(?s).*cachedPhone\\s*=\\s*null.*")
                && method.matches("(?s).*cachedBody\\s*=\\s*null.*")
                && method.matches("(?s).*removeCallbacks\\s*\\(\\s*watchdogRunnable\\s*\\).*");
        assertTrue("when the policy says so, clear cachedPhone/cachedBody and cancel the watchdog",
                clearsViaHelper || clearsInline);
    }

    @Test
    public void service_neverLogsTheCachedOrReviewValuesInTheConsumePath() throws IOException {
        String src = code(SERVICE);
        int at = src.indexOf("GeminiCachePolicy.consumeOnReview(");
        assertTrue("consume path missing", at >= 0);
        String method = AutoSendWiringSourceTest.enclosingMethod(src, at);
        String hook = hookName(code(HANDLER));
        String hookBody = hook == null ? "" : AutoSendWiringSourceTest.javaMethod(src,
                "(?m)^\\s*(?:\\w+\\s+)*" + Pattern.quote(hook) + "\\s*\\(");
        for (String body : new String[]{method, hookBody}) {
            Matcher log = Pattern.compile("\\bLog\\s*\\.\\s*\\w\\s*\\(").matcher(body);
            while (log.find()) {
                int close = matchingParen(body, log.end() - 1);
                String call = body.substring(log.end(), close);
                assertFalse("R12a: never log the values: " + call.trim(),
                        call.matches("(?s).*(?i:phone|body|recipient).*"));
            }
        }
    }

    @Test
    public void policy_isPureJava() throws IOException {
        String src = code(POLICY);
        assertFalse("GeminiCachePolicy is pure: no android imports",
                src.matches("(?s).*\\bimport\\s+android\\..*"));
        assertTrue("GeminiCachePolicy uses the existing PhoneNumbers rule",
                src.contains("PhoneNumbers"));
    }

    // ------------------------------------------------------------------ helpers

    private static boolean clearSmsCacheClearsEverything(String src) {
        String m = AutoSendWiringSourceTest.javaMethod(src, "(?m)^\\s*private\\s+void\\s+clearSmsCache\\s*\\(");
        return m.matches("(?s).*cachedPhone\\s*=\\s*null.*")
                && m.matches("(?s).*cachedBody\\s*=\\s*null.*")
                && m.matches("(?s).*removeCallbacks\\s*\\(\\s*watchdogRunnable\\s*\\).*");
    }

    /** Index of the ')' matching the '(' at {@code open}. */
    private static int matchingParen(String s, int open) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') depth++;
            else if (c == ')' && --depth == 0) return i;
        }
        throw new AssertionError("unbalanced parentheses from " + open);
    }
}
