package com.threethan.launcher.activity.view.status;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.util.AttributeSet;

import androidx.annotation.Nullable;

import java.util.HashSet;
import java.util.Set;

/**
 * Small shield icon for the status pill, which is only visible while a VPN is connected
 * (and while the user hasn't turned it off in the toolbar settings).
 */
public class VpnStatusIndicator extends StatusAdaptableImageView {
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback callback;

    /** Currently connected VPN networks. Only ever touched on the main thread. */
    private final Set<Network> vpnNetworks = new HashSet<>();
    private boolean allowed = true;

    public VpnStatusIndicator(Context context) {
        super(context);
        init();
    }

    public VpnStatusIndicator(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public VpnStatusIndicator(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setVisibility(GONE);
        try {
            connectivityManager = (ConnectivityManager) getContext()
                    .getSystemService(Context.CONNECTIVITY_SERVICE);
        } catch (Exception ignored) {}
    }

    /** Sets whether the user wants to see this icon at all. */
    public void setAllowed(boolean allowed) {
        this.allowed = allowed;
        updateVisibility();
    }

    private void updateVisibility() {
        setVisibility(allowed && !vpnNetworks.isEmpty() ? VISIBLE : GONE);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (connectivityManager == null || callback != null) return;

        callback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                post(() -> {
                    vpnNetworks.add(network);
                    updateVisibility();
                });
            }

            @Override
            public void onLost(Network network) {
                post(() -> {
                    vpnNetworks.remove(network);
                    updateVisibility();
                });
            }
        };

        // VPN networks don't have NOT_VPN, so it has to be removed or the request never matches
        NetworkRequest request = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build();
        try {
            connectivityManager.registerNetworkCallback(request, callback);
        } catch (RuntimeException e) {
            // Missing permission or too many callbacks: just keep the icon hidden
            callback = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (connectivityManager != null && callback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(callback);
            } catch (IllegalArgumentException ignored) {
                // Already unregistered
            }
        }
        callback = null;
        vpnNetworks.clear();
        setVisibility(GONE);
    }
}
