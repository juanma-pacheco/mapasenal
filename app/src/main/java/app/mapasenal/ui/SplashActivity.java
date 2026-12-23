package app.mapasenal.ui;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.mapasenal.R;

/** Pantalla de entrada: logo, nombre y versión durante un momento; un toque la salta. */
public class SplashActivity extends BaseActivity {
    private static final long SHOW_MS = 1400;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean done;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.splash_background));

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        logo.setContentDescription(getString(R.string.app_name));
        center.addView(logo, new LinearLayout.LayoutParams(dp(150), dp(150)));

        TextView name = new TextView(this);
        name.setText(R.string.app_name);
        name.setTextColor(Color.WHITE);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setGravity(Gravity.CENTER_HORIZONTAL);
        name.setPadding(0, dp(22), 0, dp(6));
        center.addView(name);

        TextView tagline = new TextView(this);
        tagline.setText(R.string.splash_tagline);
        tagline.setTextColor(0xCCFFFFFF);
        tagline.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tagline.setGravity(Gravity.CENTER_HORIZONTAL);
        tagline.setPadding(dp(32), 0, dp(32), 0);
        center.addView(tagline);

        root.addView(center, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        TextView version = new TextView(this);
        version.setText(getString(R.string.splash_version, versionName()));
        version.setTextColor(0x99FFFFFF);
        version.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        FrameLayout.LayoutParams vlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        vlp.bottomMargin = dp(40);
        root.addView(version, vlp);
        SystemBars.observe(root, bars -> root.setPadding(bars.left, bars.top, bars.right, bars.bottom));

        root.setOnClickListener(v -> next());
        setContentView(root);

        // Aparece con un leve aumento del logo y fundido del texto
        logo.setScaleX(0.85f);
        logo.setScaleY(0.85f);
        logo.setAlpha(0f);
        logo.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(450).start();
        for (View v : new View[]{name, tagline, version}) {
            v.setAlpha(0f);
            v.animate().alpha(1f).setStartDelay(200).setDuration(450).start();
        }
        handler.postDelayed(this::next, SHOW_MS);
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void next() {
        if (done) return;
        done = true;
        handler.removeCallbacksAndMessages(null);
        startActivity(new Intent(this, MainActivity.class));
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
