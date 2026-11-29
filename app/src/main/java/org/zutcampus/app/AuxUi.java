package org.zutcampus.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.TextView;

final class AuxUi {
    static final int BACKGROUND = 0xfff5f3ee;
    static final int INK = 0xff242a24;
    static final int MUTED = 0xff565f55;
    static final int GREEN = 0xff173d32;

    static void systemBars(View root) {
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
    }

    static TextView text(Context context, String caption, int size, int color) {
        TextView label = new TextView(context);
        label.setText(caption);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    static RippleDrawable action(int background) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(background);
        return new RippleDrawable(ColorStateList.valueOf(0x30ffffff), shape, null);
    }

    static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(BACKGROUND);
        return layout;
    }

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
