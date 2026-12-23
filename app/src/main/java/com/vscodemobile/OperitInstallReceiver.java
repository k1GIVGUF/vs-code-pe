package com.vscodemobile;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** 接收系统 PackageInstaller 的安装回调。 */
public class OperitInstallReceiver extends BroadcastReceiver {
    public static final String EXTRA_AUTO_OPEN = "auto_open";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        int sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
        int autoOpen = intent.getIntExtra(EXTRA_AUTO_OPEN, 0);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            try {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(confirm);
                }
            } catch (Throwable ignored) {
            }
            return;
        }
        OperitLauncher.onInstallStatus(context, status, sessionId, -1);
    }
}