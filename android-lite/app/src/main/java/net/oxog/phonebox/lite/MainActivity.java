package net.oxog.phonebox.lite;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The panel. Five dashboards (swipe left/right): Overview, Big Clock, PC Monitor, Music and AI; seven themes with
 * drawn backgrounds; three sizes; an optional night mode. Everything is built in code with framework views, and only the dashboard on screen exists,
 * so it runs light on Android 4.4 tablets with 1 GB of RAM.
 */
public final class MainActivity extends Activity implements StreamClient.Listener {
    private static final long WEATHER_EVERY_MS = 15 * 60_000L;
    static final int OVERVIEW = 0, CLOCK = 1, MONITOR = 2, MUSIC = 3, AI = 4, GAMING = 5, WEATHER = 6;
    static final String[] DASHBOARDS = { "Overview", "Big Clock", "PC Monitor", "Music", "AI", "Gaming & Stream", "Weather" };
    static final String[] SIZES = { "Small", "Normal", "Large" };
    static final float[] SCALES = { 0.76f, 0.88f, 1.0f };

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService web = Executors.newSingleThreadExecutor();
    // media buttons get their own thread, so a slow request (album art, settings) never holds them up
    private final ExecutorService controls = Executors.newSingleThreadExecutor();
    private String flash; // a short message on the status line (e.g. a media button that failed)
    private long flashUntil;
    private Agent agent;
    private StreamClient stream;
    private SharedPreferences ui;
    private GestureDetector swipe;

    // settings from the computer (/api/config)
    private long cfgVersion = -1;
    private boolean showSeconds = true;
    private String hour12 = "auto";
    private String city = "";
    private double lat = Double.NaN, lon = Double.NaN;

    // data, kept across rebuilds (rotation, theme and dashboard changes)
    private JSONObject lastState;
    private final History hCpu = new History(), hGpu = new History(), hRam = new History(), hNet = new History(), hPing = new History();

    // Gaming & Stream dashboard: OBS and Discord (polled while it is on screen)
    private JSONObject obsData, discordData;
    private long lastStreamPoll;
    private boolean streamPolling;
    private Weather.Now weather;
    private boolean weatherFailed, weatherLoading;
    private long weatherFor, lastWeatherTry;
    private Bitmap art;
    private int artId = -1;
    private boolean online;
    private String offlineDetail = "Connecting…";

    // AI dashboard: coding sessions (the stream's "work" event) and usage limits (/api/quotas)
    private JSONArray sessionsData;
    private boolean workSeen;
    private JSONArray quotaData;
    private String quotaMessage = "Loading…";
    private long lastQuotaFetch;
    private boolean quotaLoading;

    // media position, advanced locally between updates
    private long mediaPos, mediaDur, mediaAt;
    private boolean mediaPlaying, mediaPresent;

    // night mode
    private boolean nightActive;
    private boolean nightSkipped; // the user left night mode for this night (by choosing a theme)
    private int nightDashboard = CLOCK;

    // views of the dashboard on screen (null when it doesn't have them)
    private TextView clock, date, wxTemp, wxDesc, wxRange, wxFeels, status, sysInfo, miniClock;
    private WeatherIcon wxIcon;
    private Tile cpu, gpu, ram, net;
    private Views.DiskBars disks;
    private ImageView artView;
    private TextView mTitle, mArtist, mTime;
    private Views.Meter mProgress;
    private Views.MediaButton mPlay;
    private Views.Dot dot;
    private View mediaButtons;
    private String clockSample = "00:00:00";
    private AiViews.Limits limitsView;
    private AiViews.Sessions sessionsView;
    private TextView sessionsTitle;
    // Gaming & Stream
    private TextView gpuDetail, obsLive, obsRec, obsInfo, dcChannel, dcSelf;
    private Tile ping;
    private LinearLayout obsButtons, dcButtons;
    private String obsButtonsKey = "", dcButtonsKey = "";
    private ExtraViews.Members dcMembers;
    // Weather
    private ExtraViews.Forecast forecast;
    private ExtraViews.MoonView moonView;
    private TextView wxSun, moonName, moonInfo;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        agent = new Agent(this);
        ui = getSharedPreferences("ui", MODE_PRIVATE);
        if (!agent.paired()) {
            startActivity(new Intent(this, PairActivity.class));
            finish();
            return;
        }
        stream = new StreamClient(agent, this);
        swipe = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (a == null || b == null) return false;
                float dx = b.getX() - a.getX(), dy = b.getY() - a.getY();
                if (Math.abs(dx) < Views.dp(MainActivity.this, 90) || Math.abs(dx) < Math.abs(dy) * 1.5f) return false;
                showDashboard((dashboard() + (dx < 0 ? 1 : DASHBOARDS.length - 1)) % DASHBOARDS.length);
                return true;
            }
        });
        nightActive = isNightNow();
        build();
    }

    @Override protected void onResume() {
        super.onResume();
        if (stream == null) return;
        if (!agent.paired()) { startActivity(new Intent(this, PairActivity.class)); finish(); return; }
        immersive();
        stream.start();
        loadConfig();
        main.post(tick);
    }

    @Override protected void onPause() {
        super.onPause();
        if (stream != null) stream.stop();
        main.removeCallbacks(tick);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
        web.shutdownNow();
        controls.shutdownNow();
        artLoader.shutdownNow();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        if (swipe != null) swipe.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) immersive();
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        build();
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    // ------------------------------------------------------------------ settings

    private int dashboard() {
        int d = nightActive ? nightDashboard : ui.getInt("dash", OVERVIEW);
        return d >= 0 && d < DASHBOARDS.length ? d : OVERVIEW;
    }

    private int sizeIndex() { return Math.max(0, Math.min(SIZES.length - 1, ui.getInt("size", 1))); }

    private Theme theme() { return nightActive ? Theme.amoled() : Theme.byId(ui.getString("theme", "midnight")); }

    private void showDashboard(int d) {
        if (nightActive) nightDashboard = d; else ui.edit().putInt("dash", d).commit();
        build();
        if (d == AI) fetchQuotas(false);
        if (d == GAMING) pollStream(false);
    }

    private boolean nightOn() { return ui.getBoolean("night", false); }
    private int nightFrom() { return ui.getInt("nightFrom", 23); }
    private int nightTo() { return ui.getInt("nightTo", 7); }

    private boolean isNightNow() {
        if (!nightOn()) return false;
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY), from = nightFrom(), to = nightTo();
        if (from == to) return false;
        return from < to ? (h >= from && h < to) : (h >= from || h < to);
    }

    private void checkNight() {
        boolean night = isNightNow();
        if (!night) nightSkipped = false;
        boolean n = night && !nightSkipped;
        if (n == nightActive) return;
        nightActive = n;
        nightDashboard = CLOCK;
        build();
    }

    private void applyBrightness() {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = nightActive ? 0.04f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lp);
    }

    // ------------------------------------------------------------------ layout

    private void clearViews() {
        clock = date = wxTemp = wxDesc = wxRange = wxFeels = status = sysInfo = miniClock = null;
        wxIcon = null;
        cpu = gpu = ram = net = null;
        disks = null;
        artView = null;
        mTitle = mArtist = mTime = null;
        mProgress = null;
        mPlay = null;
        dot = null;
        mediaButtons = null;
        limitsView = null;
        sessionsView = null;
        sessionsTitle = null;
        gpuDetail = obsLive = obsRec = obsInfo = dcChannel = dcSelf = null;
        ping = null;
        obsButtons = dcButtons = null;
        obsButtonsKey = dcButtonsKey = "";
        dcMembers = null;
        forecast = null;
        moonView = null;
        wxSun = moonName = moonInfo = null;
    }

    private void build() {
        Views.use(theme());
        Views.SCALE = SCALES[sizeIndex()];
        clearViews();
        applyBrightness();
        boolean land = getResources().getConfiguration().orientation != Configuration.ORIENTATION_PORTRAIT;
        View root;
        switch (dashboard()) {
            case CLOCK: root = buildClock(land); break;
            case MONITOR: root = buildMonitor(land); break;
            case MUSIC: root = buildMusic(land); break;
            case AI: root = buildAi(land); break;
            case GAMING: root = buildGaming(land); break;
            case WEATHER: root = buildWeather(land); break;
            default: root = buildOverview(land); break;
        }
        getWindow().getDecorView().setBackgroundColor(Views.T.bg);
        setContentView(root);
        renderClock();
        renderWeather();
        renderStatus();
        if (lastState != null) renderState(lastState, false); else renderEmpty();
        if (artView != null && art != null) artView.setImageBitmap(art);
        renderAi();
        renderStream();
        renderMoon();
    }

    private LinearLayout page(Context c) {
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(new Backdrop(c, Views.T));
        int gap = Views.dp(c, 12);
        root.setPadding(gap, gap, gap, gap);
        return root;
    }

    private int screenW() { return getResources().getDisplayMetrics().widthPixels; }
    private int screenH() { return getResources().getDisplayMetrics().heightPixels; }

    /** The largest text size (up to maxSp) at which sample fits in widthPx. */
    private float fitSp(String sample, float widthPx, float maxSp, boolean bold) {
        Paint p = new Paint();
        p.setTypeface(Views.face(bold));
        float scaled = getResources().getDisplayMetrics().scaledDensity;
        p.setTextSize(100 * scaled);
        float w = p.measureText(sample);
        if (w <= 0) return maxSp;
        // Views.text multiplies by the size setting, so the fit is divided by it here
        return Math.min(maxSp, 100 * widthPx / w / Views.SCALE);
    }

    private String clockPattern() {
        return use24h() ? (showSeconds ? "HH:mm:ss" : "HH:mm") : (showSeconds ? "h:mm:ss a" : "h:mm a");
    }

    private String sampleClock() {
        return use24h() ? (showSeconds ? "00:00:00" : "00:00") : (showSeconds ? "10:00:00 PM" : "10:00 PM");
    }

    private LinearLayout clockCard(Context c, float widthPx, float maxSp) {
        LinearLayout card = Views.card(c, null);
        card.setGravity(Gravity.CENTER);
        clockSample = sampleClock();
        clock = Views.text(c, fitSp(clockSample, widthPx - Views.dp(c, 36), maxSp, true), Views.T.text, true);
        clock.setGravity(Gravity.CENTER);
        date = Views.text(c, 18, Views.T.muted, false);
        date.setGravity(Gravity.CENTER);
        date.setPadding(0, Views.dp(c, 8), 0, 0);
        card.addView(clock);
        card.addView(date);
        card.setOnLongClickListener(menuOnLongClick);
        return card;
    }

    private LinearLayout weatherCard(Context c, int iconDp, float tempSp) {
        LinearLayout card = Views.card(c, null);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(weatherIcon(c, iconDp, Views.T.card));
        card.addView(weatherText(c, tempSp), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return card;
    }

    private View weatherIcon(Context c, int dp, int behind) {
        wxIcon = new WeatherIcon(c, dp);
        wxIcon.behind(behind);
        return wxIcon;
    }

    private LinearLayout weatherText(Context c, float tempSp) {
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(Views.dp(c, 12), 0, 0, 0);
        wxTemp = Views.text(c, tempSp, Views.T.text, true);
        wxDesc = Views.text(c, 16, Views.T.text, false);
        wxRange = Views.text(c, 14, Views.T.muted, false);
        wxFeels = Views.text(c, 14, Views.T.muted, false);
        wxDesc.setPadding(0, Views.dp(c, 6), 0, Views.dp(c, 4));
        t.addView(wxTemp);
        t.addView(wxDesc);
        t.addView(wxRange);
        t.addView(wxFeels);
        return t;
    }

    private LinearLayout statusRow(Context c, boolean details) {
        LinearLayout row = Views.row(c, 0);
        row.setPadding(Views.dp(c, 4), Views.dp(c, 10), Views.dp(c, 4), 0);
        dot = new Views.Dot(c);
        status = Views.text(c, 13, Views.T.muted, false);
        status.setPadding(Views.dp(c, 8), 0, Views.dp(c, 8), 0);
        status.setTag(details ? "details" : null);
        row.addView(dot);
        row.addView(status, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        AiViews.Gear gear = new AiViews.Gear(c);
        gear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMenu(); }
        });
        row.addView(gear);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dl.leftMargin = Views.dp(c, 8);
        row.addView(new PageDots(c, DASHBOARDS.length, dashboard()), dl);
        row.setOnLongClickListener(menuOnLongClick);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMenu(); }
        });
        return row;
    }

    private static void add(LinearLayout parent, View child, float weight, boolean horizontal, int gap) {
        LinearLayout.LayoutParams lp = horizontal
            ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
            : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, weight);
        if (horizontal) lp.rightMargin = gap; else lp.bottomMargin = gap;
        parent.addView(child, lp);
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    // --- Overview: clock, weather, four stats cards, Now Playing

    private View buildOverview(boolean land) {
        Context c = this;
        Theme t = Views.T;
        int gap = Views.dp(c, 12);
        LinearLayout root = page(c);
        float inner = screenW() - 2 * gap;
        float tileW = land ? (inner - 3 * gap) / 4f : (inner - gap) / 2f;
        float valueW = tileW - Views.dp(c, 28);

        LinearLayout clockCard = clockCard(c, land ? (inner - gap) * 3 / 5f : inner, land ? 84 : 72);
        LinearLayout wxCard = weatherCard(c, 72, 44);

        cpu = new Tile(c, "CPU", fitSp("100%", valueW, 34, true));
        cpu.chart(c, hCpu, t.cpu, t.track, 100, 0);
        gpu = new Tile(c, "GPU", fitSp("100%", valueW, 34, true));
        gpu.chart(c, hGpu, t.gpu, t.track, 100, 0);
        ram = new Tile(c, "RAM", fitSp("100%", valueW, 34, true));
        ram.meter(c, t.ram);
        disks = new Views.DiskBars(c, 12, 3);
        LinearLayout.LayoutParams dl = wrap();
        dl.topMargin = Views.dp(c, 10);
        ram.card.addView(disks, dl);
        net = new Tile(c, "Network", fitSp("↓ 12.4 MB/s", valueW, 30, true));
        net.chart(c, hNet, t.down, t.up, 0, 1_000_000);

        LinearLayout media = mediaCard(c, land ? 104 : 88, 22, 56);

        if (land) {
            LinearLayout top = Views.row(c, 0);
            add(top, clockCard, 3, true, gap);
            add(top, wxCard, 2, true, 0);
            LinearLayout stats = Views.row(c, 0);
            add(stats, cpu.card, 1, true, gap);
            add(stats, gpu.card, 1, true, gap);
            add(stats, ram.card, 1, true, gap);
            add(stats, net.card, 1, true, 0);
            add(root, top, 3f, false, gap);
            add(root, stats, 3.4f, false, gap);
            add(root, media, 2.4f, false, 0);
        } else {
            LinearLayout s1 = Views.row(c, 0), s2 = Views.row(c, 0);
            add(s1, cpu.card, 1, true, gap);
            add(s1, gpu.card, 1, true, 0);
            add(s2, ram.card, 1, true, gap);
            add(s2, net.card, 1, true, 0);
            add(root, clockCard, 2.2f, false, gap);
            add(root, wxCard, 1.6f, false, gap);
            add(root, s1, 2.2f, false, gap);
            add(root, s2, 2.4f, false, gap);
            add(root, media, 2.4f, false, 0);
        }
        root.addView(statusRow(c, true), wrap());
        return root;
    }

    // --- Big Clock: a huge clock, the date, the weather, one line of music

    private View buildClock(boolean land) {
        Context c = this;
        Theme t = Views.T;
        LinearLayout root = page(c);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setOnLongClickListener(menuOnLongClick);

        View top = new View(c);
        root.addView(top, new LinearLayout.LayoutParams(1, 0, 1f));

        clockSample = sampleClock();
        float w = screenW() - Views.dp(c, 48);
        clock = Views.text(c, fitSp(clockSample, w, land ? 220 : 150, true), t.text, true);
        clock.setGravity(Gravity.CENTER);
        root.addView(clock, wrap());
        date = Views.text(c, land ? 28 : 22, t.muted, false);
        date.setGravity(Gravity.CENTER);
        date.setPadding(0, Views.dp(c, 6), 0, Views.dp(c, 22));
        root.addView(date, wrap());

        LinearLayout wx = Views.row(c, Gravity.CENTER);
        wx.addView(weatherIcon(c, 64, t.bg));
        LinearLayout wt = weatherText(c, 40);
        wx.addView(wt);
        root.addView(wx, wrap());

        View bottom = new View(c);
        root.addView(bottom, new LinearLayout.LayoutParams(1, 0, 1f));

        mTitle = Views.text(c, 16, t.muted, false);
        mTitle.setGravity(Gravity.CENTER);
        root.addView(mTitle, wrap());
        root.addView(statusRow(c, false), wrap());
        return root;
    }

    // --- PC Monitor: bigger stats, every disk, system details

    private View buildMonitor(boolean land) {
        Context c = this;
        Theme t = Views.T;
        int gap = Views.dp(c, 12);
        LinearLayout root = page(c);
        float inner = screenW() - 2 * gap;
        float gridW = land ? (inner - gap) * 2 / 3f : inner;
        float valueW = (gridW - gap) / 2f - Views.dp(c, 28);

        cpu = new Tile(c, "CPU", fitSp("100%", valueW, 44, true));
        cpu.chart(c, hCpu, t.cpu, t.track, 100, 0);
        gpu = new Tile(c, "GPU", fitSp("100%", valueW, 44, true));
        gpu.chart(c, hGpu, t.gpu, t.track, 100, 0);
        ram = new Tile(c, "RAM", fitSp("100%", valueW, 44, true));
        ram.meter(c, t.ram);
        ram.chart(c, hRam, t.ram, t.track, 100, 0);
        net = new Tile(c, "Network", fitSp("↓ 12.4 MB/s", valueW, 36, true));
        net.chart(c, hNet, t.down, t.up, 0, 1_000_000);

        LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout r1 = Views.row(c, 0), r2 = Views.row(c, 0);
        add(r1, cpu.card, 1, true, gap);
        add(r1, gpu.card, 1, true, 0);
        add(r2, ram.card, 1, true, gap);
        add(r2, net.card, 1, true, 0);
        add(grid, r1, 1, false, gap);
        add(grid, r2, 1, false, 0);

        LinearLayout diskCard = Views.card(c, "Disks");
        disks = new Views.DiskBars(c, 14, 8);
        LinearLayout.LayoutParams dl = wrap();
        dl.topMargin = Views.dp(c, 10);
        diskCard.addView(disks, dl);

        LinearLayout sysCard = Views.card(c, "System");
        miniClock = Views.text(c, 30, t.text, true);
        miniClock.setPadding(0, Views.dp(c, 8), 0, Views.dp(c, 8));
        sysInfo = Views.text(c, 13, t.muted, false);
        sysInfo.setSingleLine(false);
        sysInfo.setMaxLines(8);
        sysInfo.setLineSpacing(0, 1.25f);
        sysCard.addView(miniClock);
        sysCard.addView(sysInfo);

        if (land) {
            LinearLayout body = Views.row(c, 0);
            LinearLayout side = new LinearLayout(c);
            side.setOrientation(LinearLayout.VERTICAL);
            add(side, diskCard, 1.1f, false, gap);
            add(side, sysCard, 1f, false, 0);
            add(body, grid, 2, true, gap);
            add(body, side, 1, true, 0);
            add(root, body, 1, false, 0);
        } else {
            add(root, grid, 3, false, gap);
            add(root, diskCard, 1.2f, false, gap);
            add(root, sysCard, 1.2f, false, 0);
        }
        root.addView(statusRow(c, false), wrap());
        return root;
    }

    // --- Music: big album art and big buttons

    private View buildMusic(boolean land) {
        Context c = this;
        Theme t = Views.T;
        int gap = Views.dp(c, 12);
        LinearLayout root = page(c);
        LinearLayout card = Views.card(c, null);
        card.setOrientation(land ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        int pad = Views.dp(c, 20);
        card.setPadding(pad, pad, pad, pad);

        int artSize = land ? screenH() - 2 * gap - Views.dp(c, 40) - 2 * pad - Views.dp(c, 30)
                           : Math.min(screenW() - 2 * gap - 2 * pad - Views.dp(c, 60), screenH() / 2);
        artSize = Math.max(Views.dp(c, 96), artSize);
        card.addView(artBox(c), new LinearLayout.LayoutParams(artSize, artSize));

        LinearLayout text = new LinearLayout(c);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(land ? Views.dp(c, 28) : 0, land ? 0 : Views.dp(c, 20), 0, 0);
        miniClock = Views.text(c, 15, t.muted, false);
        TextView label = Views.text(c, 13, t.title, true);
        label.setText(Views.label("Now playing"));
        label.setPadding(0, Views.dp(c, 18), 0, 0);
        mTitle = Views.text(c, 30, t.text, true);
        mTitle.setSingleLine(false);
        mTitle.setMaxLines(2);
        mTitle.setPadding(0, Views.dp(c, 10), 0, Views.dp(c, 6));
        mArtist = Views.text(c, 18, t.muted, false);
        mProgress = new Views.Meter(c, t.button);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Views.dp(c, 8));
        pl.topMargin = Views.dp(c, 18);
        mTime = Views.text(c, 14, t.muted, false);
        mTime.setPadding(0, Views.dp(c, 8), 0, Views.dp(c, 18));
        text.addView(miniClock);
        text.addView(label);
        text.addView(mTitle);
        text.addView(mArtist);
        text.addView(mProgress, pl);
        text.addView(mTime);
        text.addView(buttons(c, 72, 18));
        card.addView(text, land ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) : wrap());

        add(root, card, 1, false, 0);
        root.addView(statusRow(c, false), wrap());
        return root;
    }

    // --- AI: usage limits of the subscriptions and the coding sessions

    private View buildAi(boolean land) {
        Context c = this;
        int gap = Views.dp(c, 12);
        LinearLayout root = page(c);

        LinearLayout limits = Views.card(c, "Usage limits");
        limitsView = new AiViews.Limits(c);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        ll.topMargin = Views.dp(c, 10);
        limits.addView(limitsView, ll);

        LinearLayout sessions = Views.card(c, null);
        sessionsTitle = Views.text(c, 12, Views.T.title, true);
        sessionsTitle.setText(Views.label("Sessions"));
        sessions.addView(sessionsTitle);
        sessionsView = new AiViews.Sessions(c);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        sl.topMargin = Views.dp(c, 10);
        sessions.addView(sessionsView, sl);

        if (land) {
            LinearLayout body = Views.row(c, 0);
            add(body, limits, 1f, true, gap);
            add(body, sessions, 1.15f, true, 0);
            add(root, body, 1, false, 0);
        } else {
            add(root, limits, 1f, false, gap);
            add(root, sessions, 1.3f, false, 0);
        }
        root.addView(statusRow(c, false), wrap());
        return root;
    }

    private void renderAi() {
        if (limitsView != null) limitsView.set(quotaData, quotaMessage);
        if (sessionsView != null) {
            sessionsView.set(sessionsData, workSeen ? "No coding sessions right now" : "Waiting for the computer…");
            int n = sessionsView.count(), active = sessionsView.busyCount();
            sessionsTitle.setText(Views.label("Sessions") + (n > 0 ? "  ·  " + active + " active / " + n : ""));
        }
    }

    private void fetchQuotas(boolean onlyIfStale) {
        long now = System.currentTimeMillis();
        if (quotaLoading || (onlyIfStale && now - lastQuotaFetch < 60_000)) return;
        quotaLoading = true;
        lastQuotaFetch = now;
        io.execute(new Runnable() {
            @Override public void run() {
                JSONArray got = null;
                String msg;
                try {
                    JSONObject j = new JSONObject(agent.getText("/api/quotas"));
                    got = j.optJSONArray("providers");
                    msg = got == null || got.length() == 0
                        ? "No subscriptions found. Sign in to Claude Code or Codex on the computer." : "";
                } catch (Exception e) {
                    msg = "Can't read the usage limits from the computer.";
                }
                final JSONArray data = got;
                final String message = msg;
                main.post(new Runnable() {
                    @Override public void run() {
                        quotaLoading = false;
                        if (data != null) quotaData = data;
                        quotaMessage = message;
                        renderAi();
                    }
                });
            }
        });
    }

    // --- Gaming & Stream: the GPU in detail, CPU, ping, OBS and Discord

    private View buildGaming(boolean land) {
        Context c = this;
        Theme t = Views.T;
        int gap = Views.dp(c, 12);
        LinearLayout root = page(c);
        float inner = screenW() - 2 * gap;
        float colW = land ? (inner - 2 * gap) / 3.3f : (inner - gap) / 2f;

        gpu = new Tile(c, "GPU", fitSp("100%", colW * 1.3f - Views.dp(c, 28), 40, true));
        gpuDetail = Views.text(c, 12, t.muted, false);
        gpuDetail.setSingleLine(false);
        gpuDetail.setMaxLines(3);
        gpuDetail.setLineSpacing(0, 1.2f);
        gpuDetail.setPadding(0, Views.dp(c, 4), 0, 0);
        gpu.card.addView(gpuDetail);
        gpu.chart(c, hGpu, t.gpu, t.track, 100, 0);
        cpu = new Tile(c, "CPU", fitSp("100%", colW - Views.dp(c, 28), 40, true));
        cpu.chart(c, hCpu, t.cpu, t.track, 100, 0);
        ping = new Tile(c, "Ping", fitSp("999 ms", colW - Views.dp(c, 28), 40, true));
        ping.chart(c, hPing, t.down, t.track, 0, 50);

        LinearLayout obs = Views.card(c, "OBS");
        obsLive = Views.text(c, 22, t.text, true);
        obsLive.setPadding(0, Views.dp(c, 8), 0, Views.dp(c, 2));
        obsRec = Views.text(c, 15, t.muted, false);
        obsInfo = Views.text(c, 13, t.muted, false);
        obsInfo.setSingleLine(false);
        obsInfo.setMaxLines(2);
        obsInfo.setPadding(0, Views.dp(c, 4), 0, 0);
        obsButtons = Views.row(c, 0);
        obs.addView(obsLive);
        obs.addView(obsRec);
        obs.addView(obsInfo);
        obs.addView(new View(c), new LinearLayout.LayoutParams(1, 0, 1f));
        obs.addView(scrollRow(c, obsButtons), wrap());

        LinearLayout dc = Views.card(c, "Discord");
        dcChannel = Views.text(c, 16, t.text, true);
        dcChannel.setPadding(0, Views.dp(c, 8), 0, Views.dp(c, 2));
        dcSelf = Views.text(c, 13, t.muted, false);
        dcMembers = new ExtraViews.Members(c);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        ml.topMargin = Views.dp(c, 6);
        dcButtons = Views.row(c, 0);
        dc.addView(dcChannel);
        dc.addView(dcSelf);
        dc.addView(dcMembers, ml);
        dc.addView(dcButtons, wrap());

        if (land) {
            LinearLayout top = Views.row(c, 0), bottom = Views.row(c, 0);
            add(top, gpu.card, 1.3f, true, gap);
            add(top, cpu.card, 1f, true, gap);
            add(top, ping.card, 1f, true, 0);
            add(bottom, obs, 1.15f, true, gap);
            add(bottom, dc, 1f, true, 0);
            add(root, top, 1.15f, false, gap);
            add(root, bottom, 1f, false, 0);
        } else {
            LinearLayout r1 = Views.row(c, 0);
            add(r1, cpu.card, 1, true, gap);
            add(r1, ping.card, 1, true, 0);
            add(root, gpu.card, 1.2f, false, gap);
            add(root, r1, 1f, false, gap);
            add(root, obs, 1f, false, gap);
            add(root, dc, 1.1f, false, 0);
        }
        root.addView(statusRow(c, false), wrap());
        return root;
    }

    private static View scrollRow(Context c, LinearLayout row) {
        android.widget.HorizontalScrollView sv = new android.widget.HorizontalScrollView(c);
        sv.setHorizontalScrollBarEnabled(false);
        sv.addView(row);
        return sv;
    }

    private void pollStream(boolean onlyIfDue) {
        long now = System.currentTimeMillis();
        if (streamPolling || (onlyIfDue && now - lastStreamPoll < 2000)) return;
        streamPolling = true;
        lastStreamPoll = now;
        io.execute(new Runnable() {
            @Override public void run() {
                JSONObject o = null, d = null;
                try { o = new JSONObject(agent.getText("/api/obs")); } catch (Exception ignored) {}
                try { d = new JSONObject(agent.getText("/api/discord")); } catch (Exception ignored) {}
                final JSONObject obs = o, dc = d;
                main.post(new Runnable() {
                    @Override public void run() {
                        streamPolling = false;
                        if (obs != null) obsData = obs;
                        if (dc != null) discordData = dc;
                        renderStream();
                    }
                });
            }
        });
    }

    private TextView chip(String text, boolean on, final String path) {
        TextView b = ExtraViews.chip(this, text, on);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                send(path);
                main.postDelayed(new Runnable() { @Override public void run() { pollStream(false); } }, 600);
            }
        });
        return b;
    }

    private void addChip(LinearLayout row, TextView chip) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Views.dp(this, 8);
        row.addView(chip, lp);
    }

    private static String hms(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60);
    }

    private void renderStream() {
        Theme t = Views.T;
        if (obsLive != null) {
            JSONObject snap = obsData == null ? null : obsData.optJSONObject("snapshot");
            boolean enabled = obsData != null && obsData.optBoolean("enabled", false);
            boolean control = obsData != null && obsData.optBoolean("control", false);
            if (obsData == null) {
                obsLive.setText("…"); obsRec.setText(""); obsInfo.setText("");
            } else if (!enabled) {
                obsLive.setTextColor(t.muted);
                obsLive.setText("Off");
                obsRec.setText("");
                obsInfo.setText("Turn on OBS in PhoneBox's settings on the computer.");
            } else if (snap == null || !snap.optBoolean("connected", false)) {
                obsLive.setTextColor(t.muted);
                obsLive.setText("Not connected");
                obsRec.setText("");
                String err = snap == null || snap.isNull("error") ? "" : snap.optString("error", "");
                obsInfo.setText(err.length() > 0 ? err : "Is OBS running, with its WebSocket server on?");
            } else {
                boolean live = snap.optBoolean("streaming", false), rec = snap.optBoolean("recording", false);
                obsLive.setTextColor(live ? t.bad : t.muted);
                obsLive.setText(live ? "● LIVE  " + hms(snap.optLong("streamMs", 0)) : "Offline");
                obsRec.setTextColor(rec ? t.bad : t.muted);
                obsRec.setText(rec ? (snap.optBoolean("recordPaused", false) ? "REC paused  " : "● REC  ") + hms(snap.optLong("recordMs", 0)) : "Not recording");
                String scene = snap.isNull("scene") ? "" : snap.optString("scene", "");
                Object mic = snap.opt("micMuted");
                String micText = mic instanceof Boolean ? ((Boolean) mic ? "Mic muted" : "Mic on") : "";
                obsInfo.setText(join(scene.length() > 0 ? "Scene: " + scene : "", micText));
                JSONArray scenes = snap.optJSONArray("scenes");
                String key = control + "|" + scene + "|" + mic + "|" + rec + "|" + (scenes == null ? "" : scenes.toString());
                if (!key.equals(obsButtonsKey)) {
                    obsButtonsKey = key;
                    obsButtons.removeAllViews();
                    if (control) {
                        if (mic instanceof Boolean) addChip(obsButtons, chip((Boolean) mic ? "Unmute mic" : "Mute mic", (Boolean) mic, "/api/obs/mic"));
                        addChip(obsButtons, chip(rec ? "Stop rec" : "Record", rec, "/api/obs/record"));
                        if (scenes != null) for (int i = 0; i < scenes.length() && i < 8; i++) {
                            String sc = scenes.optString(i);
                            addChip(obsButtons, chip(sc, sc.equals(scene), "/api/obs/scene?scene=" + android.net.Uri.encode(sc)));
                        }
                    }
                }
            }
        }
        if (dcChannel != null) {
            JSONObject snap = discordData == null ? null : discordData.optJSONObject("snapshot");
            boolean enabled = discordData != null && discordData.optBoolean("enabled", false);
            boolean control = discordData != null && discordData.optBoolean("control", false);
            if (discordData == null) {
                dcChannel.setText("…"); dcSelf.setText(""); dcMembers.set(null);
            } else if (!enabled) {
                dcChannel.setText("Off");
                dcSelf.setText("Turn on Discord in PhoneBox's settings on the computer.");
                dcMembers.set(null);
            } else if (snap == null || !snap.optBoolean("connected", false)) {
                dcChannel.setText("Not connected");
                String err = snap == null || snap.isNull("error") ? "" : snap.optString("error", "");
                dcSelf.setText(err.length() > 0 ? err : "Is the Discord app running on the computer?");
                dcMembers.set(null);
            } else {
                String ch = snap.isNull("channelName") ? "" : snap.optString("channelName", "");
                boolean muted = snap.optBoolean("muted", false), deaf = snap.optBoolean("deafened", false);
                dcChannel.setText(ch.length() > 0 ? ch : "Not in a voice channel");
                String me = snap.isNull("user") ? "You" : snap.optString("user", "You");
                dcSelf.setText(me + (deaf ? " · deafened" : muted ? " · muted" : ""));
                dcMembers.set(snap.optJSONArray("members"));
                String key = control + "|" + muted + "|" + deaf + "|" + (ch.length() > 0);
                if (!key.equals(dcButtonsKey)) {
                    dcButtonsKey = key;
                    dcButtons.removeAllViews();
                    if (control) {
                        addChip(dcButtons, chip(muted ? "Unmute" : "Mute", muted, "/api/discord/mute"));
                        addChip(dcButtons, chip(deaf ? "Undeafen" : "Deafen", deaf, "/api/discord/deafen"));
                    }
                }
            }
        }
    }

    // --- Weather: now, 10 days, the Moon

    private View buildWeather(boolean land) {
        Context c = this;
        Theme t = Views.T;
        int gap = Views.dp(c, 12);
        LinearLayout root = page(c);

        LinearLayout now = Views.card(c, null);
        LinearLayout top = Views.row(c, 0);
        top.addView(weatherIcon(c, 76, t.card));
        top.addView(weatherText(c, 46), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        now.addView(top);
        wxSun = Views.text(c, 13, t.muted, false);
        wxSun.setSingleLine(false);
        wxSun.setMaxLines(3);
        wxSun.setLineSpacing(0, 1.25f);
        wxSun.setPadding(0, Views.dp(c, 10), 0, 0);
        now.addView(wxSun);

        LinearLayout moon = Views.card(c, "Moon");
        LinearLayout mrow = Views.row(c, 0);
        moonView = new ExtraViews.MoonView(c, 88);
        LinearLayout mtext = new LinearLayout(c);
        mtext.setOrientation(LinearLayout.VERTICAL);
        mtext.setPadding(Views.dp(c, 14), 0, 0, 0);
        moonName = Views.text(c, 17, t.text, true);
        moonInfo = Views.text(c, 12, t.muted, false);
        moonInfo.setSingleLine(false);
        moonInfo.setMaxLines(6);
        moonInfo.setLineSpacing(0, 1.25f);
        moonInfo.setPadding(0, Views.dp(c, 6), 0, 0);
        mtext.addView(moonName);
        mtext.addView(moonInfo);
        mrow.addView(moonView);
        mrow.addView(mtext, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams mrl = wrap();
        mrl.topMargin = Views.dp(c, 8);
        moon.addView(mrow, mrl);

        LinearLayout days = Views.card(c, "10 days");
        forecast = new ExtraViews.Forecast(c);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        fl.topMargin = Views.dp(c, 8);
        days.addView(forecast, fl);

        if (land) {
            LinearLayout body = Views.row(c, 0);
            LinearLayout left = new LinearLayout(c);
            left.setOrientation(LinearLayout.VERTICAL);
            add(left, now, 1f, false, gap);
            add(left, moon, 1f, false, 0);
            add(body, left, 1f, true, gap);
            add(body, days, 1.55f, true, 0);
            add(root, body, 1, false, 0);
        } else {
            add(root, now, 1f, false, gap);
            add(root, days, 2.2f, false, gap);
            add(root, moon, 1f, false, 0);
        }
        root.addView(statusRow(c, false), wrap());
        return root;
    }

    private void renderMoon() {
        if (moonView == null) return;
        long now = System.currentTimeMillis();
        double f = Moon.fraction(now);
        moonView.set(f);
        moonName.setText(Moon.NAMES[Moon.phaseIndex(f)]);
        StringBuilder sb = new StringBuilder();
        sb.append(Math.round(Moon.illumination(f) * 100)).append("% lit · ").append(Math.round(Moon.ageDays(f))).append(" days old");
        final double[] targets = { 0, 0.25, 0.5, 0.75 };
        final String[] names = { "New moon", "First quarter", "Full moon", "Last quarter" };
        long[] when = new long[4];
        Integer[] order = { 0, 1, 2, 3 };
        for (int i = 0; i < 4; i++) when[i] = Moon.next(targets[i], now);
        final long[] w = when;
        java.util.Arrays.sort(order, new java.util.Comparator<Integer>() {
            @Override public int compare(Integer a, Integer b) { return Long.compare(w[a], w[b]); }
        });
        SimpleDateFormat fmt = new SimpleDateFormat("EEE d MMM", Locale.getDefault());
        for (int i : order) sb.append("\n").append(names[i]).append("  ").append(fmt.format(new Date(when[i])));
        moonInfo.setText(sb.toString());
    }

    private View artBox(Context c) {
        FrameLayout box = new FrameLayout(c);
        box.setBackground(Views.rounded(c, Views.T.track, Math.min(10, Views.T.radiusDp)));
        artView = new ImageView(c);
        artView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        box.addView(artView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return box;
    }

    private LinearLayout buttons(Context c, int sizeDp, int gapDp) {
        LinearLayout row = Views.row(c, 0);
        Views.MediaButton prev = new Views.MediaButton(c, Views.MediaButton.PREV, false, sizeDp);
        mPlay = new Views.MediaButton(c, Views.MediaButton.PLAY, true, sizeDp);
        Views.MediaButton next = new Views.MediaButton(c, Views.MediaButton.NEXT, false, sizeDp);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bl.rightMargin = Views.dp(c, gapDp);
        row.addView(prev, bl);
        row.addView(mPlay, bl);
        row.addView(next);
        prev.setOnClickListener(media("prev"));
        next.setOnClickListener(media("next"));
        mPlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                // show the change at once; the next state corrects it
                mediaPlaying = !mediaPlaying;
                mediaAt = System.currentTimeMillis();
                mPlay.setKind(mediaPlaying ? Views.MediaButton.PAUSE : Views.MediaButton.PLAY);
                send("/api/media/playpause");
            }
        });
        mediaButtons = row;
        return row;
    }

    private LinearLayout mediaCard(Context c, int artDp, float titleSp, int buttonDp) {
        Theme t = Views.T;
        LinearLayout card = Views.card(c, null);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        int artSize = Views.dp(c, artDp);

        LinearLayout text = new LinearLayout(c);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(Views.dp(c, 16), 0, Views.dp(c, 16), 0);
        TextView label = Views.text(c, 12, t.title, true);
        label.setText(Views.label("Now playing"));
        mTitle = Views.text(c, titleSp, t.text, true);
        mTitle.setPadding(0, Views.dp(c, 6), 0, Views.dp(c, 4));
        mArtist = Views.text(c, 15, t.muted, false);
        mProgress = new Views.Meter(c, t.button);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Views.dp(c, 6));
        pl.topMargin = Views.dp(c, 10);
        mTime = Views.text(c, 12, t.muted, false);
        mTime.setPadding(0, Views.dp(c, 6), 0, 0);
        text.addView(label);
        text.addView(mTitle);
        text.addView(mArtist);
        text.addView(mProgress, pl);
        text.addView(mTime);

        card.addView(artBox(c), new LinearLayout.LayoutParams(artSize, artSize));
        card.addView(text, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(buttons(c, buttonDp, 10));
        return card;
    }

    private View.OnClickListener media(final String action) {
        return new View.OnClickListener() {
            @Override public void onClick(View v) { send("/api/media/" + action); }
        };
    }

    private void send(final String path) {
        try {
            controls.execute(new Runnable() {
                @Override public void run() {
                    String problem = null;
                    try {
                        int code = agent.post(path);
                        if (code == 400) problem = (path.startsWith("/api/media") ? "The computer couldn't control the player (no app it can control?)" : "The computer refused that button");
                        else if (code != 200) problem = "Button: the computer answered HTTP " + code;
                    } catch (Throwable e) {
                        problem = "Button failed: " + e.getClass().getSimpleName() + " " + String.valueOf(e.getMessage());
                    }
                    final String msg = problem;
                    final String d = clockNow() + "  " + path + ": " + (problem == null ? "ok" : problem);
                    main.post(new Runnable() { @Override public void run() { diagMedia = d; } });
                    if (msg != null) main.post(new Runnable() { @Override public void run() { showFlash(msg); } });
                }
            });
        } catch (RuntimeException e) {
            showFlash("Media button failed: " + e);
        }
    }

    private void showFlash(String msg) {
        flash = msg;
        flashUntil = System.currentTimeMillis() + 6000;
        renderStatus();
    }

    /** A stats card: title, big value, a detail line, then a bar and/or a chart. */
    private static final class Tile {
        final LinearLayout card;
        final TextView value, sub;
        Views.Spark spark;
        Views.Meter meter;

        Tile(Context c, String title, float valueSp) {
            card = Views.card(c, title);
            value = Views.text(c, valueSp, Views.T.text, true);
            value.setPadding(0, Views.dp(c, 8), 0, Views.dp(c, 4));
            sub = Views.text(c, 13, Views.T.muted, false);
            card.addView(value);
            card.addView(sub);
        }

        void meter(Context c, int color) {
            meter = new Views.Meter(c, color);
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Views.dp(c, 8));
            ml.topMargin = Views.dp(c, 8);
            card.addView(meter, ml);
        }

        void chart(Context c, History h, int color, int color2, double max, double floor) {
            spark = new Views.Spark(c, h, color, color2, max, floor);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            sl.topMargin = Views.dp(c, 8);
            card.addView(spark, sl);
        }
    }

    /** Which dashboard is on screen: one dot each. */
    private static final class PageDots extends View {
        private final int n, current;
        private final Paint on = new Paint(Paint.ANTI_ALIAS_FLAG), off = new Paint(Paint.ANTI_ALIAS_FLAG);

        PageDots(Context c, int n, int current) {
            super(c);
            this.n = n;
            this.current = current;
            on.setColor(Views.T.text);
            off.setColor(Views.alpha(Views.T.muted, 0.5f));
        }

        @Override protected void onMeasure(int w, int h) {
            int d = Views.dp(getContext(), 7), g = Views.dp(getContext(), 7);
            setMeasuredDimension(n * d + (n - 1) * g, Views.dp(getContext(), 12));
        }

        @Override protected void onDraw(Canvas canvas) {
            float d = Views.dp(getContext(), 7), g = Views.dp(getContext(), 7), cy = getHeight() / 2f;
            for (int i = 0; i < n; i++) {
                float cx = i * (d + g) + d / 2f;
                if (Views.T.radiusDp <= 3) canvas.drawRect(cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f, i == current ? on : off);
                else canvas.drawCircle(cx, cy, d / 2f, i == current ? on : off);
            }
        }
    }

    // ------------------------------------------------------------------ clock

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            renderClock();
            renderMediaTime();
            maybeRefreshWeather();
            checkNight();
            if (dashboard() == GAMING) pollStream(true);
            if (dashboard() == WEATHER && Calendar.getInstance().get(Calendar.SECOND) == 0) renderMoon();
            if (dashboard() == AI) {
                fetchQuotas(true);
                if (sessionsView != null) sessionsView.invalidate(); // "working 3 m" keeps counting
            }
            long now = System.currentTimeMillis();
            main.postDelayed(this, 1000 - (now % 1000) + 5);
        }
    };

    private boolean use24h() {
        if ("true".equalsIgnoreCase(hour12)) return false;
        if ("false".equalsIgnoreCase(hour12)) return true;
        return android.text.format.DateFormat.is24HourFormat(this);
    }

    private void renderClock() {
        Date now = new Date();
        if (clock != null) clock.setText(new SimpleDateFormat(clockPattern(), Locale.getDefault()).format(now));
        if (date != null) {
            String d = new SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(now);
            date.setText(d.length() > 0 ? Character.toUpperCase(d.charAt(0)) + d.substring(1) : d);
        }
        if (miniClock != null) {
            String time = new SimpleDateFormat(use24h() ? "HH:mm" : "h:mm a", Locale.getDefault()).format(now);
            if (dashboard() == MUSIC && weather != null) time = time + "  ·  " + Math.round(weather.temp) + "° " + Weather.text(weather.code);
            miniClock.setText(time);
        }
    }

    // ------------------------------------------------------------------ config and weather

    private void loadConfig() {
        io.execute(new Runnable() {
            @Override public void run() {
                try {
                    final JSONObject j = new JSONObject(agent.getText("/api/config"));
                    main.post(new Runnable() { @Override public void run() { diagConfig = clockNow() + "  ok"; applyConfig(j); } });
                } catch (final Exception e) {
                    main.post(new Runnable() { @Override public void run() { diagConfig = clockNow() + "  " + e.getClass().getSimpleName() + ": " + e.getMessage(); } });
                }
            }
        });
    }

    private void applyConfig(JSONObject j) {
        cfgVersion = j.optLong("version", cfgVersion);
        JSONObject c = j.optJSONObject("config");
        if (c == null) return;
        String oldSample = sampleClock();
        JSONObject d = c.optJSONObject("display");
        if (d != null) {
            showSeconds = d.optBoolean("showSeconds", true);
            Object h = d.opt("hour12");
            hour12 = h == null ? "auto" : String.valueOf(h);
        }
        JSONObject w = c.optJSONObject("weather");
        if (w != null) {
            city = w.optString("city", "");
            lat = w.optDouble("lat", Double.NaN);
            lon = w.optDouble("lon", Double.NaN);
        }
        if (!oldSample.equals(sampleClock())) build(); // the clock's size depends on its format
        renderClock();
        renderWeather();
        maybeRefreshWeather();
    }

    private long placeKey() { return Double.doubleToLongBits(lat) * 31 + Double.doubleToLongBits(lon); }

    private void maybeRefreshWeather() {
        if (Double.isNaN(lat) || Double.isNaN(lon) || weatherLoading) return;
        long now = System.currentTimeMillis();
        boolean stale = weather == null || weatherFor != placeKey() || now - weather.at > WEATHER_EVERY_MS;
        if (!stale) return;
        if (weatherFailed && now - lastWeatherTry < 120_000) return; // after a failure, try again every 2 minutes
        weatherLoading = true;
        lastWeatherTry = now;
        final double la = lat, lo = lon;
        final long key = placeKey();
        web.execute(new Runnable() {
            @Override public void run() {
                Weather.Now n = null;
                try { n = Weather.fetch(MainActivity.this, la, lo); } catch (Exception ignored) {}
                final Weather.Now got = n;
                main.post(new Runnable() {
                    @Override public void run() {
                        weatherLoading = false;
                        if (got != null) { weather = got; weatherFor = key; weatherFailed = false; }
                        else weatherFailed = true;
                        renderWeather();
                    }
                });
            }
        });
    }

    private void renderWeather() {
        if (wxTemp == null) return;
        if (weather == null) {
            wxIcon.set(WeatherIcon.NONE, true);
            wxTemp.setText("--°");
            wxDesc.setText(weatherFailed ? "Weather unavailable" : Double.isNaN(lat) ? "Waiting for the computer…" : "Loading…");
            wxRange.setText(city);
            wxFeels.setText("");
            return;
        }
        wxIcon.set(Weather.kind(weather.code), weather.day);
        wxTemp.setText(Math.round(weather.temp) + "°");
        wxDesc.setText(Weather.text(weather.code));
        String range = weather.hi != null && weather.lo != null ? "↑" + Math.round(weather.hi) + "°  ↓" + Math.round(weather.lo) + "°" : "";
        wxRange.setText(city.length() > 0 ? (range.length() > 0 ? city + " · " + range : city) : range);
        wxFeels.setText("Feels like " + Math.round(weather.feels) + "°");
        if (forecast != null) forecast.set(weather.days);
        if (wxSun != null) {
            StringBuilder sb = new StringBuilder();
            if (weather.humidity != null) sb.append("Humidity ").append(Math.round(weather.humidity)).append("%");
            if (weather.wind != null) sb.append(sb.length() > 0 ? "  ·  " : "").append("Wind ").append(Math.round(weather.wind)).append(" km/h");
            if (!weather.days.isEmpty()) {
                Weather.Day d0 = weather.days.get(0);
                if (d0.rain != null) sb.append("\nRain ").append(d0.rain).append("%");
                if (d0.sunrise != null && d0.sunset != null) sb.append(d0.rain != null ? "  ·  " : "\n").append("Sun ").append(d0.sunrise).append(" – ").append(d0.sunset);
            }
            wxSun.setText(sb.toString());
        }
    }

    // ------------------------------------------------------------------ live data

    @Override public void onEvent(String name, String data) {
        if ("work".equals(name)) {
            try {
                sessionsData = new JSONObject(data).optJSONArray("sessions");
                workSeen = true;
                renderAi();
            } catch (Exception ignored) {
            }
            return;
        }
        if (!"state".equals(name)) return;
        try {
            JSONObject s = new JSONObject(data);
            lastState = s;
            long v = s.optLong("cfgVersion", cfgVersion);
            if (v != cfgVersion && cfgVersion != -1) loadConfig();
            renderState(s, true);
        } catch (Exception ignored) {
        }
    }

    private boolean askedRepair;

    @Override public void onStatus(boolean isOnline, String detail) {
        online = isOnline;
        if (detail != null) offlineDetail = detail;
        if (!isOnline && detail != null && detail.contains("HTTP 403") && !askedRepair) {
            askedRepair = true;
            dialog().setTitle("Pair again")
                .setMessage(agent.pcName() + " no longer accepts this tablet's key. This happens when \"New key (unpair "
                    + "phones)\" is used in PhoneBox's settings. Pair once more to reconnect; your settings here stay.")
                .setPositiveButton("Pair again", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        startActivity(new Intent(MainActivity.this, PairActivity.class));
                    }
                })
                .setNegativeButton("Later", null)
                .setOnDismissListener(backToFullScreen)
                .show();
        }
        if (isOnline) askedRepair = false;
        if (isOnline) loadConfig();
        renderStatus();
    }

    private static Double num(JSONObject o, String key) {
        if (o == null || o.isNull(key)) return null;
        double d = o.optDouble(key, Double.NaN);
        return Double.isNaN(d) ? null : d;
    }

    private void renderEmpty() {
        for (Tile t : new Tile[] { cpu, gpu, ram, net }) if (t != null) { t.value.setText("—"); t.sub.setText(""); }
        renderMedia(null);
    }

    /** fresh = a new sample from the agent (goes into the charts); false = redrawing the last one after a rebuild. */
    private void renderState(JSONObject s, boolean fresh) {
        Theme th = Views.T;
        JSONObject pc = s.optJSONObject("pc");
        if (pc != null) {
            Double cpuV = num(pc, "cpu"), cpuT = num(pc, "cpuTemp");
            JSONObject g = pc.optJSONObject("gpu");
            Double util = g == null ? null : num(g, "util");
            Double used = num(pc, "ramUsedGb"), total = num(pc, "ramTotalGb");
            Double ramPct = used != null && total != null && total > 0 ? used / total * 100 : null;
            Double down = num(pc, "netDownBps"), up = num(pc, "netUpBps");
            if (fresh) {
                Double pms = num(s.optJSONObject("ping"), "ms");
                hPing.push(pms == null ? 0 : pms);
                hCpu.push(cpuV == null ? 0 : cpuV);
                hGpu.push(util == null ? 0 : util);
                hRam.push(ramPct == null ? 0 : ramPct);
                hNet.push(down == null ? 0 : down, up == null ? 0 : up);
            }

            if (cpu != null) {
                cpu.value.setText(Fmt.pct(cpuV));
                cpu.sub.setText(join(Fmt.temp(cpuT), shortName(pc.optString("cpuName", ""))));
                cpu.spark.invalidate();
            }
            if (gpu != null) {
                if (g != null) {
                    Double gt = num(g, "temp"), vu = num(g, "vramUsed"), vt = num(g, "vramTotal");
                    gpu.value.setText(Fmt.pct(util));
                    String vram = vu != null && vt != null && vt > 0 ? "VRAM " + Fmt.gb(vu, vt) : shortName(g.optString("name", ""));
                    gpu.sub.setText(join(Fmt.temp(gt), vram));
                } else {
                    gpu.value.setText("—");
                    gpu.sub.setText("No GPU data");
                }
                gpu.spark.invalidate();
            }
            if (ram != null && ramPct != null) {
                ram.value.setText(Fmt.pct(ramPct));
                ram.sub.setText(Fmt.gb(used, total));
                ram.meter.set(used / total);
                ram.meter.setColor(ramPct >= 90 ? th.bad : ramPct >= 75 ? th.warm : th.ram);
                if (ram.spark != null) ram.spark.invalidate();
            }
            if (net != null) {
                net.value.setText("↓ " + Fmt.rate(down));
                net.sub.setText("↑ " + Fmt.rate(up));
                net.spark.invalidate();
            }
            if (disks != null) renderDisks(pc.optJSONArray("disks"), dashboard() == MONITOR);
            if (gpuDetail != null) {
                if (g != null) {
                    StringBuilder sb = new StringBuilder();
                    Double hs = num(g, "hotSpot"), pw = num(g, "power"), pl = num(g, "powerLimit"), fan = num(g, "fan"), clk = num(g, "clock"),
                        vu = num(g, "vramUsed"), vt = num(g, "vramTotal"), mt = num(g, "memTemp");
                    if (pw != null) sb.append("Power ").append(Math.round(pw)).append(pl != null && pl > 0 ? " / " + Math.round(pl) : "").append(" W");
                    if (fan != null) sb.append(sb.length() > 0 ? "  ·  " : "").append("Fan ").append(Math.round(fan)).append("%");
                    if (clk != null) sb.append(sb.length() > 0 ? "  ·  " : "").append(Math.round(clk)).append(" MHz");
                    StringBuilder l2 = new StringBuilder();
                    if (vu != null && vt != null && vt > 0) l2.append("VRAM ").append(Fmt.gb(vu, vt));
                    if (hs != null) l2.append(l2.length() > 0 ? "  ·  " : "").append("Hot spot ").append(Math.round(hs)).append("°C");
                    if (mt != null) l2.append(l2.length() > 0 ? "  ·  " : "").append("Memory ").append(Math.round(mt)).append("°C");
                    gpuDetail.setText(sb + (l2.length() > 0 ? "\n" + l2 : ""));
                } else {
                    gpuDetail.setText("");
                }
            }
            if (ping != null) {
                JSONObject pj = s.optJSONObject("ping");
                Double pms = num(pj, "ms");
                ping.value.setText(pms == null ? "—" : Math.round(pms) + " ms");
                ping.sub.setText(pj == null || pj.isNull("host") ? "" : pj.optString("host", ""));
                ping.spark.invalidate();
            }
            if (sysInfo != null) {
                StringBuilder sb = new StringBuilder();
                sb.append(agent.pcName());
                String cn = shortName(pc.optString("cpuName", ""));
                if (cn.length() > 0) sb.append("\nCPU  ").append(cn);
                if (g != null && g.optString("name", "").length() > 0) sb.append("\nGPU  ").append(shortName(g.optString("name", "")));
                long upSec = pc.optLong("uptimeSec", 0);
                if (upSec > 0) sb.append("\nUp   ").append(Fmt.uptime(upSec));
                JSONObject ping = s.optJSONObject("ping");
                Double ms = num(ping, "ms");
                if (ms != null) sb.append("\nPing ").append(Math.round(ms)).append(" ms");
                sysInfo.setText(sb.toString());
            }
        }
        renderMedia(s.optJSONObject("media"));
        renderStatus();
    }

    private void renderDisks(JSONArray a, boolean details) {
        List<String> n = new ArrayList<String>();
        List<Float> u = new ArrayList<Float>();
        List<String> x = new ArrayList<String>();
        if (a != null) {
            for (int i = 0; i < a.length(); i++) {
                JSONObject dk = a.optJSONObject(i);
                if (dk == null) continue;
                double t = dk.optDouble("totalGb", 0), used = dk.optDouble("usedGb", 0);
                if (t <= 0) continue;
                String name = dk.optString("name", "");
                n.add(name.equals("/") ? "/" : name);
                u.add((float) Fmt.clamp01(used / t));
                x.add(details ? Math.round(t - used) + " GB free" : null);
            }
        }
        float[] uf = new float[u.size()];
        for (int i = 0; i < uf.length; i++) uf[i] = u.get(i);
        disks.set(n.toArray(new String[0]), uf, x.toArray(new String[0]));
    }

    private static String join(String a, String b) {
        if (a == null || a.length() == 0) return b == null ? "" : b;
        if (b == null || b.length() == 0) return a;
        return a + " · " + b;
    }

    /** "AMD Ryzen 7 5800X 8-Core Processor" → "Ryzen 7 5800X 8-Core". */
    private static String shortName(String n) {
        if (n == null) return "";
        return n.replace("(R)", "").replace("(TM)", "").replace("(tm)", "").replace(" Processor", "")
            .replace(" CPU", "").replaceAll("^(AMD|Intel|NVIDIA) ", "").replaceAll("\\s+", " ").trim();
    }

    private void renderMedia(JSONObject m) {
        String title = m == null ? "" : m.optString("title", "");
        mediaPresent = m != null && (title.length() > 0 || m.optBoolean("playing", false));
        boolean upper = Views.T.upperValues;
        if (!mediaPresent) {
            if (mTitle != null) mTitle.setText(dashboard() == CLOCK ? "" : upper ? "NOTHING PLAYING" : "Nothing playing");
            if (mArtist != null) mArtist.setText("");
            if (mTime != null) mTime.setText("");
            if (mProgress != null) mProgress.set(0);
            mediaPlaying = false;
            if (mPlay != null) mPlay.setKind(Views.MediaButton.PLAY);
            if (mediaButtons != null) mediaButtons.setAlpha(0.5f);
            setArt(0);
            return;
        }
        String shown = title.length() > 0 ? title : m.optString("app", "");
        if (upper) shown = shown.toUpperCase(Locale.getDefault());
        String who = join(m.optString("artist", ""), m.optString("app", ""));
        if (mTitle != null) {
            if (dashboard() == CLOCK) mTitle.setText("♪  " + join(shown, m.optString("artist", "")));
            else mTitle.setText(shown);
        }
        if (mArtist != null) mArtist.setText(who);
        if (mediaButtons != null) mediaButtons.setAlpha(1f);
        mediaPlaying = m.optBoolean("playing", false);
        mediaPos = m.optLong("posMs", 0);
        mediaDur = m.optLong("durMs", 0);
        mediaAt = System.currentTimeMillis();
        if (mPlay != null) mPlay.setKind(mediaPlaying ? Views.MediaButton.PAUSE : Views.MediaButton.PLAY);
        renderMediaTime();
        setArt(m.optInt("artId", 0));
    }

    private void renderMediaTime() {
        if (mTime == null || mProgress == null || !mediaPresent) return;
        long pos = mediaPos + (mediaPlaying ? System.currentTimeMillis() - mediaAt : 0);
        if (mediaDur > 0) {
            pos = Math.min(pos, mediaDur);
            mProgress.set((double) pos / mediaDur);
            mTime.setText(Fmt.duration(pos) + " / " + Fmt.duration(mediaDur));
        } else {
            mProgress.set(0);
            mTime.setText(pos > 0 ? Fmt.duration(pos) : "");
        }
    }

    private int artTries;
    private final ExecutorService artLoader = Executors.newSingleThreadExecutor();

    // what the computer last answered, for Menu › Diagnostics
    private String diagArt = "not asked yet", diagMedia = "no button pressed yet", diagConfig = "not asked yet";

    private static String clockNow() { return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()); }

    /**
     * Loads the album art for the track with this artId. The computer announces a new track a moment before it has
     * the picture, so a missing picture is asked for again a few times.
     */
    private void setArt(final int id) {
        if (id == artId) return;
        artId = id;
        artTries = 0;
        if (id == 0) { art = null; if (artView != null) artView.setImageDrawable(null); return; }
        loadArt(id);
    }

    private void loadArt(final int id) {
        artTries++;
        artLoader.execute(new Runnable() {
            @Override public void run() {
                Bitmap b = null;
                String what;
                try {
                    byte[] bytes = agent.getBytes("/api/art?v=" + id + "&t=" + artTries, 4 * 1024 * 1024);
                    if (bytes == null) {
                        what = "no picture yet (HTTP 404)";
                    } else {
                        // big enough for the Music dashboard, still small for this device's memory
                        b = decode(bytes, Views.dp(MainActivity.this, 300));
                        what = b != null ? "ok, " + (bytes.length / 1024) + " KB" : "got " + bytes.length + " bytes that are not a picture";
                    }
                } catch (Throwable e) {
                    what = e.getClass().getSimpleName() + ": " + e.getMessage();
                }
                final Bitmap got = b;
                final String result = what;
                main.post(new Runnable() {
                    @Override public void run() {
                        diagArt = clockNow() + "  track " + id + ", try " + artTries + ": " + result;
                        if (artId != id) return; // a newer track already
                        if (got != null) {
                            art = got;
                            if (artView != null) artView.setImageBitmap(got);
                        } else if (artTries < 6) {
                            main.postDelayed(new Runnable() {
                                @Override public void run() { if (artId == id) loadArt(id); }
                            }, 2500L * artTries);
                        }
                    }
                });
            }
        });
    }

    /** Decodes scaled down to about the size shown: album art can be large, and this device has little memory. */
    private static Bitmap decode(byte[] bytes, int target) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= target && o.outHeight / (sample * 2) >= target) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o2);
    }

    private void renderStatus() {
        if (status == null) return;
        dot.setColor(online ? Views.T.ok : Views.T.bad);
        if (!online) { status.setText(offlineDetail); return; }
        if (flash != null && System.currentTimeMillis() < flashUntil) {
            dot.setColor(Views.T.warm);
            status.setText(flash);
            return;
        }
        StringBuilder sb = new StringBuilder(agent.pcName());
        if ("details".equals(status.getTag()) && lastState != null) {
            Double ms = num(lastState.optJSONObject("ping"), "ms");
            if (ms != null) sb.append(" · ping ").append(Math.round(ms)).append(" ms");
            JSONObject pc = lastState.optJSONObject("pc");
            long up = pc == null ? 0 : pc.optLong("uptimeSec", 0);
            if (up > 0) sb.append(" · up ").append(Fmt.uptime(up));
        }
        if (nightActive) sb.append(" · night");
        status.setText(sb.toString());
    }

    // ------------------------------------------------------------------ menu

    private final View.OnLongClickListener menuOnLongClick = new View.OnLongClickListener() {
        @Override public boolean onLongClick(View v) { showMenu(); return true; }
    };

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, Views.T.dark ? AlertDialog.THEME_DEVICE_DEFAULT_DARK : AlertDialog.THEME_DEVICE_DEFAULT_LIGHT);
    }

    private final DialogInterface.OnDismissListener backToFullScreen = new DialogInterface.OnDismissListener() {
        @Override public void onDismiss(DialogInterface d) { immersive(); }
    };

    private static String hh(int h) { return String.format(Locale.US, "%02d:00", h); }

    private void showMenu() {
        final boolean boot = ui.getBoolean("boot", true);
        String[] items = {
            "Theme: " + Theme.byId(ui.getString("theme", "midnight")).name,
            "Dashboard: " + DASHBOARDS[dashboard()] + "  (or swipe left/right)",
            "Size: " + SIZES[sizeIndex()],
            nightOn() ? "Night mode: " + hh(nightFrom()) + " – " + hh(nightTo()) + " (tap to change)" : "Night mode: off (tap to set)",
            boot ? "Start on boot: on" : "Start on boot: off",
            "Connected to " + agent.pcName() + " (" + agent.currentHost() + ")",
            "Pair with another computer",
            "Forget this computer",
            "Diagnostics",
            "PhoneBox Lite " + Agent.VERSION,
        };
        dialog().setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                switch (which) {
                    case 0: pickTheme(); break;
                    case 1: pickDashboard(); break;
                    case 2: pickSize(); break;
                    case 3: pickNight(); break;
                    case 4: ui.edit().putBoolean("boot", !boot).commit(); break;
                    case 6: startActivity(new Intent(MainActivity.this, PairActivity.class)); break;
                    case 7: confirmForget(); break;
                    case 8: showDiagnostics(); break;
                    default: break;
                }
            }
        }).setOnDismissListener(backToFullScreen).show();
    }

    private void pickTheme() {
        String current = ui.getString("theme", "midnight");
        String[] names = new String[Theme.ALL.length];
        int sel = 0;
        for (int i = 0; i < names.length; i++) {
            names[i] = Theme.ALL[i].name;
            if (Theme.ALL[i].id.equals(current)) sel = i;
        }
        dialog().setTitle("Theme").setSingleChoiceItems(names, sel, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                ui.edit().putString("theme", Theme.ALL[which].id).commit();
                d.dismiss();
                if (nightActive) { nightActive = false; nightSkipped = true; } // show the choice now, until the next night
                build();
            }
        }).setOnDismissListener(backToFullScreen).show();
    }

    private void pickDashboard() {
        dialog().setTitle("Dashboard").setSingleChoiceItems(DASHBOARDS, dashboard(), new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                d.dismiss();
                showDashboard(which);
            }
        }).setOnDismissListener(backToFullScreen).show();
    }

    private void showDiagnostics() {
        JSONObject m = lastState == null ? null : lastState.optJSONObject("media");
        String media = m == null ? "nothing playing"
            : m.optString("app", "?") + ", artId " + m.optInt("artId", 0) + ", playing " + m.optBoolean("playing", false);
        String text = "Computer: " + agent.pcName() + " at " + agent.currentHost()
            + "\nConnection: " + (online ? "live" : offlineDetail)
            + "\nNow playing: " + media
            + "\n\nAlbum art: " + diagArt
            + "\nMedia buttons: " + diagMedia
            + "\nSettings: " + diagConfig
            + "\n\nAndroid " + android.os.Build.VERSION.RELEASE + ", " + Agent.model() + ", PhoneBox Lite " + Agent.VERSION;
        dialog().setTitle("Diagnostics").setMessage(text).setPositiveButton("OK", null)
            .setOnDismissListener(backToFullScreen).show();
    }

    private void pickSize() {
        dialog().setTitle("Size").setSingleChoiceItems(SIZES, sizeIndex(), new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                ui.edit().putInt("size", which).commit();
                d.dismiss();
                build();
            }
        }).setOnDismissListener(backToFullScreen).show();
    }

    private void pickNight() {
        String[] items = {
            nightOn() ? "Turn night mode off" : "Turn night mode on",
            "Starts at " + hh(nightFrom()),
            "Ends at " + hh(nightTo()),
        };
        dialog().setTitle("Night mode: Big Clock, AMOLED Black and a dim screen")
            .setItems(items, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 0) {
                        ui.edit().putBoolean("night", !nightOn()).commit();
                        checkNight();
                        renderStatus();
                    } else {
                        pickHour(which == 1 ? "nightFrom" : "nightTo", which == 1 ? nightFrom() : nightTo());
                    }
                }
            }).setOnDismissListener(backToFullScreen).show();
    }

    private void pickHour(final String key, int current) {
        String[] hours = new String[24];
        for (int i = 0; i < 24; i++) hours[i] = hh(i);
        dialog().setSingleChoiceItems(hours, current, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int which) {
                ui.edit().putInt(key, which).putBoolean("night", true).commit();
                d.dismiss();
                checkNight();
                renderStatus();
            }
        }).setOnDismissListener(backToFullScreen).show();
    }

    private void confirmForget() {
        dialog()
            .setMessage("Forget " + agent.pcName() + "? You will need a new pairing code to connect again.")
            .setPositiveButton("Forget", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    stream.stop();
                    agent.forget();
                    startActivity(new Intent(MainActivity.this, PairActivity.class));
                    finish();
                }
            })
            .setNegativeButton("Cancel", null)
            .setOnDismissListener(backToFullScreen)
            .show();
    }
}
