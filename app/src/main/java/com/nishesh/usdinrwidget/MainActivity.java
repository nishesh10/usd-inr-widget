package com.nishesh.usdinrwidget;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView t = new TextView(this);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        t.setPadding(pad, pad, pad, pad);
        t.setTextSize(18);
        t.setText("USD/INR Widget is installed.\n\n"
                + "To add it to your home screen:\n"
                + "1. Long-press an empty area of the home screen\n"
                + "2. Tap Widgets\n"
                + "3. Find \"USD INR Widget\" and drag it onto the screen\n\n"
                + "Tap the widget any time to refresh the rate. "
                + "It also refreshes automatically about every 15-30 minutes.");
        setContentView(t);
    }
}
