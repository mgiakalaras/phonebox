package net.oxog.phonebox.lite;

/**
 * A look for the panel: colours, the shape of the cards, the font and the label style. Only numbers and flags, no
 * images, so switching themes costs nothing; the screen is rebuilt with the new values.
 */
final class Theme {
    static final int ROUND = 0, BRACKETS = 1, CHAMFER = 2;

    final String id, name;
    int bg, card, track, text, muted, title;
    int cpu, gpu, ram, down, up;
    int ok = 0xFF22C55E, bad = 0xFFEF4444, warm = 0xFFF59E0B;
    int button, buttonText;
    int border;
    float borderDp, radiusDp = 14;
    int style = ROUND;
    boolean mono, dark = true, upperValues;
    String labelPrefix = "";
    /** Cards are slightly see-through so the background shows (255 = solid). */
    int cardAlpha = 0xD8;
    int backdrop = Backdrop.GLOW;

    private Theme(String id, String name) { this.id = id; this.name = name; }

    private Theme colors(int bg, int card, int track, int text, int muted) {
        this.bg = bg; this.card = card; this.track = track; this.text = text; this.muted = muted; this.title = muted;
        this.button = text; this.buttonText = bg; this.border = 0;
        return this;
    }

    private Theme accents(int cpu, int gpu, int ram, int down, int up) {
        this.cpu = cpu; this.gpu = gpu; this.ram = ram; this.down = down; this.up = up;
        return this;
    }

    static final Theme[] ALL = build();

    private static Theme[] build() {
        Theme midnight = new Theme("midnight", "Midnight")
            .colors(0xFF0B0F14, 0xFF151B23, 0xFF232C38, 0xFFE6EDF3, 0xFF8B98A9)
            .accents(0xFF38BDF8, 0xFFA78BFA, 0xFF34D399, 0xFFFBBF24, 0xFFF472B6);

        Theme amoled = new Theme("amoled", "AMOLED Black")
            .colors(0xFF000000, 0xFF080808, 0xFF1A1A1A, 0xFFC8C8C8, 0xFF666666)
            .accents(0xFF2B8FBF, 0xFF8064C8, 0xFF2AA67A, 0xFFC99A1E, 0xFFC25A92);
        amoled.button = 0xFF2A2A2A;
        amoled.cardAlpha = 0xFF;
        amoled.backdrop = Backdrop.NONE;
        amoled.buttonText = 0xFFC8C8C8;

        Theme nyx = new Theme("nyx", "Nyx")
            .colors(0xFF0A0612, 0xFF140D22, 0xFF2A1D42, 0xFFEDE7FF, 0xFF9A8CBF)
            .accents(0xFF22D3EE, 0xFFC084FC, 0xFF818CF8, 0xFF22D3EE, 0xFFE879F9);
        nyx.title = 0xFFC084FC;
        nyx.radiusDp = 18;
        nyx.border = 0xFF3B2A5E;
        nyx.borderDp = 1;
        nyx.button = 0xFFC084FC;
        nyx.buttonText = 0xFF0A0612;
        nyx.backdrop = Backdrop.STARS;
        nyx.cardAlpha = 0xC8;

        Theme tech = new Theme("tech", "Tech")
            .colors(0xFF04070C, 0xFF08111D, 0xFF12243A, 0xFFD6F4FF, 0xFF5E86A3)
            .accents(0xFF00E5FF, 0xFF4D9FFF, 0xFF00FFA3, 0xFF00E5FF, 0xFF4D9FFF);
        tech.style = BRACKETS;
        tech.radiusDp = 2;
        tech.border = 0xFF00E5FF;
        tech.borderDp = 1;
        tech.mono = true;
        tech.title = 0xFF00E5FF;
        tech.labelPrefix = "// ";
        tech.button = 0xFF00E5FF;
        tech.buttonText = 0xFF04070C;
        tech.backdrop = Backdrop.GRID;
        tech.cardAlpha = 0xD0;

        Theme cyber = new Theme("cyberpunk", "Cyberpunk")
            .colors(0xFF0A0A0F, 0xFF14101C, 0xFF2C2238, 0xFFF4F4F4, 0xFFA593B8)
            .accents(0xFFFCEE0A, 0xFFFF2A6D, 0xFF05D9E8, 0xFFFCEE0A, 0xFFFF2A6D);
        cyber.style = CHAMFER;
        cyber.radiusDp = 14; // the size of the cut corners
        cyber.border = 0xFFFCEE0A;
        cyber.borderDp = 1.5f;
        cyber.mono = true;
        cyber.upperValues = true;
        cyber.title = 0xFFFF2A6D;
        cyber.labelPrefix = "■ ";
        cyber.button = 0xFFFCEE0A;
        cyber.buttonText = 0xFF0A0A0F;
        cyber.backdrop = Backdrop.SYNTH;
        cyber.cardAlpha = 0xD0;

        Theme terminal = new Theme("terminal", "Terminal")
            .colors(0xFF000000, 0xFF010801, 0xFF0D260D, 0xFF33FF66, 0xFF1C9940)
            .accents(0xFF33FF66, 0xFF7CFF4F, 0xFF00E676, 0xFFFFB000, 0xFF33FF66);
        terminal.radiusDp = 0;
        terminal.border = 0xFF145214;
        terminal.borderDp = 1;
        terminal.mono = true;
        terminal.labelPrefix = "> ";
        terminal.button = 0xFF0D260D;
        terminal.buttonText = 0xFF33FF66;
        terminal.ok = 0xFF33FF66;
        terminal.backdrop = Backdrop.SCANLINES;
        terminal.cardAlpha = 0xE0;

        Theme light = new Theme("light", "Light")
            .colors(0xFFEEF1F5, 0xFFFFFFFF, 0xFFDDE3EA, 0xFF111827, 0xFF5B6576)
            .accents(0xFF0284C7, 0xFF7C3AED, 0xFF059669, 0xFFD97706, 0xFFDB2777);
        light.dark = false;
        light.border = 0xFFDDE3EA;
        light.borderDp = 1;
        light.cardAlpha = 0xE8;
        light.backdrop = Backdrop.SOFT;

        return new Theme[] { midnight, amoled, nyx, tech, cyber, terminal, light };
    }

    static Theme byId(String id) {
        for (Theme t : ALL) if (t.id.equals(id)) return t;
        return ALL[0];
    }

    static Theme amoled() { return byId("amoled"); }
}
