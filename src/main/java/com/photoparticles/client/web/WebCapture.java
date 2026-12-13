package com.photoparticles.client.web;

import com.photoparticles.PhotoParticlesMod;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;

/**
 * 用系统里的 Edge/Chrome 无头模式渲染网页，再通过 DevTools 协议把画面抓回来。
 * 页面是真实 Chromium 渲染的，支持脚本、样式、字体和滚动。
 */
public final class WebCapture {
    public record Result(int width, int height, int[] pixels) {
    }

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "photoparticles-web");
        thread.setDaemon(true);
        return thread;
    });

    private static final Object LOCK = new Object();
    private static Process process;
    private static CdpConnection connection;
    private static volatile boolean unsupported;
    private static volatile String lastError = "";

    private WebCapture() {
    }

    public static boolean supported() {
        return !unsupported && findBrowser() != null;
    }

    public static String lastError() {
        return lastError;
    }

    public static int maxSide() {
        return 1024;
    }

    /**
     * 抓取网页画面。回调在后台线程触发，调用方自己切回主线程。
     */
    public static CompletableFuture<Result> capture(String url, int viewportWidth, int viewportHeight,
                                                    double scrollFraction) {
        int width = Math.max(192, Math.min(1024, viewportWidth));
        int height = Math.max(144, Math.min(1024, viewportHeight));
        double fraction = Math.max(0.0D, Math.min(1.0D, scrollFraction));
        return CompletableFuture.supplyAsync(() -> {
            try {
                return captureNow(url, width, height, fraction);
            } catch (Throwable e) {
                lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                PhotoParticlesMod.LOGGER.error("web capture failed: " + url, e);
                throw new RuntimeException(lastError, e);
            }
        }, WORKER);
    }

    private static Result captureNow(String url, int width, int height, double fraction) throws Exception {
        CdpConnection cdp = connection();
        String targetId = null;
        try {
            String create = await(cdp.send("Target.createTarget", "{\"url\":\"about:blank\"}", null));
            targetId = jsonString(create, "targetId");
            if (targetId == null) {
                throw new IllegalStateException("浏览器没有返回页面 ID");
            }
            String attach = await(cdp.send("Target.attachToTarget",
                    "{\"targetId\":\"" + targetId + "\",\"flatten\":true}", null));
            String session = jsonString(attach, "sessionId");
            if (session == null) {
                throw new IllegalStateException("无法连接浏览器页面");
            }
            await(cdp.send("Emulation.setDeviceMetricsOverride",
                    "{\"width\":" + width + ",\"height\":" + height
                            + ",\"deviceScaleFactor\":1,\"mobile\":false}", session));
            await(cdp.send("Page.enable", null, session));
            await(cdp.send("Page.navigate", "{\"url\":\"" + escape(url) + "\"}", session));
            waitForLoad(cdp, session);
            sleep(600L);
            if (fraction > 0.0D) {
                String expression = "(function(){var d=document.scrollingElement||document.documentElement;"
                        + "var max=Math.max(0,d.scrollHeight-window.innerHeight);"
                        + "window.scrollTo(0,Math.round(max*" + String.format(java.util.Locale.ROOT, "%.4f", fraction)
                        + "));return max;})()";
                await(cdp.send("Runtime.evaluate",
                        "{\"expression\":\"" + escape(expression) + "\",\"returnByValue\":true}", session));
                sleep(350L);
            }
            String shot = await(cdp.send("Page.captureScreenshot", "{\"format\":\"png\"}", session));
            String data = jsonString(shot, "data");
            if (data == null) {
                throw new IllegalStateException("浏览器没有返回截图");
            }
            byte[] png = Base64.getDecoder().decode(data);
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
            if (image == null) {
                throw new IllegalStateException("截图解码失败");
            }
            int imageWidth = image.getWidth();
            int imageHeight = image.getHeight();
            int[] pixels = new int[imageWidth * imageHeight];
            image.getRGB(0, 0, imageWidth, imageHeight, pixels, 0, imageWidth);
            return new Result(imageWidth, imageHeight, pixels);
        } finally {
            if (targetId != null) {
                try {
                    cdp.send("Target.closeTarget", "{\"targetId\":\"" + targetId + "\"}", null);
                } catch (Throwable ignored) {
                    // 关页失败不影响结果，下一次会重新开
                }
            }
        }
    }

    private static void waitForLoad(CdpConnection cdp, String session) throws Exception {
        long deadline = System.currentTimeMillis() + 20000L;
        while (System.currentTimeMillis() < deadline) {
            String response = await(cdp.send("Runtime.evaluate",
                    "{\"expression\":\"document.readyState\",\"returnByValue\":true}", session));
            if (response.contains("\"complete\"")) {
                return;
            }
            sleep(250L);
        }
    }

    private static String await(CompletableFuture<String> future) throws Exception {
        return future.get(30L, TimeUnit.SECONDS);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static synchronized CdpConnection connection() throws Exception {
        if (unsupported) {
            throw new IllegalStateException("没有找到可用的浏览器");
        }
        if (connection != null && process != null && process.isAlive()) {
            return connection;
        }
        closeBrowser();
        String browser = findBrowser();
        if (browser == null) {
            unsupported = true;
            throw new IllegalStateException("没有找到 Edge 或 Chrome");
        }
        Path profile = Path.of(System.getProperty("java.io.tmpdir"),
                "photoparticles-web-" + ProcessHandle.current().pid());
        Files.createDirectories(profile);
        List<String> command = new ArrayList<>();
        command.add(browser);
        command.add("--headless=new");
        command.add("--disable-gpu");
        command.add("--hide-scrollbars");
        command.add("--mute-audio");
        command.add("--no-first-run");
        command.add("--no-default-browser-check");
        command.add("--disable-extensions");
        command.add("--disable-sync");
        command.add("--remote-debugging-port=0");
        command.add("--user-data-dir=" + profile.toAbsolutePath());
        command.add("about:blank");
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        process = builder.start();
        Runtime.getRuntime().addShutdownHook(new Thread(WebCapture::closeBrowser, "photoparticles-web-shutdown"));

        Path portFile = profile.resolve("DevToolsActivePort");
        long deadline = System.currentTimeMillis() + 25000L;
        String port = null;
        String path = null;
        while (System.currentTimeMillis() < deadline && process.isAlive()) {
            if (Files.isRegularFile(portFile)) {
                List<String> lines = Files.readAllLines(portFile, StandardCharsets.UTF_8);
                if (lines.size() >= 2) {
                    port = lines.get(0).trim();
                    path = lines.get(1).trim();
                    break;
                }
            }
            sleep(200L);
        }
        if (port == null || path == null) {
            closeBrowser();
            throw new IllegalStateException("浏览器启动超时");
        }
        String wsUrl = "ws://127.0.0.1:" + port + path;
        HttpClient client = HttpClient.newHttpClient();
        CdpConnection cdp = new CdpConnection(null);
        WebSocket socket = client.newWebSocketBuilder()
                .buildAsync(URI.create(wsUrl), new Listener(cdp))
                .get(20L, TimeUnit.SECONDS);
        cdp.attach(socket);
        connection = cdp;
        return connection;
    }

    private static synchronized void closeBrowser() {
        if (connection != null) {
            try {
                connection.close();
            } catch (Throwable ignored) {
            }
            connection = null;
        }
        if (process != null) {
            try {
                process.destroy();
                if (!process.waitFor(3, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (Throwable ignored) {
            }
            process = null;
        }
    }

    private static String findBrowser() {
        String custom = System.getenv("PHOTOPARTICLES_BROWSER");
        List<String> candidates = new ArrayList<>();
        if (custom != null && !custom.isBlank()) {
            candidates.add(custom);
        }
        String local = System.getenv("LOCALAPPDATA");
        String programFiles = System.getenv("ProgramFiles");
        String programFilesX86 = System.getenv("ProgramFiles(x86)");
        if (programFiles != null) {
            candidates.add(programFiles + "\\Google\\Chrome\\Application\\chrome.exe");
            candidates.add(programFiles + "\\Microsoft\\Edge\\Application\\msedge.exe");
            candidates.add(programFiles + "\\BraveSoftware\\Brave-Browser\\Application\\brave.exe");
        }
        if (programFilesX86 != null) {
            candidates.add(programFilesX86 + "\\Google\\Chrome\\Application\\chrome.exe");
            candidates.add(programFilesX86 + "\\Microsoft\\Edge\\Application\\msedge.exe");
        }
        if (local != null) {
            candidates.add(local + "\\Google\\Chrome\\Application\\chrome.exe");
            candidates.add(local + "\\Microsoft\\Edge\\Application\\msedge.exe");
        }
        candidates.add("/usr/bin/google-chrome");
        candidates.add("/usr/bin/chromium");
        candidates.add("/usr/bin/chromium-browser");
        candidates.add("/usr/bin/microsoft-edge");
        candidates.add("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome");
        candidates.add("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge");
        for (String candidate : candidates) {
            try {
                if (Files.isRegularFile(Path.of(candidate))) {
                    return candidate;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static String escape(String value) {
        StringBuilder builder = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> builder.append("\\\\");
                case '"' -> builder.append("\\\"");
                case '\n' -> builder.append("\\n");
                case '\r' -> builder.append("\\r");
                case '\t' -> builder.append("\\t");
                default -> {
                    if (c < 0x20) {
                        builder.append(String.format("\\u%04x", (int) c));
                    } else {
                        builder.append(c);
                    }
                }
            }
        }
        return builder.toString();
    }

    /** 从返回的 JSON 里取第一个字符串字段，足够应付 DevTools 的固定结构。 */
    private static String jsonString(String json, String key) {
        String needle = "\"" + key + "\":\"";
        int start = json.indexOf(needle);
        if (start < 0) {
            return null;
        }
        int index = start + needle.length();
        StringBuilder builder = new StringBuilder();
        while (index < json.length()) {
            char c = json.charAt(index);
            if (c == '\\' && index + 1 < json.length()) {
                builder.append(json.charAt(index + 1));
                index += 2;
                continue;
            }
            if (c == '"') {
                return builder.toString();
            }
            builder.append(c);
            index++;
        }
        return null;
    }

    private static final class CdpConnection {
        private WebSocket socket;
        private final AtomicLong sequence = new AtomicLong();
        private final Map<Long, CompletableFuture<String>> pending = new ConcurrentHashMap<>();

        private CdpConnection(WebSocket socket) {
            this.socket = socket;
        }

        private void attach(WebSocket socket) {
            this.socket = socket;
        }

        private CompletableFuture<String> send(String method, String params, String sessionId) {
            long id = sequence.incrementAndGet();
            CompletableFuture<String> future = new CompletableFuture<>();
            pending.put(id, future);
            StringBuilder json = new StringBuilder(128);
            json.append("{\"id\":").append(id).append(",\"method\":\"").append(method).append('"');
            if (params != null) {
                json.append(",\"params\":").append(params);
            }
            if (sessionId != null) {
                json.append(",\"sessionId\":\"").append(sessionId).append('"');
            }
            json.append('}');
            WebSocket target = this.socket;
            if (target == null) {
                future.completeExceptionally(new IllegalStateException("浏览器连接未就绪"));
                return future;
            }
            target.sendText(json.toString(), true).exceptionally(error -> {
                CompletableFuture<String> removed = pending.remove(id);
                if (removed != null) {
                    removed.completeExceptionally(error);
                }
                return null;
            });
            return future;
        }

        private void close() {
            try {
                if (socket != null) {
                    socket.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
                }
            } catch (Throwable ignored) {
            }
        }

        private void handle(String text) {
            Long id = parseId(text);
            if (id == null) {
                return;
            }
            CompletableFuture<String> future = pending.remove(id);
            if (future != null) {
                future.complete(text);
            }
        }

        private void fail(Throwable error) {
            for (CompletableFuture<String> future : pending.values()) {
                future.completeExceptionally(error);
            }
            pending.clear();
            connection = null;
        }

        private Long parseId(String text) {
            int marker = text.indexOf("\"id\":");
            if (marker < 0) {
                return null;
            }
            int start = marker + 5;
            int end = start;
            while (end < text.length() && Character.isDigit(text.charAt(end))) {
                end++;
            }
            if (end == start) {
                return null;
            }
            try {
                return Long.parseLong(text.substring(start, end));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    private static final class Listener implements WebSocket.Listener {
        private final CdpConnection owner;
        private final StringBuilder message = new StringBuilder();

        private Listener(CdpConnection owner) {
            this.owner = owner;
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            message.append(data);
            if (last) {
                String text = message.toString();
                message.setLength(0);
                owner.handle(text);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            owner.fail(error);
        }
    }
}
