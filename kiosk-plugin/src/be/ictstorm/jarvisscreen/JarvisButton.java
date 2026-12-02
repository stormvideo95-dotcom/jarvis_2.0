package be.ictstorm.jarvisscreen;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;

/** The small "Jarvis" button over the dashboard: one tap brings the Jarvis screen back. */
final class JarvisButton implements OverlayFactory {
    private final Runnable onTap;

    JarvisButton(Runnable onTap) {
        this.onTap = onTap;
    }

    @Override
    public View create(Context ctx, KsTheme t) {
        TextView pill = new TextView(ctx);
        pill.setText("Jarvis");
        t.stylePill(pill, true);
        pill.setPadding(t.px(18), t.px(12), t.px(20), t.px(12));
        try {
            Drawable icon = t.icon("mdi:robot-happy-outline", "onPrimary");
            if (icon != null) {
                icon.setBounds(0, 0, t.px(20), t.px(20));
                pill.setCompoundDrawables(icon, null, null, null);
                pill.setCompoundDrawablePadding(t.px(8));
            }
        } catch (LinkageError ignored) {
            // older Kiosk Satellite without icons: text only
        }
        pill.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    onTap.run();
                } catch (Exception ignored) {
                }
            }
        });
        return pill;
    }
}
