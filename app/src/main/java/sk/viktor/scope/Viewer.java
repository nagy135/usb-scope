package sk.viktor.scope;

import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

@android.annotation.SuppressLint("ViewConstructor") // Created only in code with a shared camera bitmap.
final class Viewer extends LinearLayout {
    static final int NAVY = 0xff101b29, PANEL = 0xff182938, MINT = 0xff72e3c5,
            WHITE = 0xffeef7fa, MUTED = 0xffa6bbca;
    private final MainActivity host;
    private final LinearLayout body, tools, message;
    private final TextView status, heading, detail, retry;
    private final View preview;
    private final Control rotate, mirror, freeze, save;
    private boolean streaming, saving, flipped;
    private int angle;

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private TextView label(String text, int sp, int color, boolean bold) {
        TextView t = new TextView(host);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(sp);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    Viewer(MainActivity host, Bitmap camera) {
        super(host);
        this.host = host;
        setOrientation(VERTICAL);
        setBackgroundColor(NAVY);
        if (android.os.Build.VERSION.SDK_INT >= 30) setOnApplyWindowInsetsListener((v, insets) -> {
            Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            setPadding(i.left, i.top, i.right, i.bottom);
            return insets;
        });
        LinearLayout header = new LinearLayout(host);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(13), 0, dp(22), 0);
        ImageView icon = new ImageView(host);
        icon.setImageResource(R.drawable.lens);
        header.addView(icon, dp(38), dp(38));
        TextView title = label("Scope", 23, WHITE, true);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        title.setPadding(dp(4), 0, 0, 0);
        header.addView(title, new LayoutParams(0,-1,1));
        status = label("", 14, MUTED, true);
        header.addView(status);
        addView(header, -1, dp(60));

        body = new LinearLayout(host);
        addView(body, new LayoutParams(-1, 0, 1));
        FrameLayout stage = new FrameLayout(host);
        stage.setBackgroundColor(0xff09121d);
        body.addView(stage, new LayoutParams(-1, -1, 1));
        preview = new View(host) {
            final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            @Override protected void onDraw(Canvas c) {
                float w = camera.getWidth(), h = camera.getHeight();
                boolean swap = angle % 180 != 0;
                float scale = Math.min(getWidth() / (swap ? h : w), getHeight() / (swap ? w : h));
                c.translate(getWidth()/2f, getHeight()/2f);
                c.scale(flipped ? -scale : scale, scale);
                c.rotate(angle);
                c.drawBitmap(camera, -w/2, -h/2, paint);
            }
        };
        stage.addView(preview);
        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);
        stage.addView(scroll);
        message = new LinearLayout(host);
        message.setOrientation(VERTICAL);
        message.setGravity(Gravity.CENTER);
        message.setPadding(dp(18), dp(10), dp(18), dp(10));
        scroll.addView(message);
        message.addView(new ProbeArt(), dp(196), dp(146));
        heading = label("", 25, WHITE, true);
        message.addView(heading);
        detail = label("", 16, MUTED, false);
        detail.setLineSpacing(dp(3), 1);
        detail.setPadding(0, dp(9), 0, dp(24));
        message.addView(detail);
        retry = label("", 16, NAVY, true);
        retry.setPadding(dp(26),0,dp(26),0);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(28));
        pill.setColor(MINT);
        retry.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33000000),pill,null));
        message.addView(retry, -2, dp(50));
        tools = new LinearLayout(host);
        tools.setGravity(Gravity.CENTER);
        body.addView(tools);
        rotate = new Control("Rotate", host::rotate);
        mirror = new Control("Mirror", host::flip);
        freeze = new Control("Freeze", host::freeze);
        save = new Control("Save photo", host::save);
        arrange(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
    }

    void arrange(boolean wide) {
        body.setOrientation(wide ? HORIZONTAL : VERTICAL);
        tools.setOrientation(wide ? VERTICAL : HORIZONTAL);
        tools.setLayoutParams(wide ? new LayoutParams(dp(96), -1) : new LayoutParams(-1, dp(108)));
        for (int i = 0; i < tools.getChildCount(); i++)
            tools.getChildAt(i).setLayoutParams(wide ? new LayoutParams(-1,0,1) : new LayoutParams(0,-1,1));
        message.getChildAt(0).setVisibility(wide ? GONE : VISIBLE);
    }

    void message(String title, String info, String action, Runnable callback) {
        streaming = false;
        status.setText(action == null ? "Connecting" : "Offline");
        status.setTextColor(MUTED);
        heading.setText(title);
        detail.setText(info);
        retry.setText(action);
        retry.setVisibility(action == null ? GONE : VISIBLE);
        retry.setOnClickListener(v -> callback.run());
        preview.setVisibility(GONE);
        ((View)message.getParent()).setVisibility(VISIBLE);
        freeze.update("Freeze", false);
        mirror.update("Mirror", false);
        enableTools();
    }

    void showFrame(boolean frozen, boolean flip, int degrees) {
        streaming = true;
        flipped = flip;
        angle = degrees;
        status.setText(frozen ? "Ⅱ   Frozen" : "●   Live   ·   640 × 480");
        status.setTextColor(frozen ? 0xffffce82 : MINT);
        ((View)message.getParent()).setVisibility(GONE);
        preview.setVisibility(VISIBLE);
        freeze.update(frozen ? "Resume" : "Freeze", frozen);
        mirror.update("Mirror", flip);
        enableTools();
        redraw();
    }

    void redraw() { preview.invalidate(); }
    void saving(boolean value) { saving = value; enableTools(); }
    private void enableTools() {
        for (Control item : new Control[]{rotate, mirror, freeze, save}) {
            item.setEnabled(streaming && !(saving && item == save));
            item.setAlpha(item.isEnabled() ? 1f : .45f);
        }
    }

    private static final float[] ARROW = {-4,-13,0,-9, 0,-9,-4,-5};
    private static final float[] MIRROR = {4,-9,4,9, 4,9,12,9, 12,9,4,-9};
    private static final float[] PLAY = {-7,-11,10,0, 10,0,-7,11, -7,11,-7,-11};
    private static final float[] PAUSE = {-5,-9,-5,9, 5,-9,5,9};
    private static final float[] BEAMS = {42,0,66,0, 41,-10,59,-18, 41,10,59,18};

    private class Control extends TextView {
        boolean active;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Control(String name, Runnable click) {
            super(host);
            setGravity(Gravity.CENTER);
            setTextSize(13);
            setPadding(0, dp(34), 0, 0);
            setBackground(new RippleDrawable(ColorStateList.valueOf(0x3372e3c5), null, null));
            setOnClickListener(v -> click.run());
            setFocusable(true);
            update(name, false);
            tools.addView(this);
        }
        void update(String name, boolean on) {
            active = on;
            setText(name);
            setTextColor(on ? MINT : WHITE);
            invalidate();
        }
        @Override public CharSequence getAccessibilityClassName() { return Button.class.getName(); }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            c.save();
            c.translate(getWidth()/2f, getHeight()/2f - dp(12));
            float d = getResources().getDisplayMetrics().density;
            c.scale(d,d);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(active || this == save ? MINT : WHITE);
            if (this == save) {
                c.drawCircle(0,0,15,p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(0,0,11,p);
            } else if (this == rotate) {
                c.drawArc(-11,-9,11,13,-90,290,false,p);
                c.drawLines(ARROW,p);
            } else if (this == mirror) {
                c.drawLine(0,-12,0,12,p);
                c.drawLines(MIRROR,p);
                c.scale(-1,1);
                c.drawLines(MIRROR,p);
            } else if (active) {
                c.drawLines(PLAY,p);
            } else {
                p.setStrokeWidth(4);
                c.drawLines(PAUSE,p);
            }
            c.restore();
        }
    }

    private class ProbeArt extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path cord = new Path();
        ProbeArt() {
            super(host);
            cord.moveTo(-26,0);
            cord.cubicTo(-84,0,-70,53,-23,53);
            cord.cubicTo(16,53,21,76,15,85);
        }
        @Override protected void onDraw(Canvas c) {
            c.translate(getWidth()/2f,getHeight()*.44f);
            float scale = getWidth()/196f;
            c.scale(scale,scale);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1);
            p.setColor(0xff203745);
            for (int r = 43; r <= 63; r += 10) c.drawCircle(0,0,r,p);
            c.rotate(-32);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(7);
            p.setColor(0xff63869a);
            c.drawPath(cord,p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(PANEL);
            c.drawRoundRect(-32,-12,32,12,6,6,p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2);
            p.setColor(MUTED);
            c.drawRoundRect(-32,-12,32,12,6,6,p);
            for (int x = -24; x < -8; x += 5) c.drawLine(x,-10,x,10,p);
            p.setColor(MINT);
            c.drawLine(21,-10,21,10,p);
            c.drawLines(BEAMS,p);
        }
    }
}
