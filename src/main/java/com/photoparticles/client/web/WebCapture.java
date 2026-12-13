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
    private static volatile long lastUsed = System.currentTimeMillis();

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
            lastUsed = System.currentTimeMillis();
            try {
                return captureNow(url, width, height, fraction);
            } catch (Throwable e) {
                lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                PhotoParticlesMod.LOGGER.error("web capture failed: " + url, e);
                throw new RuntimeException(lastError, e);
            } finally {
                lastUsed = System.currentTimeMillis();
            }
        }, WORKER);
    }

    /** 一段时间没抓图就把浏览器关掉，别让无头进程一直占内存。 */
    public static void closeIfIdle(long idleMillis) {
        if (connection == null && process == null) {
            return;
        }
        if (System.currentTimeMillis() - lastUsed < idleMillis) {
            return;
        }
        synchronized (LOCK) {
            if (connection != null && System.currentTimeMillis() - lastUsed < idleMillis) {
                return;
            }
            closeBrowser();
        }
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
        Throwable lastFailure = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                return launch(browser);
            } catch (Throwable e) {
                lastFailure = e;
                PhotoParticlesMod.LOGGER.warn("browser launch attempt {} failed: {}", attempt + 1, e.toString());
                closeBrowser();
                sleep(500L);
            }
        }
        throw new IllegalStateException("浏览器启动失败："
                + (lastFailure == null ? "未知原因" : lastFailure.getMessage()));
    }

    /**
     * 自己挑一个空闲端口交给浏览器，然后轮询 HTTP 接口等它真正就绪。
     * 不依赖配置目录里的 DevToolsActivePort：Edge 的启动外壳会自我重启并先退出，
     * 按进程存活或端口文件判断很容易误判成启动失败。
     */
    private static CdpConnection launch(String browser) throws Exception {
        int port = freePort();
        Path profile = Path.of(System.getProperty("java.io.tmpdir"),
                "photoparticles-web-" + ProcessHandle.current().pid() + "-" + System.currentTimeMillis());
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
        // 关掉后台服务，别让无头实例在游戏旁边常驻一堆网络/索引进程
        command.add("--disable-background-networking");
        command.add("--disable-component-update");
        command.add("--disable-default-apps");
        command.add("--disable-breakpad");
        command.add("--disable-domain-reliability");
        command.add("--disable-client-side-phishing-detection");
        command.add("--metrics-recording-only");
        command.add("--no-pings");
        command.add("--renderer-process-limit=1");
        command.add("--js-flags=--max-old-space-size=256");
        command.add("--remote-debugging-port=" + port);
        command.add("--user-data-dir=" + profile.toAbsolutePath());
        command.add("about:blank");
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        process = builder.start();
        Runtime.getRuntime().addShutdownHook(new Thread(WebCapture::closeBrowser, "photoparticles-web-shutdown"));

        String versionJson = waitForDevTools(port);
        String wsUrl = jsonString(versionJson, "webSocketDebuggerUrl");
        if (wsUrl == null || wsUrl.isEmpty()) {
            throw new IllegalStateException("浏览器没有开放调试接口");
        }
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(3))
                .build();
        CdpConnection cdp = new CdpConnection(null);
        WebSocket socket = client.newWebSocketBuilder()
                .buildAsync(URI.create(wsUrl), new Listener(cdp))
                .get(20L, TimeUnit.SECONDS);
        cdp.attach(socket);
        connection = cdp;
        return connection;
    }

    private static String waitForDevTools(int port) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(2))
                .build();
        URI uri = URI.create("http://127.0.0.1:" + port + "/json/version");
        long deadline = System.currentTimeMillis() + 45000L;
        String lastError = "";
        while (System.currentTimeMillis() < deadline) {
            try {
                java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(uri)
                        .timeout(java.time.Duration.ofSeconds(2))
                        .GET()
                        .build();
                java.net.http.HttpResponse<String> response =
                        client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200 && response.body().contains("webSocketDebuggerUrl")) {
                    return response.body();
                }
                lastError = "HTTP " + response.statusCode();
            } catch (Throwable e) {
                lastError = e.getClass().getSimpleName();
            }
            sleep(250L);
        }
        throw new IllegalStateException("浏览器在 45 秒内没有就绪（" + lastError + "）");
    }

    private static int freePort() throws Exception {
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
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
                process.descendants().forEach(ProcessHandle::destroyForcibly);
            } catch (Throwable ignored) {
            }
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

    /** 从返回的 JSON 里取字符串字段，允许冒号前后有空白（Edge 的 /json/version 是带缩进的）。 */
    private static String jsonString(String json, String key) {
        String needle = "\"" + key + "\"";
        int start = json.indexOf(needle);
        if (start < 0) {
            return null;
        }
        int index = start + needle.length();
        while (index < json.length() && Character.isWhitespace(json.charAt(index))) {
            index++;
        }
        if (index >= json.length() || json.charAt(index) != ':') {
            return null;
        }
        index++;
        while (index < json.length() && Character.isWhitespace(json.charAt(index))) {
            index++;
        }
        if (index >= json.length() || json.charAt(index) != '"') {
            return null;
        }
        index++;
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
