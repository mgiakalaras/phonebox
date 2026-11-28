package net.oxog.phonebox.lite;

import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.InputStreamReader;

import javax.net.ssl.HttpsURLConnection;

/**
 * One live connection to the agent's /api/stream (server-sent events: "state" every second, plus "work" and
 * "event"). Reconnects after errors. Events and status changes are delivered on the main thread.
 */
final class StreamClient {
    interface Listener {
        void onEvent(String name, String data);
        /** online = the stream is open; detail = why it is not (shown on screen to help with setup problems). */
        void onStatus(boolean online, String detail);
    }

    private final Agent agent;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private volatile int generation;
    private volatile HttpsURLConnection current;

    StreamClient(Agent agent, Listener listener) {
        this.agent = agent;
        this.listener = listener;
    }

    void start() {
        if (running) return;
        running = true;
        final int gen = ++generation;
        Thread t = new Thread(new Runnable() {
            @Override public void run() { loop(gen); }
        }, "agent-stream");
        t.setDaemon(true);
        t.start();
    }

    void stop() {
        running = false;
        generation++;
        final HttpsURLConnection c = current;
        if (c != null) {
            // disconnect() may block on the network: never on the main thread
            new Thread(new Runnable() { @Override public void run() { c.disconnect(); } }).start();
        }
    }

    private boolean alive(int gen) { return running && gen == generation; }

    private void status(final int gen, final boolean online, final String detail) {
        main.post(new Runnable() {
            @Override public void run() { if (alive(gen)) listener.onStatus(online, detail); }
        });
    }

    private void loop(final int gen) {
        int failures = 0;
        while (alive(gen)) {
            boolean opened = false;
            HttpsURLConnection c = null;
            try {
                // the agent sends "state" every second, so 8 s of silence means the connection is dead
                c = agent.open("/api/stream", "GET", 8000);
                current = c;
                int code = c.getResponseCode();
                if (code == 403) throw new IllegalStateException("The computer refused this tablet (HTTP 403). Pair again from the menu.");
                if (code != 200) throw new IllegalStateException("HTTP " + code);
                opened = true;
                failures = 0;
                status(gen, true, null);
                BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"), 16 * 1024);
                String event = "message";
                StringBuilder data = new StringBuilder();
                String line;
                while (alive(gen) && (line = r.readLine()) != null) {
                    if (line.length() == 0) {
                        if (data.length() > 0) deliver(gen, event, data.toString());
                        event = "message";
                        data.setLength(0);
                    } else if (line.startsWith("event:")) {
                        event = line.substring(6).trim();
                    } else if (line.startsWith("data:")) {
                        data.append(line.substring(5).trim());
                    }
                }
            } catch (IllegalStateException e) {
                status(gen, false, e.getMessage());
            } catch (javax.net.ssl.SSLHandshakeException e) {
                status(gen, false, Agent.tlsProblem(e));
            } catch (Exception e) {
                status(gen, false, opened ? "Connection lost, reconnecting…"
                    : "Can't reach " + agent.pcName() + " (" + agent.currentHost() + "). Is PhoneBox running there?");
            } finally {
                if (current == c) current = null;
                if (c != null) c.disconnect();
            }
            if (!alive(gen)) break;
            failures++;
            long wait = opened ? 500 : Math.min(15000, 2000L * failures);
            try { Thread.sleep(wait); } catch (InterruptedException e) { break; }
        }
    }

    private void deliver(final int gen, final String event, final String data) {
        main.post(new Runnable() {
            @Override public void run() { if (alive(gen)) listener.onEvent(event, data); }
        });
    }
}
