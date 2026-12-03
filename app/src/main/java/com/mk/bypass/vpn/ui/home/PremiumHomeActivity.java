package com.mk.bypass.vpn.ui.home;

import android.Manifest;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.mk.bypass.vpn.helper.PreferenceHelper;
import com.mk.bypass.vpn.model.adblocking.AdBlockMethod;
import com.mk.bypass.vpn.vpn.VpnServiceControls;
import com.mk.bypass.vpn.vpn.VpnStatus;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

/** MK VIP premium launcher. User assets are loaded from app/src/main/assets/. */
public class PremiumHomeActivity extends AppCompatActivity {
    private static final int REQUEST_VPN = 901;
    private static final int REQUEST_NOTIFICATIONS = 902;

    private static final String[] SUPPORTED_PACKAGES = {
            "com.dts.freefireth",
            "com.dts.freefiremax",
            "com.garena.game.ffi"
    };
    private static final String[] SUPPORTED_LABELS = {
            "Free Fire",
            "Free Fire MAX",
            "Free Fire India"
    };
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView statusText;
    private Button activateButton;
    private Button stopButton;
    private PremiumMediaPanel mediaPanel;
    private boolean startRequested;
    private boolean selectionDialogShowing;
    private boolean activationPending;
    private boolean activityResumed;
    // Set only after the VPN worker reports RUNNING (after Builder.establish succeeds).
    private boolean vpnActuallyRunning;
    private boolean vpnStatusReceiverRegistered;
    private boolean activationToastPending;
    private boolean stopRequestedByUser;
    private boolean gameLaunchPending;
    private int waitCount;
    private ProgressBar startupProgress;
    private AlertDialog gameDialog;

    private final BroadcastReceiver vpnStatusReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null || !com.mk.bypass.vpn.vpn.VpnService.VPN_UPDATE_STATUS_INTENT.equals(intent.getAction())) return;
            Object value = intent.getSerializableExtra(com.mk.bypass.vpn.vpn.VpnService.VPN_UPDATE_STATUS_EXTRA);
            if (!(value instanceof VpnStatus)) return;
            VpnStatus vpnStatus = (VpnStatus) value;
            if (vpnStatus == VpnStatus.RUNNING) {
                vpnActuallyRunning = true;
                startRequested = false;
                waitCount = 0;
                handler.removeCallbacks(vpnWatcher);
                hideStartupProgress();
                setVpnUi(true);
                // The bottom Toast is shown only when Android confirms the selected game
                // is taking foreground (see onPause), not while the VPN is merely starting.
                if (activationPending && activityResumed) {
                    activationPending = false;
                    showGameSelection();
                }
            } else if (vpnStatus == VpnStatus.RECONNECTING_NETWORK_ERROR ||
                    vpnStatus == VpnStatus.RECONNECTING ||
                    vpnStatus == VpnStatus.WAITING_FOR_NETWORK ||
                    vpnStatus == VpnStatus.STARTING) {
                if (startRequested && statusText != null) {
                    statusText.setText(vpnStatus == VpnStatus.RECONNECTING_NETWORK_ERROR
                            ? "NETWORK ISSUE — RETRYING VPN…" : "CONNECTING BYPASS…");
                    statusText.setTextColor(Color.YELLOW);
                    showStartupProgress();
                }
            } else if (vpnStatus == VpnStatus.STOPPED) {
                vpnActuallyRunning = false;
                activationToastPending = false;
                if (stopRequestedByUser) {
                    stopRequestedByUser = false;
                    showBottomToast("BYPASS DEACTIVATED");
                }
                handler.removeCallbacks(vpnWatcher);
                if (startRequested) {
                    startRequested = false;
                    activationPending = false;
                    hideStartupProgress();
                    setVpnUi(false);
                    statusText.setText("BYPASS CONNECTION FAILED");
                    statusText.setTextColor(0xFFFF5577);
                    Toast.makeText(PremiumHomeActivity.this,
                            "BYPASS could not connect. Check your internet connection and try again.",
                            Toast.LENGTH_LONG).show();
                } else {
                    activationPending = false;
                    setVpnUi(false);
                }
            }
        }
    };

    private final Runnable vpnWatcher = new Runnable() {
        @Override public void run() {
            if (isFinishing() || statusText == null || !startRequested) return;
            if (isVpnTransportActive()) {
                startRequested = false;
                setVpnUi(true);
                showActivationToastIfPending();
                hideStartupProgress();
                if (activationPending && activityResumed) {
                    activationPending = false;
                    showGameSelection();
                }
                return;
            }
            if (++waitCount < 240) {
                if (!statusText.getText().toString().contains("RETRYING")) {
                    statusText.setText("CONNECTING BYPASS…");
                    statusText.setTextColor(Color.YELLOW);
                }
                handler.postDelayed(this, 500);
            } else {
                startRequested = false;
                activationPending = false;
                hideStartupProgress();
                try { VpnServiceControls.stop(PremiumHomeActivity.this); } catch (Exception ignored) { }
                vpnActuallyRunning = false;
                setVpnUi(false);
                statusText.setText("BYPASS CONNECTION FAILED");
                statusText.setTextColor(0xFFFF5577);
                Toast.makeText(PremiumHomeActivity.this,
                        "BYPASS could not connect within 2 minutes. Check your network and try again.",
                        Toast.LENGTH_LONG).show();
            }
        }
    };

    @Override protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.rgb(3, 5, 10));
        getWindow().setNavigationBarColor(Color.rgb(3, 5, 10));
        getWindow().getDecorView().setSystemUiVisibility(0);
        buildScreen();
        if (savedInstanceState != null) {
            startRequested = savedInstanceState.getBoolean("mk_vpn_start_requested", false);
            activationPending = savedInstanceState.getBoolean("mk_activation_pending", false)
                    || savedInstanceState.getBoolean("mk_selection_dialog_showing", false);
        }
        refreshState();
        if (startRequested) {
            waitCount = 0;
            showStartupProgress();
            handler.postDelayed(vpnWatcher, 500);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        if (!vpnStatusReceiverRegistered) {
            IntentFilter filter = new IntentFilter(com.mk.bypass.vpn.vpn.VpnService.VPN_UPDATE_STATUS_INTENT);
            LocalBroadcastManager.getInstance(this).registerReceiver(vpnStatusReceiver, filter);
            vpnStatusReceiverRegistered = true;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (mediaPanel != null) mediaPanel.startVideo();
        refreshState();
        if (activationPending && !startRequested && isVpnTransportActive()) {
            activationPending = false;
            showGameSelection();
        }
    }

    @Override protected void onStop() {
        if (vpnStatusReceiverRegistered) {
            LocalBroadcastManager.getInstance(this).unregisterReceiver(vpnStatusReceiver);
            vpnStatusReceiverRegistered = false;
        }
        super.onStop();
    }

    @Override protected void onPause() {
        activityResumed = false;
        if (mediaPanel != null) mediaPanel.stopVideo();
        super.onPause();
        // Android is handing the foreground to the selected game's launcher.
        if (gameLaunchPending) {
            gameLaunchPending = false;
            showActivationToastIfPending();
        }
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean("mk_vpn_start_requested", startRequested);
        outState.putBoolean("mk_activation_pending", activationPending);
        outState.putBoolean("mk_selection_dialog_showing", selectionDialogShowing);
        super.onSaveInstanceState(outState);
    }

    private void buildScreen() {
        // Fixed-height screen: no ScrollView. The media area takes the remaining space.
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.FILL_VERTICAL);
        page.setPadding(dp(14), dp(4), dp(14), dp(6));
        page.setBackgroundColor(0xFF020308);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(8), dp(5), dp(8), dp(5));
        header.setBackground(panel(0xFF04050C, 0xFFFFD500, 2, 20));
        TextView brand = text("MK VIP", 23, Color.WHITE, true);
        brand.setLetterSpacing(.12f);
        TextView subtitle = text("PREMIUM SHIELD LAUNCHER", 9, 0xFFFFD500, true);
        subtitle.setLetterSpacing(.22f);
        header.addView(brand);
        header.addView(subtitle);
        page.addView(header, new LinearLayout.LayoutParams(-1, dp(58)));

        mediaPanel = new PremiumMediaPanel(this);
        LinearLayout.LayoutParams mediaLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        mediaLp.topMargin = dp(7);
        mediaLp.bottomMargin = dp(7);
        mediaPanel.setMinimumHeight(dp(135));
        page.addView(mediaPanel, mediaLp);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setGravity(Gravity.CENTER_HORIZONTAL);
        controls.setPadding(dp(10), dp(7), dp(10), dp(5));
        controls.setBackground(panel(0xFF040711, 0xFF063B48, 1, 25));
        page.addView(controls, new LinearLayout.LayoutParams(-1, -2));

        TextView target = text("🎮   SUPPORTED GAME LAUNCHER", 15, 0xFFFFE68A, true);
        target.setGravity(Gravity.CENTER);
        target.setSingleLine(true);
        target.setPadding(dp(8), dp(5), dp(8), dp(5));
        target.setBackground(panel(0xFF030812, 0xFFFFD500, 3, 50));
        controls.addView(target, new LinearLayout.LayoutParams(-1, dp(48)));

        statusText = text("BYPASS IS OFF", 12, Color.LTGRAY, true);
        statusText.setGravity(Gravity.CENTER);
        statusText.setPadding(0, dp(5), 0, dp(4));
        controls.addView(statusText, new LinearLayout.LayoutParams(-1, dp(29)));
        startupProgress = new ProgressBar(this);
        startupProgress.setIndeterminate(true);
        startupProgress.setVisibility(View.GONE);
        LinearLayout.LayoutParams progressLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        progressLp.gravity = Gravity.CENTER;
        progressLp.bottomMargin = dp(3);
        controls.addView(startupProgress, progressLp);

        activateButton = button("⚡  ACTIVATE BYPASS  ⚡", 0xFFC90032, 0xFFFFE8A0, 0xFFFFD500);
        activateButton.setTextSize(17);
        LinearLayout.LayoutParams activateLp = new LinearLayout.LayoutParams(-1, dp(60));
        activateLp.topMargin = dp(2);
        controls.addView(activateButton, activateLp);
        activateButton.setOnClickListener(v -> requestAndStartVpn());

        stopButton = button("TERMINATE BYPASS", 0xFF10131D, 0xFFFF668F, 0xFF454B5B);
        stopButton.setTextSize(15);
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(-1, dp(54));
        stopLp.topMargin = dp(8);
        controls.addView(stopButton, stopLp);
        stopButton.setOnClickListener(v -> stopVpnByUser());

        TextView footer = text("MK VIP  /  BYPASS LAUNCHER", 11, 0xFF8290A8, true);
        footer.setGravity(Gravity.CENTER);
        footer.setLetterSpacing(.18f);
        LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(-1, dp(25));
        footerLp.topMargin = dp(3);
        controls.addView(footer, footerLp);
        setContentView(page);
    }

    private void requestAndStartVpn() {
        if (startRequested || selectionDialogShowing) return;
        if (isVpnTransportActive()) {
            setVpnUi(true);
            showGameSelection();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
            return;
        }
        beginVpnPermissionFlow();
    }

    private void beginVpnPermissionFlow() {
        PreferenceHelper.setAbBlockMethod(this, AdBlockMethod.VPN);
        Intent permissionIntent = VpnService.prepare(this);
        if (permissionIntent != null) {
            startActivityForResult(permissionIntent, REQUEST_VPN);
        } else {
            startVpnNow();
        }
    }

    private void startVpnNow() {
        try {
            startRequested = true;
            activationPending = true;
            activationToastPending = true;
            waitCount = 0;
            showStartupProgress();
            stopButton.setEnabled(true);
            stopButton.setAlpha(1f);
            statusText.setText("STARTING BYPASS…");
            statusText.setTextColor(Color.YELLOW);
            if (!VpnServiceControls.start(this)) {
                startRequested = false;
                activationPending = false;
                hideStartupProgress();
                setVpnUi(false);
                statusText.setText("BYPASS START FAILED");
                statusText.setTextColor(0xFFFF5577);
                Toast.makeText(this, "Unable to start VPN service", Toast.LENGTH_LONG).show();
                return;
            }
            handler.removeCallbacks(vpnWatcher);
            handler.postDelayed(vpnWatcher, 500);
        } catch (Exception e) {
            startRequested = false;
            activationPending = false;
            hideStartupProgress();
            setVpnUi(false);
            statusText.setText("BYPASS START FAILED");
            statusText.setTextColor(0xFFFF5577);
            Toast.makeText(this, "BYPASS error: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_NOTIFICATIONS) {
            beginVpnPermissionFlow();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_VPN) {
            if (resultCode == RESULT_OK) {
                startVpnNow();
            } else {
                startRequested = false;
                activationPending = false;
                hideStartupProgress();
                setVpnUi(false);
                statusText.setText("VPN PERMISSION NOT GRANTED");
                statusText.setTextColor(0xFFFF5577);
                Toast.makeText(this, "BYPASS permission is required to activate.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private static final class SupportedGame {
        final String packageName;
        final String label;
        final android.graphics.drawable.Drawable icon;
        SupportedGame(String packageName, String label, android.graphics.drawable.Drawable icon) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
        }
    }

    private List<SupportedGame> findVerifiedInstalledGames() {
        PackageManager pm = getPackageManager();
        List<SupportedGame> games = new ArrayList<>();
        for (int i = 0; i < SUPPORTED_PACKAGES.length; i++) {
            String expectedPackage = SUPPORTED_PACKAGES[i];
            String expectedLabel = SUPPORTED_LABELS[i];
            try {
                ApplicationInfo info = Build.VERSION.SDK_INT >= 33
                        ? pm.getApplicationInfo(expectedPackage, PackageManager.ApplicationInfoFlags.of(0))
                        : pm.getApplicationInfo(expectedPackage, 0);
                String actualPackage = info.packageName;
                CharSequence actualLabelValue = pm.getApplicationLabel(info);
                String actualLabel = actualLabelValue == null ? "" : actualLabelValue.toString();
                if (!expectedPackage.equals(actualPackage) || !expectedLabel.equals(actualLabel)) continue;

                Intent launcherIntent = pm.getLaunchIntentForPackage(expectedPackage);
                if (launcherIntent == null || launcherIntent.getComponent() == null) continue;
                if (!expectedPackage.equals(launcherIntent.getComponent().getPackageName())) continue;

                boolean duplicate = false;
                for (SupportedGame existing : games) {
                    if (existing.packageName.equals(expectedPackage)) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) games.add(new SupportedGame(expectedPackage, expectedLabel, pm.getApplicationIcon(info)));
            } catch (PackageManager.NameNotFoundException | SecurityException ignored) {
                // Not installed or not visible: do not list this candidate.
            }
        }
        return games;
    }

    private void showGameSelection() {
        if (isFinishing() || !activityResumed || selectionDialogShowing) return;
        if (!isVpnTransportActive()) {
            setVpnUi(false);
            Toast.makeText(this, "BYPASS is no longer active. Activate it again.", Toast.LENGTH_LONG).show();
            return;
        }

        List<SupportedGame> games = findVerifiedInstalledGames();
        if (games.isEmpty()) {
            showNoSupportedGameDialog();
            return;
        }

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(16), dp(18), dp(12));
        content.setBackground(panel(0xFF080D18, 0xFFFFD500, 2, 22));

        TextView heading = text("SELECT YOUR GAME", 20, 0xFFFFD95A, true);
        heading.setGravity(Gravity.CENTER);
        heading.setLetterSpacing(.08f);
        content.addView(heading, matchWrap());

        TextView vpnActive = text("●  BYPASS ACTIVE", 12, 0xFF00EBD2, true);
        vpnActive.setGravity(Gravity.CENTER);
        vpnActive.setPadding(0, dp(8), 0, dp(5));
        content.addView(vpnActive, matchWrap());

        TextView description = text("", 13, 0xFFD0D8E8, false);
        description.setGravity(Gravity.CENTER);
        description.setPadding(0, 0, 0, dp(12));
        content.addView(description, matchWrap());

        for (SupportedGame game : games) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(dp(12), dp(9), dp(12), dp(9));
            row.setBackground(panel(0xFF101A2A, 0xFF087B91, 1, 15));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, dp(64));
            rowLp.bottomMargin = dp(8);
            content.addView(row, rowLp);

            ImageView icon = new ImageView(this);
            icon.setImageDrawable(game.icon);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            row.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(42)));

            TextView name = text(game.label, 15, Color.WHITE, true);
            name.setPadding(dp(12), 0, dp(6), 0);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));

            row.setContentDescription(game.label + ". Select game");
            row.setOnClickListener(v -> {
                if (gameDialog != null) gameDialog.dismiss();
                selectionDialogShowing = false;
                launchSelectedGame(game.packageName, game.label);
            });
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(content)
                .setOnCancelListener(d -> selectionDialogShowing = false)
                .create();
        gameDialog = dialog;
        selectionDialogShowing = true;
        dialog.setOnDismissListener(d -> {
            selectionDialogShowing = false;
            if (gameDialog == dialog) gameDialog = null;
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(32), dp(440)), -2);
        }
    }

    private void showNoSupportedGameDialog() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(20), dp(22), dp(18));
        content.setBackground(panel(0xFF080D18, 0xFFFFD500, 2, 22));
        TextView title = text("NO SUPPORTED GAME FOUND", 18, 0xFFFFD95A, true);
        title.setGravity(Gravity.CENTER);
        content.addView(title, matchWrap());
        TextView message = text("Install Free Fire, Free Fire MAX, or Free Fire India to continue.", 14, 0xFFD0D8E8, false);
        message.setGravity(Gravity.CENTER);
        message.setPadding(0, dp(12), 0, dp(16));
        content.addView(message, matchWrap());
        AlertDialog dialog = new AlertDialog.Builder(this).setView(content)
                .setPositiveButton("OK", (d, which) -> d.dismiss()).create();
        gameDialog = dialog;
        selectionDialogShowing = true;
        dialog.setOnDismissListener(d -> {
            selectionDialogShowing = false;
            if (gameDialog == dialog) gameDialog = null;
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(32), dp(440)), -2);
        }
    }

    private void launchSelectedGame(String packageName, String expectedLabel) {
        if (!isVpnTransportActive()) {
            setVpnUi(false);
            Toast.makeText(this, "BYPASS is no longer active. Game was not opened.", Toast.LENGTH_LONG).show();
            return;
        }
        boolean valid = false;
        try {
            ApplicationInfo info = Build.VERSION.SDK_INT >= 33
                    ? getPackageManager().getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
                    : getPackageManager().getApplicationInfo(packageName, 0);
            CharSequence label = getPackageManager().getApplicationLabel(info);
            valid = packageName.equals(info.packageName) && expectedLabel.equals(label == null ? "" : label.toString());
        } catch (PackageManager.NameNotFoundException | SecurityException ignored) { }
        if (!valid || !isWhitelistedGame(packageName, expectedLabel)) {
            Toast.makeText(this, "Selected game is no longer available or failed verification.", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            Intent launchIntent = getPackageManager().getLaunchIntentForPackage(packageName);
            if (launchIntent == null || launchIntent.getComponent() == null ||
                    !packageName.equals(launchIntent.getComponent().getPackageName())) {
                Toast.makeText(this, "The selected game has no launcher activity.", Toast.LENGTH_LONG).show();
                return;
            }
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            gameLaunchPending = true;
            startActivity(launchIntent);
        } catch (Exception e) {
            gameLaunchPending = false;
            Toast.makeText(this, "Unable to open " + expectedLabel + ": " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private boolean isWhitelistedGame(String packageName, String label) {
        for (int i = 0; i < SUPPORTED_PACKAGES.length; i++) {
            if (SUPPORTED_PACKAGES[i].equals(packageName) && SUPPORTED_LABELS[i].equals(label)) return true;
        }
        return false;
    }

    private void showStartupProgress() {
        if (startupProgress != null) startupProgress.setVisibility(View.VISIBLE);
        if (activateButton != null) activateButton.setEnabled(false);
    }

    private void hideStartupProgress() {
        if (startupProgress != null) startupProgress.setVisibility(View.GONE);
        if (activateButton != null) activateButton.setEnabled(true);
    }

    private void stopVpnByUser() {
        activationPending = false;
        activationToastPending = false;
        startRequested = false;
        handler.removeCallbacks(vpnWatcher);
        hideStartupProgress();
        if (gameDialog != null) {
            gameDialog.dismiss();
            gameDialog = null;
        }
        selectionDialogShowing = false;
        try {
            stopRequestedByUser = true;
            VpnServiceControls.stop(this);
            // STOPPED broadcast updates the screen and shows the toast after shutdown.
        } catch (Exception e) {
            stopRequestedByUser = false;
            Toast.makeText(this, "Unable to stop BYPASS: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** Android 12+ displays the app launcher icon beside a standard text Toast. */
    private void showBottomToast(String message) {
        Toast.makeText(getApplicationContext(), message, Toast.LENGTH_SHORT).show();
    }

    private void showActivationToastIfPending() {
        if (!activationToastPending) return;
        activationToastPending = false;
        showBottomToast("BYPASS ACTIVATED");
    }

    private boolean isVpnTransportActive() {
        // The worker broadcasts RUNNING only after VpnService.Builder.establish() succeeds.
        // The platform transport check is retained as a recovery check after Activity recreation.
        if (vpnActuallyRunning) return true;
        if (!PreferenceHelper.getVpnServiceStatus(this).isStarted()) return false;
        ConnectivityManager manager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) return false;
        for (Network network : manager.getAllNetworks()) {
            NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
            if (capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                return true;
            }
        }
        return false;
    }

    private void refreshState() {
        boolean running = isVpnTransportActive();
        if (!running && !PreferenceHelper.getVpnServiceStatus(this).isStarted()) {
            vpnActuallyRunning = false;
        }
        setVpnUi(running);
        if (!running && !startRequested) {
            activationPending = false;
            hideStartupProgress();
        }
    }

    private void setVpnUi(boolean running) {
        if (statusText == null) return;
        if (running) {
            statusText.setText("SHIELD ACTIVE  •  VPN CONNECTED");
            statusText.setTextColor(0xFF00EBD2);
            activateButton.setText("⚡  BYPASS ACTIVATED");
            stopButton.setEnabled(true);
            stopButton.setAlpha(1f);
        } else {
            statusText.setText("BYPASS IS OFF");
            statusText.setTextColor(Color.LTGRAY);
            activateButton.setText("⚡  ACTIVATE BYPASS  ⚡");
            stopButton.setEnabled(false);
            stopButton.setAlpha(.55f);
        }
    }

    private Button button(String label, int fill, int foreground, int stroke) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(foreground);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setAllCaps(false);
        b.setMinHeight(dp(62));
        b.setBackground(panel(fill, stroke, 3, 24));
        return b;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL);
        return t;
    }

    private GradientDrawable panel(int color, int stroke, int strokeWidth, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (strokeWidth > 0) d.setStroke(dp(strokeWidth), stroke);
        return d;
    }

    private LinearLayout.LayoutParams matchWrap() { return new LinearLayout.LayoutParams(-1, -2); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (mediaPanel != null) mediaPanel.releaseVideo();
        super.onDestroy();
    }

    /** Video backdrop + animated multicolour broken-ring logo. */
    private static final class PremiumMediaPanel extends FrameLayout {
        private final TextureView videoView;
        private final RingLogoView ringLogo;
        private MediaPlayer player;
        private Surface surface;
        private boolean surfaceReady;
        private boolean resumed;
        private boolean videoPrepared;
        private int videoWidth;
        private int videoHeight;

        PremiumMediaPanel(Context context) {
            super(context);
            setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF050912, 0xFF080B14, 0xFF020308}));
            setClipToOutline(true);
            GradientDrawable outline = new GradientDrawable();
            outline.setColor(Color.BLACK);
            outline.setCornerRadius(dp(context, 22));
            outline.setStroke(dp(context, 1), 0xFF073C4A);
            setBackground(outline);

            videoView = new TextureView(context);
            addView(videoView, new FrameLayout.LayoutParams(-1, -1));
            videoView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
                    surfaceReady = true;
                    startVideo();
                }
                @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
                    applyVideoTransform(width, height);
                }
                @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                    surfaceReady = false;
                    releaseVideo();
                    return true;
                }
                @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) { }
            });

            View shade = new View(context);
            shade.setBackgroundColor(0x66000610);
            addView(shade, new FrameLayout.LayoutParams(-1, -1));

            ringLogo = new RingLogoView(context);
            FrameLayout.LayoutParams logoLp = new FrameLayout.LayoutParams(dp(context, 150), dp(context, 150), Gravity.CENTER);
            addView(ringLogo, logoLp);
        }

        void startVideo() {
            resumed = true;
            if (!surfaceReady) return;
            if (player != null) {
                if (videoPrepared && !player.isPlaying()) {
                    try { player.start(); } catch (Exception ignored) { }
                }
                return;
            }
            try {
                AssetFileDescriptor afd = getContext().getAssets().openFd("background.mp4");
                player = new MediaPlayer();
                player.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                afd.close();
                surface = new Surface(videoView.getSurfaceTexture());
                player.setSurface(surface);
                player.setLooping(true);
                player.setVolume(0f, 0f);
                player.setOnVideoSizeChangedListener((mp, width, height) -> {
                    videoWidth = width;
                    videoHeight = height;
                    applyVideoTransform(getWidth(), getHeight());
                });
                player.setOnPreparedListener(mp -> {
                    videoPrepared = true;
                    if (resumed) {
                        applyVideoTransform(getWidth(), getHeight());
                        mp.start();
                    }
                });
                player.setOnErrorListener((mp, what, extra) -> {
                    releaseVideo();
                    return true;
                });
                player.prepareAsync();
            } catch (Exception ignored) {
                // No background.mp4 yet: retain the dark premium fallback without crashing.
                releaseVideo();
            }
        }

        void stopVideo() {
            resumed = false;
            if (player != null && player.isPlaying()) {
                try { player.pause(); } catch (Exception ignored) { }
            }
        }

        void releaseVideo() {
            if (player != null) {
                try { player.setOnPreparedListener(null); player.reset(); player.release(); } catch (Exception ignored) { }
                player = null;
            }
            videoPrepared = false;
            if (surface != null) {
                try { surface.release(); } catch (Exception ignored) { }
                surface = null;
            }
        }

        private void applyVideoTransform(int viewWidth, int viewHeight) {
            if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) return;
            float scale = Math.max((float) viewWidth / videoWidth, (float) viewHeight / videoHeight);
            Matrix matrix = new Matrix();
            matrix.setScale(scale, scale, viewWidth / 2f, viewHeight / 2f);
            videoView.setTransform(matrix);
        }

        private static int dp(Context c, int value) {
            return Math.round(value * c.getResources().getDisplayMetrics().density);
        }
    }

    /** Continuous rainbow broken-ring animation with a user-supplied rotating logo. */
    private static final class RingLogoView extends FrameLayout {
        private final RingPainter ringPainter;
        private final ImageView logo;
        private final TextView fallback;
        private ValueAnimator ringAnimator;
        private ValueAnimator logoAnimator;

        RingLogoView(Context context) {
            super(context);
            setClipChildren(false);
            setClipToPadding(false);
            ringPainter = new RingPainter(context);
            addView(ringPainter, new FrameLayout.LayoutParams(-1, -1));

            FrameLayout center = new FrameLayout(context);
            GradientDrawable centerBg = new GradientDrawable();
            centerBg.setColor(0xE6080D18);
            centerBg.setShape(GradientDrawable.OVAL);
            centerBg.setStroke(dp(context, 2), 0xFF1A5263);
            FrameLayout.LayoutParams centerLp = new FrameLayout.LayoutParams(dp(context, 88), dp(context, 88), Gravity.CENTER);
            addView(center, centerLp);
            logo = new ImageView(context);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            logo.setPadding(dp(context, 9), dp(context, 9), dp(context, 9), dp(context, 9));
            logo.setBackground(centerBg);
            center.addView(logo, new FrameLayout.LayoutParams(-1, -1));
            fallback = new TextView(context);
            fallback.setText("MK");
            fallback.setTextColor(Color.WHITE);
            fallback.setTextSize(23);
            fallback.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            fallback.setGravity(Gravity.CENTER);
            center.addView(fallback, new FrameLayout.LayoutParams(-1, -1));
            try {
                android.graphics.Bitmap bitmap = BitmapFactory.decodeStream(context.getAssets().open("logo.png"));
                if (bitmap != null) {
                    logo.setImageBitmap(bitmap);
                    fallback.setVisibility(GONE);
                }
            } catch (Exception ignored) {
                // No logo.png yet: show MK text until the owner adds the logo asset.
            }
            startAnimations();
        }

        private void startAnimations() {
            ringAnimator = ValueAnimator.ofFloat(0f, 360f);
            ringAnimator.setDuration(5200);
            ringAnimator.setRepeatCount(ValueAnimator.INFINITE);
            ringAnimator.addUpdateListener(a -> {
                ringPainter.setRotationAngle((Float) a.getAnimatedValue());
            });
            ringAnimator.start();
            logoAnimator = ValueAnimator.ofFloat(0f, -360f);
            logoAnimator.setDuration(12000);
            logoAnimator.setRepeatCount(ValueAnimator.INFINITE);
            logoAnimator.addUpdateListener(a -> logo.setRotation((Float) a.getAnimatedValue()));
            logoAnimator.start();
        }

        @Override protected void onDetachedFromWindow() {
            if (ringAnimator != null) ringAnimator.cancel();
            if (logoAnimator != null) logoAnimator.cancel();
            super.onDetachedFromWindow();
        }

        private static int dp(Context c, int value) {
            return Math.round(value * c.getResources().getDisplayMetrics().density);
        }
    }

    private static final class RingPainter extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private final int segments = 30;
        private float rotation;
        private final float density;

        RingPainter(Context context) {
            super(context);
            density = context.getResources().getDisplayMetrics().density;
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }

        void setRotationAngle(float value) { rotation = value; invalidate(); }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float radius = Math.min(getWidth(), getHeight()) * .405f;
            oval.set(cx - radius, cy - radius, cx + radius, cy + radius);
            canvas.save();
            canvas.rotate(rotation, cx, cy);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(4.2f * density);
            paint.setShader(null);
            paint.setShadowLayer(8f * density, 0, 0, 0xAA00DFFF);
            for (int i = 0; i < segments; i++) {
                paint.setColor(Color.HSVToColor(new float[]{(i * 360f / segments + rotation * .7f) % 360f, .92f, 1f}));
                canvas.drawArc(oval, i * 360f / segments + 2f, 7.2f, false, paint);
            }
            paint.clearShadowLayer();
            oval.inset(7f * density, 7f * density);
            paint.setStrokeWidth(1.8f * density);
            for (int i = 0; i < 48; i++) {
                paint.setColor(Color.HSVToColor(new float[]{(360f - i * 7.5f + rotation) % 360f, .85f, 1f}));
                canvas.drawArc(oval, i * 7.5f + 1.5f, 3.8f, false, paint);
            }
            canvas.restore();
        }
    }
}
