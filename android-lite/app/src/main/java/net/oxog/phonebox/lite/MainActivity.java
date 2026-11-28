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
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The panel: clock, weather, CPU / GPU / RAM / network and Now Playing from the paired computer's agent.
 * Everything is built in code with framework views so it runs light on Android 4.4 tablets with 1 GB of RAM.
 */
public final class MainActivity extends Activity implements StreamClient.Listener {
    private static final long WEATHER_EVERY_MS = 15 * 60_000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService web = Executors.newSingleThreadExecutor();
    private Agent agent;
    private StreamClient stream;
    private SharedPreferences ui;

    // settings from the computer (/api/config)
    private long cfgVersion = -1;
    private boolean showSeconds = true;
    private String hour12 = "auto";
    private String city = "";
    private double lat = Double.NaN, lon = Double.NaN;

    // last data, kept across rebuilds (rotation)
    private JSONObject lastState;
    private Weather.Now weather;
    private boolean weatherFailed;
    private long weatherFor; // hash of lat/lon the forecast belongs to
    private Bitmap art;
    private int artId = -1;
    private boolean online;
    private String offlineDetail = "Connecting…";

    // media position, advanced locally between updates
    private long mediaPos, mediaDur, mediaAt;
    private boolean mediaPlaying, mediaPresent;

    // views
    private TextView clock, date, wxTemp, wxDesc, wxRange, wxFeels, status;
    private WeatherIcon wxIcon;
    private Tile cpu, gpu, ram, net;
    private ImageView artView;
    private TextView mTitle, mArtist, mTime;
    private Views.Meter mProgress;
    private Views.MediaButton mPlay;
    private Views.Dot dot;
    private LinearLayout mediaButtons;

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

    // ------------------------------------------------------------------ layout

    private void build() {
        Context c = this;
        boolean land = getResources().getConfiguration().orientation != Configuration.ORIENTATION_PORTRAIT;
        int gap = Views.dp(c, 12);

        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Views.BG);
        root.setPadding(gap, gap, gap, gap);

        // clock
        LinearLayout clockCard = Views.card(c, null);
        clockCard.setGravity(Gravity.CENTER);
        clock = Views.text(c, land ? 84 : 72, Views.TEXT, true);
        clock.setGravity(Gravity.CENTER);
        date = Views.text(c, 18, Views.MUTED, false);
        date.setGravity(Gravity.CENTER);
        date.setPadding(0, Views.dp(c, 8), 0, 0);
        clockCard.addView(clock);
        clockCard.addView(date);
        clockCard.setOnLongClickListener(menuOnLongClick);

        // weather
        LinearLayout wxCard = Views.card(c, null);
        wxCard.setOrientation(LinearLayout.HORIZONTAL);
        wxCard.setGravity(Gravity.CENTER_VERTICAL);
        wxIcon = new WeatherIcon(c);
        LinearLayout wxText = new LinearLayout(c);
        wxText.setOrientation(LinearLayout.VERTICAL);
        wxText.setPadding(Views.dp(c, 12), 0, 0, 0);
        wxTemp = Views.text(c, 44, Views.TEXT, true);
        wxDesc = Views.text(c, 16, Views.TEXT, false);
        wxRange = Views.text(c, 14, Views.MUTED, false);
        wxFeels = Views.text(c, 14, Views.MUTED, false);
        wxDesc.setPadding(0, Views.dp(c, 6), 0, Views.dp(c, 4));
        wxText.addView(wxTemp);
        wxText.addView(wxDesc);
        wxText.addView(wxRange);
        wxText.addView(wxFeels);
        wxCard.addView(wxIcon);
        wxCard.addView(wxText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // stats
        cpu = new Tile(c, "CPU", Views.CPU, Views.TRACK, 100, false);
        gpu = new Tile(c, "GPU", Views.GPU, Views.TRACK, 100, false);
        ram = new Tile(c, "RAM", Views.RAM, Views.TRACK, 100, true);
        net = new Tile(c, "NETWORK", Views.NET_DOWN, Views.NET_UP, 0, false);

        LinearLayout mediaCard = buildMedia(c, land);

        // status line
        LinearLayout statusRow = Views.row(c, 0);
        statusRow.setPadding(Views.dp(c, 4), gap, 0, 0);
        dot = new Views.Dot(c);
        status = Views.text(c, 13, Views.MUTED, false);
        status.setPadding(Views.dp(c, 8), 0, 0, 0);
        statusRow.addView(dot);
        statusRow.addView(status, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        statusRow.setOnLongClickListener(menuOnLongClick);
        statusRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMenu(); }
        });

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
            add(root, stats, 3.2f, false, gap);
            add(root, mediaCard, 2.4f, false, 0);
        } else {
            LinearLayout s1 = Views.row(c, 0), s2 = Views.row(c, 0);
            add(s1, cpu.card, 1, true, gap);
            add(s1, gpu.card, 1, true, 0);
            add(s2, ram.card, 1, true, gap);
            add(s2, net.card, 1, true, 0);
            add(root, clockCard, 2.2f, false, gap);
            add(root, wxCard, 1.6f, false, gap);
            add(root, s1, 2.2f, false, gap);
            add(root, s2, 2.2f, false, gap);
            add(root, mediaCard, 2.4f, false, 0);
        }
        root.addView(statusRow, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        renderClock();
        renderWeather();
        renderStatus();
        if (lastState != null) renderState(lastState); else renderEmpty();
        if (art != null) artView.setImageBitmap(art);
    }

    private static void add(LinearLayout parent, View child, float weight, boolean horizontal, int gap) {
        LinearLayout.LayoutParams lp = horizontal
            ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
            : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, weight);
        if (horizontal) lp.rightMargin = gap; else lp.bottomMargin = gap;
        parent.addView(child, lp);
    }

    private LinearLayout buildMedia(Context c, boolean land) {
        LinearLayout card = Views.card(c, null);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout artBox = new FrameLayout(c);
        artBox.setBackground(Views.rounded(c, Views.TRACK, 10));
        artView = new ImageView(c);
        artView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artBox.addView(artView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        int artSize = Views.dp(c, land ? 104 : 88);

        LinearLayout text = new LinearLayout(c);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(Views.dp(c, 16), 0, Views.dp(c, 16), 0);
        TextView label = Views.text(c, 12, Views.MUTED, true);
        label.setText("NOW PLAYING");
        mTitle = Views.text(c, 22, Views.TEXT, true);
        mTitle.setPadding(0, Views.dp(c, 6), 0, Views.dp(c, 4));
        mArtist = Views.text(c, 15, Views.MUTED, false);
        mProgress = new Views.Meter(c, Views.TEXT);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Views.dp(c, 6));
        pl.topMargin = Views.dp(c, 10);
        mTime = Views.text(c, 12, Views.MUTED, false);
        mTime.setPadding(0, Views.dp(c, 6), 0, 0);
        text.addView(label);
        text.addView(mTitle);
        text.addView(mArtist);
        text.addView(mProgress, pl);
        text.addView(mTime);

        mediaButtons = Views.row(c, 0);
        Views.MediaButton prev = new Views.MediaButton(c, Views.MediaButton.PREV, false);
        mPlay = new Views.MediaButton(c, Views.MediaButton.PLAY, true);
        Views.MediaButton next = new Views.MediaButton(c, Views.MediaButton.NEXT, false);
        int bgap = Views.dp(c, 10);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bl.leftMargin = bgap;
        mediaButtons.addView(prev, bl);
        mediaButtons.addView(mPlay, bl);
        mediaButtons.addView(next, bl);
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

        card.addView(artBox, new LinearLayout.LayoutParams(artSize, artSize));
        card.addView(text, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(mediaButtons);
        return card;
    }

    private View.OnClickListener media(final String action) {
        return new View.OnClickListener() {
            @Override public void onClick(View v) { send("/api/media/" + action); }
        };
    }

    private void send(final String path) {
        io.execute(new Runnable() {
            @Override public void run() {
                try { agent.post(path); } catch (Exception ignored) {}
            }
        });
    }

    /** A stats card: title, big value, a detail line and a chart (plus a bar for RAM). */
    private static final class Tile {
        final LinearLayout card;
        final TextView value, sub;
        final Views.Spark spark;
        final Views.Meter meter;

        Tile(Context c, String title, int color, int color2, double max, boolean withMeter) {
            card = Views.card(c, title);
            value = Views.text(c, 34, Views.TEXT, true);
            value.setPadding(0, Views.dp(c, 8), 0, Views.dp(c, 4));
            sub = Views.text(c, 13, Views.MUTED, false);
            card.addView(value);
            card.addView(sub);
            if (withMeter) {
                meter = new Views.Meter(c, color);
                LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Views.dp(c, 8));
                ml.topMargin = Views.dp(c, 8);
                card.addView(meter, ml);
            } else {
                meter = null;
            }
            spark = new Views.Spark(c, color, color2, max);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            sl.topMargin = Views.dp(c, 8);
            card.addView(spark, sl);
        }
    }

    // ------------------------------------------------------------------ clock

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            renderClock();
            renderMediaTime();
            maybeRefreshWeather();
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
        if (clock == null) return;
        Date now = new Date();
        String pattern = use24h() ? (showSeconds ? "HH:mm:ss" : "HH:mm") : (showSeconds ? "h:mm:ss a" : "h:mm a");
        clock.setText(new SimpleDateFormat(pattern, Locale.getDefault()).format(now));
        String d = new SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(now);
        date.setText(d.length() > 0 ? Character.toUpperCase(d.charAt(0)) + d.substring(1) : d);
    }

    // ------------------------------------------------------------------ config and weather

    private void loadConfig() {
        io.execute(new Runnable() {
            @Override public void run() {
                try {
                    final JSONObject j = new JSONObject(agent.getText("/api/config"));
                    main.post(new Runnable() { @Override public void run() { applyConfig(j); } });
                } catch (Exception ignored) {
                }
            }
        });
    }

    private void applyConfig(JSONObject j) {
        cfgVersion = j.optLong("version", cfgVersion);
        JSONObject c = j.optJSONObject("config");
        if (c == null) return;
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
        renderClock();
        renderWeather();
        maybeRefreshWeather();
    }

    private long placeKey() { return Double.doubleToLongBits(lat) * 31 + Double.doubleToLongBits(lon); }

    private boolean weatherLoading;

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

    private long lastWeatherTry;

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
    }

    // ------------------------------------------------------------------ live data

    @Override public void onEvent(String name, String data) {
        if (!"state".equals(name)) return;
        try {
            JSONObject s = new JSONObject(data);
            lastState = s;
            long v = s.optLong("cfgVersion", cfgVersion);
            if (v != cfgVersion && cfgVersion != -1) loadConfig();
            renderState(s);
        } catch (Exception ignored) {
        }
    }

    @Override public void onStatus(boolean isOnline, String detail) {
        online = isOnline;
        if (detail != null) offlineDetail = detail;
        if (isOnline) loadConfig();
        renderStatus();
    }

    private static Double num(JSONObject o, String key) {
        if (o == null || o.isNull(key)) return null;
        double d = o.optDouble(key, Double.NaN);
        return Double.isNaN(d) ? null : d;
    }

    private void renderEmpty() {
        for (Tile t : new Tile[] { cpu, gpu, ram, net }) { t.value.setText("—"); t.sub.setText(""); }
        renderMedia(null);
    }

    private void renderState(JSONObject s) {
        JSONObject pc = s.optJSONObject("pc");
        if (pc != null) {
            Double cpuV = num(pc, "cpu"), cpuT = num(pc, "cpuTemp");
            cpu.value.setText(Fmt.pct(cpuV));
            String cpuName = pc.optString("cpuName", "");
            cpu.sub.setText(join(Fmt.temp(cpuT), shortName(cpuName)));
            cpu.spark.push(cpuV == null ? 0 : cpuV);

            JSONObject g = pc.optJSONObject("gpu");
            if (g != null) {
                Double util = num(g, "util"), gt = num(g, "temp"), vu = num(g, "vramUsed"), vt = num(g, "vramTotal");
                gpu.value.setText(Fmt.pct(util));
                String vram = vu != null && vt != null && vt > 0 ? "VRAM " + Fmt.gb(vu, vt) : shortName(g.optString("name", ""));
                gpu.sub.setText(join(Fmt.temp(gt), vram));
                gpu.spark.push(util == null ? 0 : util);
            } else {
                gpu.value.setText("—");
                gpu.sub.setText("No GPU data");
            }

            Double used = num(pc, "ramUsedGb"), total = num(pc, "ramTotalGb");
            if (used != null && total != null && total > 0) {
                double pct = used / total * 100;
                ram.value.setText(Fmt.pct(pct));
                ram.sub.setText(Fmt.gb(used, total));
                ram.meter.set(used / total);
                ram.meter.setColor(pct >= 90 ? Views.BAD : pct >= 75 ? Views.WARM : Views.RAM);
                ram.spark.push(pct);
            }

            Double down = num(pc, "netDownBps"), up = num(pc, "netUpBps");
            net.value.setText("↓ " + Fmt.rate(down));
            net.sub.setText("↑ " + Fmt.rate(up));
            net.spark.push(down == null ? 0 : down, up == null ? 0 : up);
        }
        renderMedia(s.optJSONObject("media"));
        renderStatus();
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
        if (mTitle == null) return;
        String title = m == null ? "" : m.optString("title", "");
        mediaPresent = m != null && (title.length() > 0 || m.optBoolean("playing", false));
        if (!mediaPresent) {
            mTitle.setText("Nothing playing");
            mArtist.setText("");
            mTime.setText("");
            mProgress.set(0);
            mediaPlaying = false;
            mPlay.setKind(Views.MediaButton.PLAY);
            mediaButtons.setAlpha(0.5f);
            setArt(0);
            return;
        }
        mediaButtons.setAlpha(1f);
        mTitle.setText(title.length() > 0 ? title : m.optString("app", ""));
        mArtist.setText(join(m.optString("artist", ""), m.optString("app", "")));
        mediaPlaying = m.optBoolean("playing", false);
        mediaPos = m.optLong("posMs", 0);
        mediaDur = m.optLong("durMs", 0);
        mediaAt = System.currentTimeMillis();
        mPlay.setKind(mediaPlaying ? Views.MediaButton.PAUSE : Views.MediaButton.PLAY);
        renderMediaTime();
        setArt(m.optInt("artId", 0));
    }

    private void renderMediaTime() {
        if (mTime == null || !mediaPresent) return;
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

    private void setArt(final int id) {
        if (id == artId) return;
        artId = id;
        if (id == 0) { art = null; artView.setImageDrawable(null); return; }
        io.execute(new Runnable() {
            @Override public void run() {
                Bitmap b = null;
                try {
                    byte[] bytes = agent.getBytes("/api/art?v=" + id, 4 * 1024 * 1024);
                    if (bytes != null) b = decode(bytes, Views.dp(MainActivity.this, 120));
                } catch (Exception ignored) {
                }
                final Bitmap got = b;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (artId != id) return; // a newer track already
                        art = got;
                        artView.setImageBitmap(got);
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
        dot.setColor(online ? Views.OK : Views.BAD);
        if (!online) { status.setText(offlineDetail); return; }
        StringBuilder sb = new StringBuilder(agent.pcName());
        JSONObject s = lastState;
        if (s != null) {
            JSONObject ping = s.optJSONObject("ping");
            Double ms = num(ping, "ms");
            if (ms != null) sb.append(" · ping ").append(Math.round(ms)).append(" ms");
            JSONObject pc = s.optJSONObject("pc");
            if (pc != null) {
                long up = pc.optLong("uptimeSec", 0);
                if (up > 0) sb.append(" · up ").append(Fmt.uptime(up));
                JSONArray disks = pc.optJSONArray("disks");
                if (disks != null) {
                    for (int i = 0; i < disks.length() && i < 4; i++) {
                        JSONObject dk = disks.optJSONObject(i);
                        if (dk == null) continue;
                        double t = dk.optDouble("totalGb", 0);
                        if (t <= 0) continue;
                        String n = dk.optString("name", "");
                        sb.append(i == 0 ? " · " : "  ").append(n.equals("/") ? "Disk" : n).append(' ')
                            .append(Math.round(dk.optDouble("usedGb", 0) / t * 100)).append('%');
                    }
                }
            }
        }
        status.setText(sb.toString());
    }

    // ------------------------------------------------------------------ menu

    private final View.OnLongClickListener menuOnLongClick = new View.OnLongClickListener() {
        @Override public boolean onLongClick(View v) { showMenu(); return true; }
    };

    private void showMenu() {
        final boolean boot = ui.getBoolean("boot", true);
        String[] items = {
            "Connected to " + agent.pcName() + " (" + agent.currentHost() + ")",
            boot ? "Start on boot: on (tap to turn off)" : "Start on boot: off (tap to turn on)",
            "Pair with another computer",
            "Forget this computer",
            "PhoneBox Lite " + Agent.VERSION,
        };
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setItems(items, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    if (which == 1) {
                        ui.edit().putBoolean("boot", !boot).commit();
                    } else if (which == 2) {
                        startActivity(new Intent(MainActivity.this, PairActivity.class));
                    } else if (which == 3) {
                        confirmForget();
                    }
                }
            })
            .setOnDismissListener(new DialogInterface.OnDismissListener() {
                @Override public void onDismiss(DialogInterface d) { immersive(); }
            })
            .show();
    }

    private void confirmForget() {
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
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
            .show();
    }
}
