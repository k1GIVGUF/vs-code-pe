package com.vscodemobile;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/** 接收系统「固定快捷方式」请求的回调：仅在桌面确认后给出轻提示。 */
public class ShortcutPinReceiver extends BroadcastReceiver {
    public static final String ACTION_PIN_RESULT = "com.vscodemobile.action.PIN_RESULT";

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            String label = intent == null ? null : intent.getStringExtra("label");
            boolean ok = getResultCode() == android.app.Activity.RESULT_OK;
            if (ok && label != null) {
                Toast.makeText(context.getApplicationContext(), "已固定到桌面：" + label, Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable ignored) {
        }
    }
}
