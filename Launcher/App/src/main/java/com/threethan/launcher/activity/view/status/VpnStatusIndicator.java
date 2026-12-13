package com.threethan.launcher.activity.view.status;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashSet;
import java.util.Set;

/**
 * Small "VPN" badge for the status pill: a solid rounded box with the letters cut out of it.
 * Only visible while a VPN is connected (and while the user hasn't turned it off in the toolbar
 * settings), or always when used as a preview.
 */
public class VpnStatusIndicator extends View implements StatusAdaptableView {
    private static final float WIDTH_DP = 27;
    private static final float HEIGHT_DP = 15;

    private final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final float density;

    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback callback;

    /** Currently connected VPN networks. Only ever touched on the main thread. */
    private final Set<Network> vpnNetworks = new HashSet<>();
    private boolean allowed = true;
    private boolean preview = false;
    private boolean darkMode = true;

    public VpnStatusIndicator(Context context) {
        this(context, null);
    }

    public VpnStatusIndicator(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public VpnStatusIndicator(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = context.getResources().getDisplayMetrics().density;
        textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(9.5f * density);
        textPaint.setLetterSpacing(0.02f);
        setVisibility(GONE);
        try {
            connectivityManager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        } catch (Exception ignored) {}
    }

    /** Sets whether the user wants to see this icon at all. */
    public void setAllowed(boolean allowed) {
        this.allowed = allowed;
        updateVisibility();
    }

    /** A preview is always shown, whether or not a VPN is connected */
    public void setPreview(boolean preview) {
        this.preview = preview;
        updateVisibility();
    }

    @Override
    public void setDarkMode(boolean darkMode) {
        this.darkMode = darkMode;
        invalidate();
    }

    private void updateVisibility() {
        setVisibility(allowed && (preview || !vpnNetworks.isEmpty()) ? VISIBLE : GONE);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(Math.round(WIDTH_DP * density), Math.round(HEIGHT_DP * density));
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        int fill = darkMode ? 0xFFFFFFFF : 0xFF000000;
        int letters = darkMode ? 0xFF000000 : 0xFFFFFFFF;

        box.set(0, 0, getWidth(), getHeight());
        boxPaint.setColor(fill);
        canvas.drawRoundRect(box, 4 * density, 4 * density, boxPaint);

        textPaint.setColor(letters);
        float baseline = getHeight() / 2f - (textPaint.ascent() + textPaint.descent()) / 2f;
        canvas.drawText("VPN", getWidth() / 2f, baseline, textPaint);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (connectivityManager == null || callback != null || preview) return;

        callback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                post(() -> {
                    vpnNetworks.add(network);
                    updateVisibility();
                });
            }

            @Override
            public void onLost(@NonNull Network network) {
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
        if (!preview) setVisibility(GONE);
    }
}
