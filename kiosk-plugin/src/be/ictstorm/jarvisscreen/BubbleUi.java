package be.ictstorm.jarvisscreen;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;

/**
 * Jarvis as a small round bubble in the corner, over every Compass screen. When Jarvis listens,
 * talks or shows something, a dark panel opens above the bubble and closes again by itself.
 * Always dark, whatever theme Kiosk Satellite uses. State lives here, outside the view.
 */
final class BubbleUi implements OverlayFactory {
    interface Actions {
        void onTalk();
    }

    static final String IDLE = "idle", LISTENING = "listening", THINKING = "thinking", SPEAKING = "speaking";

    // dark palette
    private static final int BG = 0xF2161A22, CARD = 0xFF1F2430, TEXT = 0xFFE8EAF0, MUTED = 0xFF8B93A7;
    private static final int ACCENT = 0xFF8AB4F8, ON_ACCENT = 0xFF0B2A4A;
    private static final int GREEN = 0xFF3FB950, RED = 0xFFF85149, AMBER = 0xFFE3B341;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Actions actions;

    // ---- state ----
    private boolean connected;
    private String problem = "";
    private String person = "";
    private String mode = IDLE;
    private String spoken = "";
    private String heard = "", said = "";
    private String cardTitle = "", cardBig = "", cardText = "";
    private List<String> cardItems = new ArrayList<>();
    private long openUntil;          // panel stays open until then (cards, answers)
    private boolean showProblem;
    private int cardSeconds = 60;

    // ---- views ----
    private View root;
    private KsTheme theme;
    private LinearLayout panel, card, cardList, replyBox;
    private View dot;
    private TextView title, modeView, heardView, saidView, cardTitleView, cardBigView, cardTextView;
    private FrameLayout bubble;
    private GradientDrawable bubbleBg;
    private ObjectAnimator pulse;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            render();
            main.postDelayed(this, 2000);
        }
    };

    BubbleUi(Actions actions) {
        this.actions = actions;
    }

    // ---- mutators (any thread) ----------------------------------------------------------
    void setConnected(final boolean ok, final String why) {
        post(new Runnable() { @Override public void run() { connected = ok; problem = why == null ? "" : why; render(); } });
    }

    void setProblem(final String why) {
        post(new Runnable() { @Override public void run() { problem = why == null ? "" : why; render(); } });
    }

    /** Briefly open the panel to show what's wrong (after a tap while something is broken). */
    void flashProblem() {
        post(new Runnable() { @Override public void run() {
            showProblem = true;
            openUntil = System.currentTimeMillis() + 6000;
            render();
        } });
    }

    void setPerson(final String name) {
        post(new Runnable() { @Override public void run() { person = name == null ? "" : name; render(); } });
    }

    void setMode(final String m, final String text) {
        post(new Runnable() { @Override public void run() {
            mode = m;
            if (text != null) spoken = text;
            if (!IDLE.equals(m)) showProblem = false;
            if (IDLE.equals(m)) openUntil = Math.max(openUntil, System.currentTimeMillis() + 8000);
            render();
            if (LISTENING.equals(m)) {
                main.postDelayed(new Runnable() { @Override public void run() {
                    if (LISTENING.equals(mode)) { mode = IDLE; render(); }
                } }, 12000);
            }
        } });
    }

    void setCardSeconds(int s) {
        cardSeconds = Math.max(10, s);
    }

    void showCard(final String t, final String big, final String text, final List<String> items) {
        post(new Runnable() { @Override public void run() {
            cardTitle = t; cardBig = big; cardText = text;
            cardItems = new ArrayList<>(items);
            openUntil = System.currentTimeMillis() + cardSeconds * 1000L;
            render();
        } });
    }

    void showReply(final String h, final String s) {
        post(new Runnable() { @Override public void run() {
            heard = h; said = s;
            openUntil = System.currentTimeMillis() + cardSeconds * 1000L;
            render();
        } });
    }

    void open() {
        post(new Runnable() { @Override public void run() {
            openUntil = System.currentTimeMillis() + cardSeconds * 1000L;
            render();
        } });
    }

    void close() {
        post(new Runnable() { @Override public void run() {
            openUntil = 0;
            cardTitle = cardBig = cardText = "";
            cardItems = new ArrayList<>();
            heard = said = "";
            showProblem = false;
            render();
        } });
    }

    void stop() {
        main.removeCallbacksAndMessages(null);
    }

    private void post(Runnable r) {
        main.post(r);
    }

    // ---- view -------------------------------------------------------------------------------
    @Override
    public View create(Context ctx, KsTheme t) {
        theme = t;
        if (pulse != null) pulse.cancel();
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.END);
        root = col;

        // panel above the bubble
        panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(round(BG, t.px(22), 0, 0));
        panel.setPadding(t.px(18), t.px(14), t.px(18), t.px(16));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(t.px(400), ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.setMargins(0, 0, 0, t.px(10));
        col.addView(panel, plp);

        LinearLayout head = new LinearLayout(ctx);
        head.setGravity(Gravity.CENTER_VERTICAL);
        dot = new View(ctx);
        head.addView(dot, new LinearLayout.LayoutParams(t.px(9), t.px(9)));
        title = text(ctx, t, 15, true, TEXT);
        title.setPadding(t.px(8), 0, t.px(8), 0);
        head.addView(title);
        modeView = text(ctx, t, 13, false, MUTED);
        modeView.setSingleLine(true);
        modeView.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(modeView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView x = text(ctx, t, 18, false, MUTED);
        x.setText("✕");
        x.setPadding(t.px(10), t.px(2), t.px(2), t.px(2));
        x.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { close(); }
        });
        head.addView(x);
        panel.addView(head);

        replyBox = new LinearLayout(ctx);
        replyBox.setOrientation(LinearLayout.VERTICAL);
        replyBox.setPadding(0, t.px(10), 0, 0);
        heardView = text(ctx, t, 13, false, MUTED);
        heardView.setMaxLines(2);
        heardView.setEllipsize(TextUtils.TruncateAt.END);
        replyBox.addView(heardView);
        saidView = text(ctx, t, 17, false, TEXT);
        saidView.setPadding(0, t.px(3), 0, 0);
        saidView.setMaxLines(6);
        saidView.setEllipsize(TextUtils.TruncateAt.END);
        replyBox.addView(saidView);
        panel.addView(replyBox);

        card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(CARD, t.px(16), 0, 0));
        card.setPadding(t.px(14), t.px(12), t.px(14), t.px(12));
        cardTitleView = text(ctx, t, 16, true, TEXT);
        card.addView(cardTitleView);
        cardBigView = text(ctx, t, 38, true, ACCENT);
        card.addView(cardBigView);
        cardTextView = text(ctx, t, 14, false, MUTED);
        cardTextView.setMaxLines(8);
        cardTextView.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(cardTextView);
        cardList = new LinearLayout(ctx);
        cardList.setOrientation(LinearLayout.VERTICAL);
        card.addView(cardList);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, t.px(12), 0, 0);
        panel.addView(card, clp);

        // the bubble
        bubble = new FrameLayout(ctx);
        bubbleBg = new GradientDrawable();
        bubbleBg.setShape(GradientDrawable.OVAL);
        bubbleBg.setColor(ACCENT);
        bubble.setBackground(bubbleBg);
        ImageView icon = new ImageView(ctx);
        try {
            Drawable d = t.icon("mdi:robot-happy-outline", "onPrimary");
            if (d != null) {
                d.setTint(ON_ACCENT);
                icon.setImageDrawable(d);
            }
        } catch (LinkageError ignored) {
        }
        bubble.addView(icon, new FrameLayout.LayoutParams(t.px(30), t.px(30), Gravity.CENTER));
        bubble.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { try { actions.onTalk(); } catch (Exception ignored) { } }
        });
        bubble.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                if (openUntil > System.currentTimeMillis()) close(); else open();
                return true;
            }
        });
        col.addView(bubble, new LinearLayout.LayoutParams(t.px(64), t.px(64)));
        pulse = ObjectAnimator.ofPropertyValuesHolder(bubble,
            PropertyValuesHolder.ofFloat("scaleX", 1f, 1.12f), PropertyValuesHolder.ofFloat("scaleY", 1f, 1.12f));
        pulse.setDuration(600);
        pulse.setRepeatMode(ValueAnimator.REVERSE);
        pulse.setRepeatCount(ValueAnimator.INFINITE);

        main.removeCallbacks(tick);
        main.post(tick);
        return col;
    }

    @Override
    public void onDestroy(View view) {
        if (view != root) return;
        root = null;
        if (pulse != null) pulse.cancel();
        main.removeCallbacks(tick);
        panel = card = cardList = replyBox = null;
        dot = null;
        title = modeView = heardView = saidView = cardTitleView = cardBigView = cardTextView = null;
        bubble = null;
        bubbleBg = null;
        pulse = null;
    }

    // ---- drawing --------------------------------------------------------------------------------
    private void render() {
        if (root == null || theme == null) return;
        KsTheme t = theme;
        long now = System.currentTimeMillis();
        boolean active = !IDLE.equals(mode);
        boolean open = active || now < openUntil;
        panel.setVisibility(open ? View.VISIBLE : View.GONE);

        int status = !connected ? RED : problem.isEmpty() ? GREEN : AMBER;
        bubbleBg.setStroke(t.px(3), status);
        if (active && !pulse.isRunning()) pulse.start();
        if (!active && pulse.isRunning()) {
            pulse.cancel();
            bubble.setScaleX(1f);
            bubble.setScaleY(1f);
        }
        if (!open) return;

        dot.setBackground(round(status, t.px(5), 0, 0));
        title.setText(person.isEmpty() ? "Jarvis" : "Jarvis · Hoi " + person.split(" ")[0]);
        modeView.setText(LISTENING.equals(mode) ? "Ik luister…"
            : THINKING.equals(mode) ? "Even denken…"
            : SPEAKING.equals(mode) ? "Aan het praten"
            : !connected ? (problem.isEmpty() ? "Verbinden…" : problem)
            : problem.isEmpty() ? "Zeg \"Hey Jarvis\"" : problem);

        String mainText = SPEAKING.equals(mode) && !spoken.isEmpty() ? spoken : said;
        if (showProblem && !problem.isEmpty()) mainText = problem;
        boolean hasReply = !mainText.isEmpty() || !heard.isEmpty();
        replyBox.setVisibility(hasReply ? View.VISIBLE : View.GONE);
        heardView.setText(heard.isEmpty() ? "" : "Jij: " + heard);
        heardView.setVisibility(heard.isEmpty() ? View.GONE : View.VISIBLE);
        saidView.setText(mainText);
        saidView.setVisibility(mainText.isEmpty() ? View.GONE : View.VISIBLE);

        boolean hasCard = !(cardTitle.isEmpty() && cardBig.isEmpty() && cardText.isEmpty() && cardItems.isEmpty());
        card.setVisibility(hasCard ? View.VISIBLE : View.GONE);
        if (hasCard) {
            setOrHide(cardTitleView, cardTitle);
            setOrHide(cardBigView, cardBig);
            setOrHide(cardTextView, cardText);
            cardList.removeAllViews();
            for (String item : cardItems) {
                TextView row = text(cardList.getContext(), t, 15, false, TEXT);
                row.setText("•  " + item);
                row.setPadding(0, t.px(3), 0, t.px(3));
                cardList.addView(row);
            }
        }
    }

    private static TextView text(Context ctx, KsTheme t, float sp, boolean bold, int color) {
        TextView v = new TextView(ctx);
        v.setTextSize(sp);
        v.setTextColor(color);
        Typeface tf = t.typeface(bold ? 500 : 400);
        if (tf != null) v.setTypeface(tf);
        return v;
    }

    private static GradientDrawable round(int color, int radius, int strokeWidth, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        if (strokeWidth > 0) g.setStroke(strokeWidth, strokeColor);
        return g;
    }

    private static void setOrHide(TextView v, String s) {
        v.setText(s == null ? "" : s);
        v.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
    }
}
