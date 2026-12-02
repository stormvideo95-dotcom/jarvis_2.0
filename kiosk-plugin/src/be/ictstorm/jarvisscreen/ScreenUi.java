package be.ictstorm.jarvisscreen;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;

/**
 * The Jarvis home screen. All state lives in this object (outside the view), so KS can rebuild the
 * view at any time (theme change, UI scale) and it comes back the same. Mutators can be called from
 * any thread; drawing always happens on the main thread.
 */
final class ScreenUi implements OverlayFactory {
    interface Actions {
        void onTalk();
        void onDashboard();
    }

    static final String IDLE = "idle", LISTENING = "listening", THINKING = "thinking", SPEAKING = "speaking";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Actions actions;

    // ---- state (main thread only after posting) ----
    private boolean connected;
    private String problem = "";
    private String person = "";
    private String mode = IDLE;
    private String spoken = "";
    private String heard = "";
    private String said = "";
    private String cardTitle = "", cardBig = "", cardText = "";
    private List<String> cardItems = new ArrayList<>();
    private long cardUntil;
    private long replyUntil;
    private int cardSeconds = 60;

    // ---- views (null while KS has no view) ----
    private KsTheme theme;
    private View root;
    private View dot, pulse;
    private TextView status, clock, date, greeting, modeText, cardTitleView, cardBigView, cardTextView;
    private TextView heardView, saidView;
    private LinearLayout card, cardList, replyBox;
    private ObjectAnimator pulseAnim;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            render();
            main.postDelayed(this, 5000);
        }
    };

    ScreenUi(Actions actions) {
        this.actions = actions;
    }

    // ---- mutators ------------------------------------------------------------------
    void setConnected(final boolean ok, final String why) {
        post(new Runnable() { @Override public void run() { connected = ok; problem = why == null ? "" : why; render(); } });
    }

    void setProblem(final String why) {
        post(new Runnable() { @Override public void run() { problem = why == null ? "" : why; render(); } });
    }

    void setPerson(final String name) {
        post(new Runnable() { @Override public void run() { person = name == null ? "" : name; render(); } });
    }

    void setMode(final String m, final String text) {
        post(new Runnable() { @Override public void run() {
            mode = m;
            if (text != null) spoken = text;
            render();
            if (LISTENING.equals(m)) {   // nothing came back: drop the listening look after a while
                main.postDelayed(new Runnable() { @Override public void run() {
                    if (LISTENING.equals(mode)) { mode = IDLE; render(); }
                } }, 12000);
            }
        } });
    }

    void setCardSeconds(int s) {
        cardSeconds = Math.max(10, s);
    }

    void showCard(final String title, final String big, final String text, final List<String> items) {
        post(new Runnable() { @Override public void run() {
            cardTitle = title; cardBig = big; cardText = text;
            cardItems = new ArrayList<>(items);
            cardUntil = System.currentTimeMillis() + cardSeconds * 1000L;
            render();
        } });
    }

    void clearCard() {
        post(new Runnable() { @Override public void run() { cardUntil = 0; render(); } });
    }

    void showReply(final String h, final String s) {
        post(new Runnable() { @Override public void run() {
            heard = h; said = s;
            replyUntil = System.currentTimeMillis() + cardSeconds * 1000L;
            render();
        } });
    }

    void stop() {
        main.removeCallbacksAndMessages(null);
    }

    private void post(Runnable r) {
        main.post(r);
    }

    // ---- view ------------------------------------------------------------------------
    @Override
    public View create(Context ctx, KsTheme t) {
        theme = t;
        FrameLayout root = new FrameLayout(ctx);
        this.root = root;
        if (pulseAnim != null) pulseAnim.cancel();
        root.setBackgroundColor(t.color("surface"));

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(t.px(24), t.px(20), t.px(24), t.px(24));
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // top: status dot, "Jarvis", connection text
        LinearLayout top = new LinearLayout(ctx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        dot = new View(ctx);
        top.addView(dot, new LinearLayout.LayoutParams(t.px(10), t.px(10)));
        TextView name = new TextView(ctx);
        name.setText("Jarvis");
        t.styleText(name, 16, 600, "onSurface");
        name.setPadding(t.px(10), 0, t.px(10), 0);
        top.addView(name);
        status = new TextView(ctx);
        t.styleText(status, 13, 400, "onSurfaceVariant");
        status.setSingleLine(true);
        status.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(status, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(top);

        // clock block
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        head.setPadding(0, t.px(28), 0, t.px(12));
        clock = new TextView(ctx);
        t.styleText(clock, 76, 300, "onSurface");
        clock.setGravity(Gravity.CENTER);
        head.addView(clock);
        date = new TextView(ctx);
        t.styleText(date, 17, 400, "onSurfaceVariant");
        date.setGravity(Gravity.CENTER);
        head.addView(date);
        greeting = new TextView(ctx);
        t.styleText(greeting, 24, 500, "primary");
        greeting.setGravity(Gravity.CENTER);
        greeting.setPadding(0, t.px(14), 0, 0);
        head.addView(greeting);
        col.addView(head);

        // listening / speaking line with a pulsing dot
        LinearLayout modeRow = new LinearLayout(ctx);
        modeRow.setGravity(Gravity.CENTER);
        modeRow.setPadding(0, t.px(4), 0, t.px(12));
        pulse = new View(ctx);
        GradientDrawable p = new GradientDrawable();
        p.setShape(GradientDrawable.OVAL);
        p.setColor(t.color("primary"));
        pulse.setBackground(p);
        modeRow.addView(pulse, new LinearLayout.LayoutParams(t.px(14), t.px(14)));
        modeText = new TextView(ctx);
        t.styleText(modeText, 16, 500, "onSurface");
        modeText.setPadding(t.px(10), 0, 0, 0);
        modeText.setMaxLines(2);
        modeText.setEllipsize(TextUtils.TruncateAt.END);
        modeRow.addView(modeText, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(modeRow);
        pulseAnim = ObjectAnimator.ofFloat(pulse, "alpha", 1f, 0.25f);
        pulseAnim.setDuration(650);
        pulseAnim.setRepeatMode(ValueAnimator.REVERSE);
        pulseAnim.setRepeatCount(ValueAnimator.INFINITE);

        // middle: card + reply, takes the free space
        LinearLayout middle = new LinearLayout(ctx);
        middle.setOrientation(LinearLayout.VERTICAL);
        col.addView(middle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(t.card());
        card.setPadding(t.px(20), t.px(18), t.px(20), t.px(18));
        cardTitleView = new TextView(ctx);
        t.styleText(cardTitleView, 18, 600, "onSurface");
        card.addView(cardTitleView);
        cardBigView = new TextView(ctx);
        t.styleText(cardBigView, 44, 500, "primary");
        card.addView(cardBigView);
        cardTextView = new TextView(ctx);
        t.styleText(cardTextView, 16, 400, "onSurfaceVariant");
        cardTextView.setPadding(0, t.px(4), 0, 0);
        cardTextView.setMaxLines(8);
        cardTextView.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(cardTextView);
        cardList = new LinearLayout(ctx);
        cardList.setOrientation(LinearLayout.VERTICAL);
        cardList.setPadding(0, t.px(6), 0, 0);
        card.addView(cardList);
        middle.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        replyBox = new LinearLayout(ctx);
        replyBox.setOrientation(LinearLayout.VERTICAL);
        replyBox.setPadding(t.px(4), t.px(16), t.px(4), 0);
        heardView = new TextView(ctx);
        t.styleText(heardView, 14, 400, "onSurfaceVariant");
        heardView.setMaxLines(2);
        heardView.setEllipsize(TextUtils.TruncateAt.END);
        replyBox.addView(heardView);
        saidView = new TextView(ctx);
        t.styleText(saidView, 18, 400, "onSurface");
        saidView.setPadding(0, t.px(4), 0, 0);
        saidView.setMaxLines(5);
        saidView.setEllipsize(TextUtils.TruncateAt.END);
        replyBox.addView(saidView);
        middle.addView(replyBox);

        // bottom buttons
        LinearLayout buttons = new LinearLayout(ctx);
        buttons.setGravity(Gravity.CENTER);
        TextView talk = new TextView(ctx);
        talk.setText("Praat met Jarvis");
        t.stylePill(talk, true);
        talk.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { try { actions.onTalk(); } catch (Exception ignored) { } }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(0, 0, t.px(8), 0);
        buttons.addView(talk, lp);
        TextView dash = new TextView(ctx);
        dash.setText("Dashboard");
        t.stylePill(dash, false);
        dash.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { try { actions.onDashboard(); } catch (Exception ignored) { } }
        });
        buttons.addView(dash);
        col.addView(buttons);

        main.removeCallbacks(tick);
        main.post(tick);
        return root;
    }

    @Override
    public void onThemeChanged(View view, KsTheme t) {
        if (view != root) return;
        theme = t;
        view.setBackgroundColor(t.color("surface"));
        render();
    }

    @Override
    public void onDestroy(View view) {
        if (view != root) return;   // an older view going away after KS built a new one
        root = null;
        if (pulseAnim != null) pulseAnim.cancel();
        main.removeCallbacks(tick);
        dot = pulse = null;
        status = clock = date = greeting = modeText = cardTitleView = cardBigView = cardTextView = null;
        heardView = saidView = null;
        card = cardList = replyBox = null;
        pulseAnim = null;
    }

    // ---- drawing -----------------------------------------------------------------------
    private void render() {
        if (clock == null || theme == null) return;
        KsTheme t = theme;
        Date now = new Date();
        clock.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(now));
        String d = new SimpleDateFormat("EEEE d MMMM", new Locale("nl", "BE")).format(now);
        date.setText(d.substring(0, 1).toUpperCase(Locale.ROOT) + d.substring(1));

        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(t.color(!connected ? "error" : problem.isEmpty() ? "success" : "tertiary"));
        dot.setBackground(g);
        status.setText(!connected ? (problem.isEmpty() ? "Verbinden met de Pi…" : problem)
            : problem.isEmpty() ? "Zeg \"Hey Jarvis\"" : problem);

        if (person.isEmpty()) {
            greeting.setText("");
            greeting.setVisibility(View.GONE);
        } else {
            greeting.setText("Hoi " + person.split(" ")[0]);
            greeting.setVisibility(View.VISIBLE);
        }

        boolean active = !IDLE.equals(mode);
        modeText.setText(LISTENING.equals(mode) ? "Ik luister…"
            : THINKING.equals(mode) ? "Even denken…"
            : SPEAKING.equals(mode) ? (spoken.isEmpty() ? "Jarvis praat…" : spoken) : "");
        pulse.setVisibility(active ? View.VISIBLE : View.INVISIBLE);
        if (active && !pulseAnim.isRunning()) pulseAnim.start();
        if (!active && pulseAnim.isRunning()) {
            pulseAnim.cancel();
            pulse.setAlpha(1f);
        }

        long ms = System.currentTimeMillis();
        boolean showCard = ms < cardUntil;
        card.setVisibility(showCard ? View.VISIBLE : View.GONE);
        if (showCard) {
            setOrHide(cardTitleView, cardTitle);
            setOrHide(cardBigView, cardBig);
            setOrHide(cardTextView, cardText);
            cardList.removeAllViews();
            for (String item : cardItems) {
                TextView row = new TextView(cardList.getContext());
                row.setText("•  " + item);
                t.styleText(row, 16, 400, "onSurface");
                row.setPadding(0, t.px(3), 0, t.px(3));
                cardList.addView(row);
            }
        }
        boolean showReply = ms < replyUntil && !SPEAKING.equals(mode);
        replyBox.setVisibility(showReply ? View.VISIBLE : View.GONE);
        if (showReply) {
            heardView.setText(heard.isEmpty() ? "" : "Jij: " + heard);
            heardView.setVisibility(heard.isEmpty() ? View.GONE : View.VISIBLE);
            saidView.setText(said);
        }
    }

    private static void setOrHide(TextView v, String text) {
        v.setText(text == null ? "" : text);
        v.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
    }
}
