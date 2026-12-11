package app.ydj1000helper;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;

/**
 * Covers Android's white "Power off" box with the spinner YDJ-1000 shows (its PowerScreen), drawn in the same
 * place and at the same turn, so one picture stays up until the screen goes dark.
 */
final class PowerView extends View {
    private static final int GIVE_UP_MS = 45_000, TURN_MS = 1000; // as in PowerScreen
    private static final int SCREEN = 0xFF161616, RULE = 0xFF2B2B2B, ACCENT = 0xFF3D9BFF, FG = 0xFFF2F2F2; // as in Ui

    private final String text;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG), letters = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final RectF ring = new RectF();

    private PowerView(Context c, String text) {
        super(c);
        this.text = text;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        letters.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        letters.setTextAlign(Paint.Align.CENTER);
        letters.setColor(FG);
    }

    /** Call on the main thread. It goes away again should the Y1 stay on. */
    static void show(Context c, String text) {
        WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        PowerView v = new PowerView(c, text);
        try { // Android's error messages are the one kind of window that lies above its power box
            wm.addView(v, new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_SYSTEM_ERROR, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.OPAQUE));
        } catch (RuntimeException refused) {
            android.util.Log.w("YDJ1000Helper", "no spinner", refused); // turning off matters more
            return;
        }
        v.postDelayed(() -> {
            try { wm.removeView(v); } catch (RuntimeException gone) { /* already removed */ }
        }, GIVE_UP_MS);
    }

    @Override protected void onDraw(Canvas c) {
        float u = getWidth() / 480f, bar = 36 * u, radius = 34 * u, width = 7 * u, label = 64 * u;
        float y = bar + (getHeight() - bar - 2 * radius - label) / 2, r = radius - width / 2, cx = getWidth() / 2f, cy = y + radius;
        c.drawColor(SCREEN);
        ring.set(cx - r, cy - r, cx + r, cy + r);
        stroke.setStrokeWidth(width);
        stroke.setColor(RULE);
        c.drawOval(ring, stroke);
        stroke.setColor(ACCENT);
        c.drawArc(ring, (SystemClock.uptimeMillis() % TURN_MS) * 360f / TURN_MS - 90, 90, false, stroke);
        letters.setTextSize(28 * u);
        c.drawText(text, cx, y + 2 * radius + 16 * u + (label - 16 * u) / 2 - (letters.ascent() + letters.descent()) / 2, letters);
        postInvalidateOnAnimation();
    }
}
