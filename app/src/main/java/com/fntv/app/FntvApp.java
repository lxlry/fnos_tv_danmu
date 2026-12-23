package com.fntv.app;

import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Bundle;

import androidx.multidex.MultiDexApplication;

import com.fntv.app.api.FnApiManager;

/** 待机回到前台、或网络重新可用时，丢掉可能已经失效的空闲连接。 */
public class FntvApp extends MultiDexApplication {
    private int startedActivities;
    private boolean networkWatchReady;

    @Override
    public void onCreate() {
        super.onCreate();
        watchNetwork();
        registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity activity, Bundle savedInstanceState) {}
            @Override public void onActivityStarted(Activity activity) {
                if (startedActivities == 0) {
                    FnApiManager.getInstance().evictIdleConnections();
                }
                startedActivities++;
            }
            @Override public void onActivityResumed(Activity activity) {}
            @Override public void onActivityPaused(Activity activity) {}
            @Override public void onActivityStopped(Activity activity) {
                startedActivities = Math.max(0, startedActivities - 1);
            }
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle outState) {}
            @Override public void onActivityDestroyed(Activity activity) {}
        });
    }

    private void watchNetwork() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try {
                cm.registerNetworkCallback(new NetworkRequest.Builder().build(),
                        new ConnectivityManager.NetworkCallback() {
                            @Override public void onAvailable(Network network) {
                                onNetworkChanged();
                            }

                            @Override public void onLost(Network network) {
                                FnApiManager.getInstance().evictIdleConnections();
                            }
                        });
                return;
            } catch (Exception ignored) {}
        }
        registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                onNetworkChanged();
            }
        }, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
    }

    private void onNetworkChanged() {
        if (!networkWatchReady) {
            networkWatchReady = true;
            return;
        }
        FnApiManager.getInstance().evictIdleConnections();
    }
}
