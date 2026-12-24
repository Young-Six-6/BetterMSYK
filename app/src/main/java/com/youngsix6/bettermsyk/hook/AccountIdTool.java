package com.youngsix6.bettermsyk.hook;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SNIServerName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

final class AccountIdTool {

    private static final String TAG = "[BetterMSYK]";
    private static final String WS_HOST = "ws.msyk.cn";
    private static final int WS_PORT = 443;
    private static final String WS_PATH = "/ws";
    private static final String WS_URL = "wss://ws.msyk.cn/ws";
    private static final String CODE = "QR_scanlogin";
    private static final String UPSTREAM =
            "https://padapp.msyk.cn//ws/common/webSocket/qRLoginReady";
    private static final String UPSTREAM_SINGLE =
            "https://padapp.msyk.cn/ws/common/webSocket/qRLoginReady";
    private static final String SIGN_PREFIX =
            "402881C0A157214F01A15C912D7714A0";
    private static final String LOGIN_URL = "https://www.msyk.cn/qRLogin";
    private static final long TIMEOUT_SECONDS = 12L;
    private static final int MAX_LOG_CHARS = 16000;

    private static final Map<Activity, Controller> CONTROLLERS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private AccountIdTool() {
    }

    static void attach(Activity activity, LinearLayout container) {
        Controller controller = new Controller(activity, container);
        CONTROLLERS.put(activity, controller);
        controller.build();
    }

    static void detach(Activity activity) {
        Controller controller = CONTROLLERS.remove(activity);
        if (controller != null) {
            controller.shutdown();
        }
    }

    private static final class Controller {
        private final Activity activity;
        private final LinearLayout host;

        private EditText userIdInput;
        private Button fetchButton;
        private ProgressBar progress;
        private TextView status;
        private TextView accountIdValue;
        private TextView loginUrlValue;
        private Button browserButton;
        private TextView logView;

        private volatile boolean running;
        private volatile boolean destroyed;
        private volatile WebSocketClient client;
        private String currentLoginUrl = "";

        Controller(Activity activity, LinearLayout host) {
            this.activity = activity;
            this.host = host;
        }

        void build() {
            host.removeAllViews();
            host.setBackgroundColor(Color.parseColor("#F7F9F7"));

            ScrollView scroll = new ScrollView(activity);
            scroll.setFillViewport(true);
            scroll.setClipToPadding(false);

            LinearLayout content = new LinearLayout(activity);
            content.setOrientation(LinearLayout.VERTICAL);
            int padding = dp(18);
            content.setPadding(padding, dp(16), padding, dp(24));
            scroll.addView(content, new ScrollView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            host.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));

            TextView heading = text("AccountID 工具", 24,
                    Color.parseColor("#18201B"));
            heading.setTypeface(Typeface.DEFAULT_BOLD);
            content.addView(heading);

            TextView intro = text(
                    "输入 userid，通过扫码登录 WebSocket 获取 accountId，"
                            + "并生成可直接在浏览器打开登录地址。",
                    13, Color.parseColor("#536158"));
            LinearLayout.LayoutParams introLp = matchWrapLp();
            introLp.topMargin = dp(6);
            content.addView(intro, introLp);

            LinearLayout inputCard = card();
            LinearLayout.LayoutParams inputCardLp = matchWrapLp();
            inputCardLp.topMargin = dp(16);
            content.addView(inputCard, inputCardLp);
            inputCard.addView(sectionTitle("1. 输入 User ID"));

            userIdInput = new EditText(activity);
            userIdInput.setHint("userid");
            userIdInput.setHintTextColor(Color.parseColor("#738078"));
            userIdInput.setTextColor(Color.parseColor("#18201B"));
            userIdInput.setSingleLine(true);
            userIdInput.setTextSize(16);
            userIdInput.setInputType(InputType.TYPE_CLASS_TEXT);
            userIdInput.setPadding(dp(14), 0, dp(14), 0);
            userIdInput.setBackground(roundedBackground(
                    Color.parseColor("#FFFFFF"), 12, 1,
                    Color.parseColor("#77857B")));
            LinearLayout.LayoutParams inputLp = matchWrapLp();
            inputLp.topMargin = dp(8);
            inputLp.height = dp(54);
            inputCard.addView(userIdInput, inputLp);

            fetchButton = filledButton("获取 AccountID");
            LinearLayout.LayoutParams fetchLp = matchWrapLp();
            fetchLp.topMargin = dp(10);
            inputCard.addView(fetchButton, fetchLp);
            fetchButton.setOnClickListener(v -> startFetch());

            LinearLayout statusSurface = new LinearLayout(activity);
            statusSurface.setOrientation(LinearLayout.HORIZONTAL);
            statusSurface.setGravity(Gravity.CENTER_VERTICAL);
            statusSurface.setPadding(dp(14), dp(12), dp(14), dp(12));
            statusSurface.setBackground(roundedBackground(
                    Color.parseColor("#E9F0EB"), 14, 0,
                    Color.TRANSPARENT));
            LinearLayout.LayoutParams statusSurfaceLp = matchWrapLp();
            statusSurfaceLp.topMargin = dp(12);
            content.addView(statusSurface, statusSurfaceLp);

            progress = new ProgressBar(activity);
            progress.setIndeterminate(true);
            progress.setIndeterminateTintList(ColorStateList.valueOf(
                    Color.parseColor("#386A4D")));
            progress.setVisibility(View.GONE);
            LinearLayout.LayoutParams progressLp =
                    new LinearLayout.LayoutParams(dp(26), dp(26));
            progressLp.rightMargin = dp(10);
            statusSurface.addView(progress, progressLp);

            status = text("就绪", 13, Color.parseColor("#34483B"));
            status.setTextIsSelectable(true);
            statusSurface.addView(status, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout resultCard = card();
            LinearLayout.LayoutParams resultCardLp = matchWrapLp();
            resultCardLp.topMargin = dp(14);
            content.addView(resultCard, resultCardLp);
            resultCard.addView(sectionTitle("2. 获取结果"));

            resultCard.addView(label("accountId"));
            accountIdValue = valueBox("—");
            LinearLayout.LayoutParams accountLp = matchWrapLp();
            accountLp.topMargin = dp(6);
            resultCard.addView(accountIdValue, accountLp);
            accountIdValue.setOnLongClickListener(v -> {
                copy("accountId", accountIdValue.getText().toString());
                return true;
            });

            TextView urlLabel = label("直接登录地址");
            LinearLayout.LayoutParams urlLabelLp = matchWrapLp();
            urlLabelLp.topMargin = dp(12);
            resultCard.addView(urlLabel, urlLabelLp);
            loginUrlValue = valueBox("—");
            loginUrlValue.setSingleLine(false);
            loginUrlValue.setHorizontallyScrolling(false);
            LinearLayout.LayoutParams urlLp = matchWrapLp();
            urlLp.topMargin = dp(6);
            resultCard.addView(loginUrlValue, urlLp);
            loginUrlValue.setOnLongClickListener(v -> {
                copy("直接登录地址", loginUrlValue.getText().toString());
                return true;
            });

            browserButton = filledButton("跳转浏览器");
            browserButton.setEnabled(false);
            LinearLayout.LayoutParams browserLp = matchWrapLp();
            browserLp.topMargin = dp(12);
            resultCard.addView(browserButton, browserLp);
            browserButton.setOnClickListener(v -> openBrowser());

            LinearLayout logCard = card();
            LinearLayout.LayoutParams logCardLp = matchWrapLp();
            logCardLp.topMargin = dp(14);
            content.addView(logCard, logCardLp);
            logCard.addView(sectionTitle("运行日志"));

            logView = text("", 11, Color.parseColor("#26332B"));
            logView.setTypeface(Typeface.MONOSPACE);
            logView.setTextIsSelectable(true);
            logView.setPadding(dp(12), dp(10), dp(12), dp(10));
            logView.setBackground(roundedBackground(
                    Color.parseColor("#FFFFFF"), 12, 1,
                    Color.parseColor("#DCE5DE")));

            ScrollView logScroll = new ScrollView(activity);
            logScroll.setFillViewport(false);
            logScroll.addView(logView, new ScrollView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams logLp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(160));
            logLp.topMargin = dp(8);
            logCard.addView(logScroll, logLp);
        }

        private void startFetch() {
            if (running || destroyed) {
                return;
            }
            String userId = userIdInput.getText().toString().trim();
            if (userId.isEmpty()) {
                userIdInput.setError("请输入 userid");
                return;
            }
            running = true;
            setRunningUi(true);
            currentLoginUrl = "";
            accountIdValue.setText("—");
            loginUrlValue.setText("—");
            browserButton.setEnabled(false);
            status.setText("正在连接 WebSocket…");
            status.setTextColor(Color.parseColor("#34483B"));
            logView.setText("");
            log("开始获取 userId=" + userId);
            new Thread(() -> fetch(userId),
                    "BetterMSYK-AccountId").start();
        }

        private void fetch(String userId) {
            Session session = new Session(this);
            WebSocketClient ws = new WebSocketClient(session);
            client = ws;
            try {
                log("连接 " + WS_URL);
                ws.connect();
                log("WebSocket 已连接，发送 " + CODE);
                ws.sendText(CODE);

                if (!session.uuidLatch.await(
                        TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    session.fail("等待 uuid 超时");
                    throw new IOException("等待 uuid 超时");
                }
                if (!session.error.get().isEmpty()) {
                    throw new IOException(session.error.get());
                }
                String uuid = session.uuid.get();
                if (uuid.isEmpty()) {
                    throw new IOException("uuid 为空");
                }
                log("收到 uuid=" + uuid);

                String salt = String.valueOf(System.currentTimeMillis());
                String sign = SIGN_PREFIX + userId;
                log("POST qRLoginReady userId=" + userId
                        + " salt=" + salt);
                PostResult post = postReady(uuid, userId, salt, sign);
                log("POST → HTTP " + post.code
                        + (post.body.isEmpty() ? "" : " " + post.body));

                if (!session.accountLatch.await(
                        TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    session.fail("等待 accountId 超时");
                    throw new IOException("等待 accountId 超时");
                }
                if (!session.error.get().isEmpty()) {
                    throw new IOException(session.error.get());
                }
                String accountId = session.accountId.get();
                if (accountId.isEmpty()) {
                    throw new IOException("accountId 为空");
                }
                String loginUrl = LOGIN_URL + "?accountId="
                        + Uri.encode(accountId);
                ui(() -> showSuccess(accountId, loginUrl));
            } catch (Throwable t) {
                String message = t.getMessage();
                if (message == null || message.trim().isEmpty()) {
                    message = t.getClass().getSimpleName();
                }
                final String finalMessage = message;
                ui(() -> showFailure(finalMessage));
            } finally {
                session.closed = true;
                ws.close();
                client = null;
                ui(() -> setRunningUi(false));
            }
        }

        private PostResult postReady(String uuid, String userId,
                                     String salt, String sign)
                throws IOException {
            PostResult first = postOnce(
                    UPSTREAM, uuid, userId, salt, sign);
            if (first.code == 400 || first.code == 404) {
                PostResult retry = postOnce(
                        UPSTREAM_SINGLE, uuid, userId, salt, sign);
                if (retry.code >= 200 && retry.code < 400) {
                    return retry;
                }
            }
            return first;
        }

        private PostResult postOnce(String base, String uuid, String userId,
                                    String salt, String sign)
                throws IOException {
            String query = "uuid=" + enc(uuid)
                    + "&code=" + enc(CODE)
                    + "&userId=" + enc(userId)
                    + "&s=msyk"
                    + "&salt=" + enc(salt)
                    + "&sign=" + enc(sign);
            URL url = new URL(base + "?" + query);
            HttpURLConnection connection =
                    (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(0);
            connection.setRequestProperty(
                    "Content-Type", "application/x-www-form-urlencoded");
            connection.setRequestProperty("User-Agent", "Mozilla/5.0");
            connection.setRequestProperty("Accept", "*/*");
            connection.setRequestProperty("Cache-Control", "no-cache");
            try {
                connection.getOutputStream().close();
                int code = connection.getResponseCode();
                InputStream stream = code >= 200 && code < 400
                        ? connection.getInputStream()
                        : connection.getErrorStream();
                return new PostResult(code, readStream(stream, 4096));
            } finally {
                connection.disconnect();
            }
        }

        private void showSuccess(String accountId, String loginUrl) {
            accountIdValue.setText(accountId);
            loginUrlValue.setText(loginUrl);
            currentLoginUrl = loginUrl;
            browserButton.setEnabled(true);
            status.setText("获取成功");
            status.setTextColor(Color.parseColor("#24633F"));
            log("accountId=" + accountId);
            log("登录地址=" + loginUrl);
        }

        private void showFailure(String message) {
            status.setText("失败：" + message);
            status.setTextColor(Color.parseColor("#BA1A1A"));
            log("失败：" + message);
        }

        private void setRunningUi(boolean busy) {
            progress.setVisibility(busy ? View.VISIBLE : View.GONE);
            fetchButton.setEnabled(!busy);
            userIdInput.setEnabled(!busy);
            if (busy) {
                browserButton.setEnabled(false);
            }
        }

        private void openBrowser() {
            if (currentLoginUrl.isEmpty()) {
                toast("尚未获取到登录地址");
                return;
            }
            try {
                Intent intent = new Intent(
                        Intent.ACTION_VIEW, Uri.parse(currentLoginUrl));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(intent);
                log("跳转浏览器: " + currentLoginUrl);
            } catch (Throwable t) {
                toast("无法打开浏览器："
                        + t.getClass().getSimpleName());
                log("打开浏览器失败: " + t);
            }
        }

        private void copy(String label, String value) {
            if (value == null || value.trim().isEmpty()
                    || "—".equals(value.trim())) {
                toast("暂无可复制内容");
                return;
            }
            try {
                ClipboardManager clipboard = (ClipboardManager)
                        activity.getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard == null) {
                    throw new IllegalStateException("剪贴板不可用");
                }
                clipboard.setPrimaryClip(
                        ClipData.newPlainText(label, value));
                toast(label + " 已复制");
            } catch (Throwable t) {
                toast("复制失败");
            }
        }

        private void log(String message) {
            String time = new SimpleDateFormat(
                    "HH:mm:ss", Locale.CHINA).format(new Date());
            String line = "[" + time + "] " + message + "\n";
            ui(() -> {
                if (logView == null) {
                    return;
                }
                CharSequence old = logView.getText();
                String text = old + line;
                if (text.length() > MAX_LOG_CHARS) {
                    text = text.substring(
                            text.length() - MAX_LOG_CHARS / 2);
                }
                logView.setText(text);
                View parent = (View) logView.getParent();
                if (parent instanceof ScrollView) {
                    parent.post(() -> ((ScrollView) parent)
                            .fullScroll(View.FOCUS_DOWN));
                }
            });
        }

        private void ui(Runnable action) {
            if (destroyed) {
                return;
            }
            activity.runOnUiThread(() -> {
                if (!destroyed && !activity.isFinishing()
                        && !activity.isDestroyed()) {
                    try {
                        action.run();
                    } catch (Throwable ignored) {
                    }
                }
            });
        }

        void shutdown() {
            destroyed = true;
            WebSocketClient ws = client;
            if (ws != null) {
                ws.close();
            }
        }

        private TextView label(String value) {
            TextView view = text(value, 12,
                    Color.parseColor("#66736B"));
            view.setTypeface(Typeface.DEFAULT_BOLD);
            return view;
        }

        private TextView valueBox(String value) {
            TextView view = text(value, 13,
                    Color.parseColor("#18201B"));
            view.setTypeface(Typeface.MONOSPACE);
            view.setTextIsSelectable(true);
            view.setPadding(dp(12), dp(10), dp(12), dp(10));
            view.setBackground(roundedBackground(
                    Color.parseColor("#EEF3EF"), 12, 1,
                    Color.parseColor("#DCE5DE")));
            view.setMinHeight(dp(44));
            return view;
        }

        private LinearLayout card() {
            LinearLayout layout = new LinearLayout(activity);
            layout.setOrientation(LinearLayout.VERTICAL);
            int padding = dp(16);
            layout.setPadding(padding, padding, padding, padding);
            layout.setBackground(roundedBackground(
                    Color.WHITE, 16, 1,
                    Color.parseColor("#DCE5DE")));
            layout.setElevation(dp(1));
            return layout;
        }

        private TextView sectionTitle(String value) {
            TextView view = text(value, 16,
                    Color.parseColor("#2B3A31"));
            view.setTypeface(Typeface.DEFAULT_BOLD);
            return view;
        }

        private TextView text(String value, int sp, int color) {
            TextView view = new TextView(activity);
            view.setText(value);
            view.setTextSize(sp);
            view.setTextColor(color);
            view.setLineSpacing(0, 1.12f);
            return view;
        }

        private Button filledButton(String value) {
            return styledButton(value,
                    Color.parseColor("#386A4D"), Color.WHITE,
                    Color.TRANSPARENT);
        }

        private Button styledButton(String value, int fillColor,
                                    int textColor, int strokeColor) {
            Button button = new Button(activity);
            button.setText(value);
            button.setAllCaps(false);
            button.setTextSize(14);
            button.setTypeface(Typeface.DEFAULT_BOLD);
            button.setMinHeight(dp(48));
            button.setPadding(dp(18), 0, dp(18), 0);

            int[][] textStates = new int[][]{
                    new int[]{-android.R.attr.state_enabled},
                    new int[]{}
            };
            button.setTextColor(new ColorStateList(textStates, new int[]{
                    Color.parseColor("#8A918C"), textColor
            }));

            StateListDrawable surfaces = new StateListDrawable();
            surfaces.addState(new int[]{-android.R.attr.state_enabled},
                    roundedBackground(Color.parseColor("#E1E4E1"),
                            24, 0, Color.TRANSPARENT));
            surfaces.addState(new int[]{},
                    roundedBackground(fillColor, 24,
                            strokeColor == Color.TRANSPARENT ? 0 : 1,
                            strokeColor));
            GradientDrawable mask = roundedBackground(
                    Color.WHITE, 24, 0, Color.TRANSPARENT);
            button.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(
                            Color.parseColor("#334E413C")),
                    surfaces, mask));
            return button;
        }

        private GradientDrawable roundedBackground(
                int color, int radiusDp, int strokeDp, int strokeColor) {
            GradientDrawable background = new GradientDrawable();
            background.setColor(color);
            background.setCornerRadius(dp(radiusDp));
            if (strokeDp > 0) {
                background.setStroke(dp(strokeDp), strokeColor);
            }
            return background;
        }

        private LinearLayout.LayoutParams matchWrapLp() {
            return new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        private int dp(int value) {
            return Math.round(value * activity.getResources()
                    .getDisplayMetrics().density);
        }

        private void toast(String message) {
            if (activity.isFinishing() || activity.isDestroyed()) {
                return;
            }
            Toast.makeText(activity, message,
                    Toast.LENGTH_SHORT).show();
        }
    }

    private static final class PostResult {
        final int code;
        final String body;

        PostResult(int code, String body) {
            this.code = code;
            this.body = body == null ? "" : body;
        }
    }

    private static String enc(String value) throws IOException {
        return URLEncoder.encode(value == null ? "" : value, "UTF-8");
    }

    private static String readStream(InputStream stream, int maxChars)
            throws IOException {
        if (stream == null) {
            return "";
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder result = new StringBuilder();
            char[] buffer = new char[1024];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                result.append(buffer, 0, read);
                if (result.length() >= maxChars) {
                    result.setLength(maxChars);
                    break;
                }
            }
            return result.toString();
        }
    }

    private static final class Session
            implements WebSocketClient.Listener {
        final CountDownLatch uuidLatch = new CountDownLatch(1);
        final CountDownLatch accountLatch = new CountDownLatch(1);
        final AtomicReference<String> uuid = new AtomicReference<>("");
        final AtomicReference<String> accountId =
                new AtomicReference<>("");
        final AtomicReference<String> error =
                new AtomicReference<>("");
        private final Controller controller;
        volatile boolean closed;

        Session(Controller controller) {
            this.controller = controller;
        }

        @Override
        public void onText(String raw) {
            try {
                JSONObject message = new JSONObject(raw);
                String statu = message.optString("statu", "");
                Object code = message.opt("code");
                if (code != null && code != JSONObject.NULL
                        && !CODE.equals(String.valueOf(code))) {
                    controller.log("忽略非 " + CODE + " 消息");
                    return;
                }
                if ("101".equals(statu)) {
                    controller.log("statu=101 连接初始化");
                    return;
                }
                if ("0".equals(statu)) {
                    String value = message.optString("uuid", "");
                    controller.log("statu=0 uuid=" + value);
                    if (!value.isEmpty()) {
                        uuid.set(value);
                        uuidLatch.countDown();
                    }
                    return;
                }
                if ("1".equals(statu)) {
                    String value = message.optString("accountId", "");
                    controller.log("statu=1 accountId="
                            + (value.isEmpty() ? "<空>" : value));
                    if (!value.isEmpty()) {
                        accountId.set(value);
                        accountLatch.countDown();
                    }
                    return;
                }
                if ("2".equals(statu)) {
                    controller.log("statu=2 已确认");
                    return;
                }
                controller.log("未处理状态: " + statu);
            } catch (Throwable t) {
                controller.log("解析 WebSocket 消息失败: "
                        + t.getClass().getSimpleName());
            }
        }

        @Override
        public void onClosed(String reason) {
            if (closed) {
                return;
            }
            controller.log("WebSocket 已关闭: " + reason);
            if (accountId.get().isEmpty()) {
                error.compareAndSet("", "WebSocket 已关闭");
            }
            uuidLatch.countDown();
            accountLatch.countDown();
        }

        @Override
        public void onFailure(Throwable t) {
            if (closed) {
                return;
            }
            String message = t.getMessage() == null
                    ? t.getClass().getSimpleName() : t.getMessage();
            controller.log("WebSocket 错误: " + message);
            if (accountId.get().isEmpty()) {
                error.compareAndSet("", "WebSocket 错误: " + message);
            }
            uuidLatch.countDown();
            accountLatch.countDown();
        }

        void fail(String message) {
            error.compareAndSet("", message);
            uuidLatch.countDown();
            accountLatch.countDown();
        }
    }

    private static final class WebSocketClient {
        interface Listener {
            void onText(String text);
            void onClosed(String reason);
            void onFailure(Throwable t);
        }

        private static final String WS_GUID =
                "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
        private final Listener listener;
        private final Object writeLock = new Object();
        private final SecureRandom random = new SecureRandom();
        private Socket socket;
        private InputStream input;
        private OutputStream output;
        private volatile boolean closed;

        WebSocketClient(Listener listener) {
            this.listener = listener;
        }

        void connect() throws Exception {
            SSLSocket ssl = (SSLSocket) SSLSocketFactory.getDefault()
                    .createSocket();
            ssl.connect(new InetSocketAddress(WS_HOST, WS_PORT), 15000);
            ssl.setSoTimeout(15000);
            try {
                SSLParameters parameters = ssl.getSSLParameters();
                parameters.setEndpointIdentificationAlgorithm("HTTPS");
                try {
                    parameters.setServerNames(
                            Collections.<SNIServerName>singletonList(
                                    new SNIHostName(WS_HOST)));
                } catch (Throwable ignored) {
                }
                ssl.setSSLParameters(parameters);
            } catch (Throwable ignored) {
            }
            ssl.startHandshake();
            socket = ssl;
            input = new BufferedInputStream(ssl.getInputStream());
            output = ssl.getOutputStream();

            byte[] nonce = new byte[16];
            random.nextBytes(nonce);
            String key = Base64.encodeToString(nonce, Base64.NO_WRAP);
            String request = "GET " + WS_PATH + " HTTP/1.1\r\n"
                    + "Host: " + WS_HOST + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + key + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n"
                    + "Origin: https://www.msyk.cn\r\n"
                    + "User-Agent: Mozilla/5.0\r\n"
                    + "\r\n";
            output.write(request.getBytes(
                    StandardCharsets.ISO_8859_1));
            output.flush();

            String statusLine = readHttpLine(input);
            if (statusLine == null
                    || !statusLine.startsWith("HTTP/1.1 101")) {
                throw new IOException("WebSocket 握手失败: " + statusLine);
            }
            Map<String, String> headers = new HashMap<>();
            String line;
            while ((line = readHttpLine(input)) != null
                    && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    headers.put(line.substring(0, colon)
                                    .trim().toLowerCase(Locale.ROOT),
                            line.substring(colon + 1).trim());
                }
            }
            String accept = headers.get("sec-websocket-accept");
            if (accept == null) {
                throw new IOException("WebSocket 缺少 Sec-WebSocket-Accept");
            }
            String expected = Base64.encodeToString(
                    MessageDigest.getInstance("SHA-1").digest(
                            (key + WS_GUID).getBytes(
                                    StandardCharsets.ISO_8859_1)),
                    Base64.NO_WRAP);
            if (!expected.equals(accept)) {
                throw new IOException("WebSocket Accept 校验失败");
            }
            Thread reader = new Thread(this::readLoop,
                    "BetterMSYK-WS-Reader");
            reader.setDaemon(true);
            reader.start();
        }

        void sendText(String text) throws IOException {
            sendFrame(0x1, text.getBytes(StandardCharsets.UTF_8));
        }

        private void sendFrame(int opcode, byte[] payload)
                throws IOException {
            synchronized (writeLock) {
                if (closed || output == null) {
                    throw new IOException("WebSocket 未连接");
                }
                ByteArrayOutputStream frame = new ByteArrayOutputStream();
                frame.write(0x80 | (opcode & 0x0F));
                int length = payload.length;
                if (length <= 125) {
                    frame.write(0x80 | length);
                } else if (length <= 65535) {
                    frame.write(0x80 | 126);
                    frame.write((length >>> 8) & 0xFF);
                    frame.write(length & 0xFF);
                } else {
                    frame.write(0x80 | 127);
                    long value = length;
                    for (int index = 7; index >= 0; index--) {
                        frame.write((int) ((value >>> (8 * index)) & 0xFF));
                    }
                }
                byte[] mask = new byte[4];
                random.nextBytes(mask);
                frame.write(mask);
                for (int index = 0; index < length; index++) {
                    frame.write(payload[index] ^ mask[index & 3]);
                }
                output.write(frame.toByteArray());
                output.flush();
            }
        }

        private void readLoop() {
            StringBuilder textBuffer = new StringBuilder();
            try {
                while (!closed) {
                    int first = input.read();
                    if (first < 0) {
                        break;
                    }
                    int second = input.read();
                    if (second < 0) {
                        break;
                    }
                    boolean fin = (first & 0x80) != 0;
                    int opcode = first & 0x0F;
                    boolean masked = (second & 0x80) != 0;
                    long length = second & 0x7F;
                    if (length == 126) {
                        length = ((long) (input.read() & 0xFF) << 8)
                                | (input.read() & 0xFF);
                    } else if (length == 127) {
                        length = 0;
                        for (int index = 0; index < 8; index++) {
                            length = (length << 8)
                                    | (input.read() & 0xFF);
                        }
                    }
                    if (length < 0
                            || length > 4L * 1024L * 1024L) {
                        throw new IOException("WebSocket 帧过大");
                    }
                    byte[] mask = null;
                    if (masked) {
                        mask = new byte[4];
                        readFully(input, mask);
                    }
                    byte[] payload = new byte[(int) length];
                    readFully(input, payload);
                    if (masked) {
                        for (int index = 0;
                             index < payload.length; index++) {
                            payload[index] ^= mask[index & 3];
                        }
                    }
                    if (opcode == 0x8) {
                        if (!closed) {
                            listener.onClosed("收到关闭帧");
                        }
                        break;
                    }
                    if (opcode == 0x9) {
                        try {
                            sendFrame(0xA, payload);
                        } catch (IOException ignored) {
                        }
                        continue;
                    }
                    if (opcode == 0x1 || opcode == 0x0) {
                        textBuffer.append(new String(
                                payload, StandardCharsets.UTF_8));
                        if (fin) {
                            String text = textBuffer.toString();
                            textBuffer.setLength(0);
                            try {
                                listener.onText(text);
                            } catch (Throwable t) {
                                ModuleLog.record(TAG
                                        + " ws message handler failed: "
                                        + t.getClass().getSimpleName());
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                if (!closed) {
                    listener.onFailure(t);
                }
            } finally {
                closeQuietly();
            }
        }

        void close() {
            closed = true;
            closeQuietly();
        }

        private void closeQuietly() {
            try {
                if (socket != null) {
                    socket.close();
                }
            } catch (Throwable ignored) {
            }
            socket = null;
            input = null;
            output = null;
        }
    }

    private static String readHttpLine(InputStream stream)
            throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int value;
        while ((value = stream.read()) != -1) {
            if (value == '\n') {
                break;
            }
            if (value != '\r') {
                buffer.write(value);
            }
        }
        if (value == -1 && buffer.size() == 0) {
            return null;
        }
        return new String(buffer.toByteArray(),
                StandardCharsets.ISO_8859_1);
    }

    private static void readFully(InputStream stream, byte[] buffer)
            throws IOException {
        int offset = 0;
        while (offset < buffer.length) {
            int read = stream.read(
                    buffer, offset, buffer.length - offset);
            if (read < 0) {
                throw new EOFException("WebSocket 连接已断开");
            }
            offset += read;
        }
    }
}
