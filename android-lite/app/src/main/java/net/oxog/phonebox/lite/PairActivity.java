package net.oxog.phonebox.lite;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Pairing over Wi-Fi with the computer's one-time code. Either the pairing link from PhoneBox's settings page
 * (opened on the tablet, or pasted here), or the computer's address, port and code typed in. In both cases the
 * user confirms the certificate check code the computer shows before the code is sent.
 */
public final class PairActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private Agent agent;
    private EditText link, host, port, code;
    private TextView status;
    private Button pair;
    private boolean busy;
    private static final int SCAN = 11;

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != SCAN || resultCode != RESULT_OK || data == null) return;
        String found = data.getStringExtra(ScanActivity.EXTRA_LINK);
        if (found == null) return;
        link.setText(found);
        startPairing();
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        agent = new Agent(this);
        build();
        handle(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handle(intent);
    }

    private void handle(Intent intent) {
        Uri data = intent == null ? null : intent.getData();
        if (data == null) return;
        link.setText(data.toString());
        startPairing();
    }

    private void build() {
        Context c = this;
        int pad = Views.dp(c, 24);
        ScrollView scroll = new ScrollView(c);
        scroll.setBackgroundColor(Views.BG);
        scroll.setFillViewport(true);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad, pad, pad);
        scroll.addView(col);

        TextView title = Views.text(c, 26, Views.TEXT, true);
        title.setText("Pair with your computer");
        col.addView(title);

        TextView help = new TextView(c);
        help.setTextColor(Views.MUTED);
        help.setTextSize(15);
        help.setLineSpacing(0, 1.2f);
        help.setPadding(0, Views.dp(c, 12), 0, Views.dp(c, 16));
        help.setText("On the computer, open PhoneBox's settings and turn on Wi-Fi access, then choose "
            + "\"Pair a phone over Wi-Fi\".\n\n"
            + "Then either:\n"
            + "  • tap \"Scan the QR code\" and point the tablet at the right-hand QR code;\n"
            + "  • or scan it with a QR scanner app, choose COPY (not open: the web page only works with the full "
            + "PhoneBox app), and tap Paste below;\n"
            + "  • or use \"Copy the pairing link\" on the computer, send it to this tablet (e-mail, Viber…), copy it "
            + "and tap Paste;\n"
            + "  • or type the address, port and pairing code (in the link: h=, port= and c=).\n\n"
            + "The 8-character code the computer shows (like 3003 AB77) is only the check code; "
            + "you confirm it at the end.\n\n"
            + "The tablet and the computer must be on the same Wi-Fi network.");
        col.addView(help);

        Button scan = new Button(c);
        scan.setText("Scan the QR code with the camera");
        scan.setTextSize(18);
        col.addView(scan, full(c));
        scan.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startActivityForResult(new Intent(PairActivity.this, ScanActivity.class), SCAN); }
        });
        TextView or0 = Views.text(c, 14, Views.MUTED, true);
        or0.setText("— or —");
        or0.setGravity(Gravity.CENTER);
        or0.setPadding(0, Views.dp(c, 14), 0, Views.dp(c, 14));
        col.addView(or0, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        link = field(c, "Pairing link (https://ersinkoc.github.io/phonebox/pair/#v=1&…)", InputType.TYPE_TEXT_VARIATION_URI);
        link.setSingleLine(false);
        link.setMaxLines(4);
        col.addView(link, full(c));

        Button paste = new Button(c);
        paste.setText("Paste link and pair");
        LinearLayout.LayoutParams pal = full(c);
        pal.topMargin = Views.dp(c, 8);
        col.addView(paste, pal);
        paste.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pasteAndPair(); }
        });

        TextView or = Views.text(c, 14, Views.MUTED, true);
        or.setText("— or —");
        or.setGravity(Gravity.CENTER);
        or.setPadding(0, Views.dp(c, 14), 0, Views.dp(c, 14));
        col.addView(or, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout addr = Views.row(c, 0);
        host = field(c, "Address, e.g. 192.168.1.20", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        port = field(c, "Port", InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 3f);
        hl.rightMargin = Views.dp(c, 10);
        addr.addView(host, hl);
        addr.addView(port, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(addr, full(c));

        code = field(c, "Pairing code (c= in the link, about 22 characters)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        LinearLayout.LayoutParams cl = full(c);
        cl.topMargin = Views.dp(c, 10);
        col.addView(code, cl);

        pair = new Button(c);
        pair.setText("Pair");
        pair.setTextSize(18);
        LinearLayout.LayoutParams pl = full(c);
        pl.topMargin = Views.dp(c, 20);
        col.addView(pair, pl);
        pair.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startPairing(); }
        });

        status = new TextView(c);
        status.setTextColor(Views.TEXT);
        status.setTextSize(15);
        status.setPadding(0, Views.dp(c, 16), 0, 0);
        col.addView(status);

        setContentView(scroll);
    }

    private static EditText field(Context c, String hint, int type) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(Views.MUTED);
        e.setTextColor(Views.TEXT);
        e.setSingleLine(true);
        e.setInputType(type);
        return e;
    }

    private static LinearLayout.LayoutParams full(Context c) {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private void say(String text, boolean error) {
        status.setTextColor(error ? Views.BAD : Views.TEXT);
        status.setText(text);
    }

    private void setBusy(boolean b) {
        busy = b;
        pair.setEnabled(!b);
    }

    private void pasteAndPair() {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        CharSequence text = null;
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0)
            text = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
        if (text == null || PairLink.parse(text.toString()) == null) {
            say("The clipboard has no PhoneBox pairing link. Copy the link (or the QR scanner's text) first.", true);
            return;
        }
        link.setText(text.toString().trim());
        startPairing();
    }

    private void startPairing() {
        if (busy) return;
        String l = link.getText().toString().trim();
        if (l.length() > 0) {
            final PairLink p = PairLink.parse(l);
            if (p == null) { say("That doesn't look like a PhoneBox pairing link. Copy it again from the computer.", true); return; }
            confirm(p.pc, p.fingerprint, new Runnable() {
                @Override public void run() { claim(p.pc, p.fingerprint, p.port, p.hosts, p.code); }
            });
            return;
        }
        final String h = host.getText().toString().trim();
        final String cd = code.getText().toString().trim();
        int pt;
        try { pt = Integer.parseInt(port.getText().toString().trim()); } catch (NumberFormatException e) { pt = -1; }
        if (!PairLink.isLocalAddress(h)) { say("Type the computer's local address, e.g. 192.168.1.20.", true); return; }
        if (pt < 1 || pt > 65535) { say("Type the port (a number, shown in the link as port=).", true); return; }
        if (cd.replace(" ", "").matches("[0-9A-Fa-f]{8}")) {
            say("That is the check code, not the pairing code. The pairing code is in the link (c=…, about 22 "
                + "characters). Easiest: scan the QR code with a QR scanner app, copy the text and tap Paste.", true);
            return;
        }
        if (!PairLink.isCode(cd)) { say("Type the pairing code (in the link as c=; 16 or more letters and digits).", true); return; }
        final int portNum = pt;
        setBusy(true);
        say("Connecting to " + h + ":" + portNum + "…", false);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final String fp = Agent.probeFingerprint(h, portNum);
                    main.post(new Runnable() {
                        @Override public void run() {
                            setBusy(false);
                            confirm(h, fp, new Runnable() {
                                @Override public void run() {
                                    List<String> hosts = new ArrayList<String>();
                                    hosts.add(h);
                                    claim(null, fp, portNum, hosts, cd);
                                }
                            });
                        }
                    });
                } catch (final Agent.PairException e) {
                    main.post(new Runnable() { @Override public void run() { setBusy(false); say(e.getMessage(), true); } });
                }
            }
        }).start();
    }

    /** The computer shows the start of its certificate fingerprint next to the QR code; it must match. */
    private void confirm(String pc, String fingerprint, final Runnable go) {
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("Pair with " + pc + "?")
            .setMessage("Check that the computer shows this code next to its pairing QR code:\n\n"
                + Tls.check(fingerprint) + "\n\nIf it is different, don't pair.")
            .setPositiveButton("It matches", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { go.run(); }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void claim(final String pc, final String fp, final int portNum, final List<String> hosts, final String cd) {
        setBusy(true);
        say("Pairing…", false);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    agent.claim(pc, fp, portNum, hosts, cd);
                    main.post(new Runnable() {
                        @Override public void run() {
                            Intent open = new Intent(PairActivity.this, MainActivity.class);
                            open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(open);
                            finish();
                        }
                    });
                } catch (final Agent.PairException e) {
                    main.post(new Runnable() { @Override public void run() { setBusy(false); say(e.getMessage(), true); } });
                }
            }
        }).start();
    }
}
