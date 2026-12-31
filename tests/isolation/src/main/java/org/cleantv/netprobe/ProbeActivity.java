package org.cleantv.netprobe;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.TextView;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Standalone emulator test. No destination, port or payload can be supplied by an intent. */
public final class ProbeActivity extends Activity {
    private TextView result;
    private boolean running;
    private boolean emulator;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        emulator = "ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE);
        if (!emulator) {
            finish();
            return;
        }
        result = new TextView(this);
        result.setGravity(Gravity.CENTER);
        result.setTextSize(34);
        result.setFocusable(true);
        result.setOnClickListener(v -> check());
        setContentView(result);
        result.requestFocus();
        check();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        check();
    }

    private void check() {
        if (running || !emulator) return;
        running = true;
        result.setText("");
        new Thread(() -> {
            boolean success = receivedAck();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                String status = success ? "SUCCESS" : "FAILURE";
                result.setTextColor(success ? Color.rgb(100, 245, 188) : Color.rgb(255, 131, 115));
                result.setText(status);
                Log.i("CleanTVProbe", status);
                running = false;
            });
        }).start();
    }

    private static boolean receivedAck() {
        try (Socket client = new Socket()) {
            InetAddress host = InetAddress.getByAddress(new byte[] {10, 0, 2, 2});
            client.connect(new InetSocketAddress(host, 35671), 3200);
            client.setSoTimeout(1600);
            return client.getInputStream().read() == 1;
        } catch (IOException | SecurityException ignored) {
            return false;
        }
    }
}
