package com.emilianozazueta.linkbridge;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelUuid;
import android.text.InputType;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.linkbridge.protocol.SecureChannel;
import com.linkbridge.storage.PairingStore;

public final class MainActivity extends Activity {
    private static final int PERMISSION_REQUEST = 701;
    private static final String STATE_ACTIVE_ITEM_ID = "activeItemId";
    private static final Pattern HTTP_URL = Pattern.compile("https?://\\S+");

    public static final UUID SERVICE_UUID = SecureChannel.SERVICE;
    public static final UUID URL_UUID = SecureChannel.URL_FIRST;
    public static final UUID METADATA_UUID = SecureChannel.METADATA;
    public static final UUID ACK_UUID = SecureChannel.ACK;

    private EditText titleInput;
    private EditText urlInput;
    private TextView status;
    private TextView outboxStatus;
    private BluetoothAdapter adapter;
    private BluetoothGattServer gattServer;
    private BluetoothLeAdvertiser advertiser;
    private LinkOutbox outbox;
    private LinkItem activeItem;
    private LinkItem pendingPermissionItem;
    private CheckBox fetchTitles;
    private final ExecutorService titleExecutor = Executors.newSingleThreadExecutor();
    private Future<?> titleTask;
    private Runnable titleTimeout;
    private long titleGeneration;
    private long transportGeneration;
    private AdvertiseCallback advertiseCallback;
    private PairingStore pairing;
    private byte[] pairingSecret;
    private final Map<String, PeerSession> peers = new HashMap<>();
    // Set while the next queued link is being prepared on a transport that is
    // still open, so a connected Supernote can read it without reconnecting.
    private boolean continueOnOpenTransport;

    private static final class PeerSession {
        final SecureChannel.Handshake handshake = new SecureChannel.Handshake();
        final Map<UUID, byte[]> records = new HashMap<>();
        SecureChannel channel;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        outbox = new LinkOutbox(this);
        pairing = new PairingStore(this);
        buildUi();
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        adapter = manager == null ? null : manager.getAdapter();
        showLatestItem();
        // ACTION_SEND is replayed on recreation and when relaunched from Recents;
        // the durable outbox already owns it, so handle a share only once.
        boolean launchedFromHistory =
            (getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0;
        if (state == null) {
            if (!launchedFromHistory) handleIntent(getIntent());
        } else {
            String activeId = state.getString(STATE_ACTIVE_ITEM_ID);
            LinkItem resumed = activeId == null ? null : outbox.find(activeId);
            if (resumed != null) prepareSending(resumed);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        LinkItem item = activeItem;
        if (item != null) state.putString(STATE_ACTIVE_ITEM_ID, item.id);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void buildUi() {
        int pad = dp(24);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(pad, pad, pad, pad);

        TextView heading = new TextView(this);
        heading.setText("Inkhop");
        heading.setTextSize(30);
        heading.setTextColor(Color.BLACK);
        content.addView(heading);

        TextView explainer = new TextView(this);
        explainer.setText("Share a page here, then open Inkhop in the destination note.");
        explainer.setTextSize(17);
        explainer.setPadding(0, dp(10), 0, dp(16));
        content.addView(explainer);

        titleInput = new EditText(this);
        titleInput.setHint("Article title");
        titleInput.setSingleLine(true);
        content.addView(titleInput, new LinearLayout.LayoutParams(-1, -2));

        urlInput = new EditText(this);
        urlInput.setHint("https://example.com/article");
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setSingleLine(false);
        urlInput.setMinLines(2);
        content.addView(urlInput, new LinearLayout.LayoutParams(-1, -2));

        fetchTitles = new CheckBox(this);
        fetchTitles.setText("Look up author and title online (phone data)");
        fetchTitles.setChecked(getPreferences(MODE_PRIVATE).getBoolean("fetch_titles", true));
        fetchTitles.setOnCheckedChangeListener((button, checked) -> {
            getPreferences(MODE_PRIVATE).edit().putBoolean("fetch_titles", checked).apply();
            if (titleTask != null) stopSending("Title lookup stopped. Tap Send when ready.");
        });
        content.addView(fetchTitles, new LinearLayout.LayoutParams(-1, -2));

        Button start = new Button(this);
        start.setText("Send to Supernote");
        start.setOnClickListener(v -> sendFromFields());
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(-1, -2);
        buttonParams.topMargin = dp(14);
        content.addView(start, buttonParams);

        Button stop = new Button(this);
        stop.setText("Stop for now");
        stop.setOnClickListener(v -> stopSending("Saved in the outbox for later."));
        content.addView(stop, new LinearLayout.LayoutParams(-1, -2));

        Button discard = new Button(this);
        discard.setText("Discard this link");
        discard.setOnClickListener(v -> discardLatest());
        content.addView(discard, new LinearLayout.LayoutParams(-1, -2));

        Button pair = new Button(this);
        pair.setText("Pair a Supernote / show code");
        pair.setOnClickListener(v -> showPairing());
        content.addView(pair, new LinearLayout.LayoutParams(-1, -2));

        status = new TextView(this);
        status.setText("Ready.");
        status.setTextSize(17);
        status.setTextColor(Color.BLACK);
        status.setPadding(0, dp(18), 0, 0);
        content.addView(status);

        outboxStatus = new TextView(this);
        outboxStatus.setTextSize(15);
        outboxStatus.setTextColor(Color.DKGRAY);
        outboxStatus.setPadding(0, dp(8), 0, 0);
        content.addView(outboxStatus);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        setContentView(scroll);
    }

    private void handleIntent(Intent intent) {
        if (!Intent.ACTION_SEND.equals(intent.getAction()) || !"text/plain".equals(intent.getType())) {
            return;
        }
        CharSequence sharedValue = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        String shared = sharedValue == null ? null : sharedValue.toString();
        if (shared == null || shared.trim().isEmpty()) return;

        String url = extractUrl(shared);
        String title = ArticleTitles.fromShare(
            intent.getStringExtra(Intent.EXTRA_SUBJECT),
            intent.getStringExtra(Intent.EXTRA_TITLE), shared, url);
        if (!LinkItem.isHttpUrl(url)) {
            urlInput.setText(url);
            status.setText("The shared text did not contain a complete web address.");
            return;
        }
        if (url.getBytes(StandardCharsets.UTF_8).length > LinkItem.MAX_URL_BYTES) {
            urlInput.setText(url);
            status.setText("This URL is too long for the current Bluetooth format.");
            return;
        }

        LinkItem item = LinkItem.create(url, title);
        if (!outbox.enqueue(item)) {
            status.setText(outbox.full() ? "Outbox full (100 links). Send or discard one first." : "Could not save this link to the phone outbox.");
            return;
        }
        showItem(item);
        updateOutboxStatus();
        prepareSending(item, true);
    }

    static String extractUrl(String text) {
        Matcher matcher = HTTP_URL.matcher(text == null ? "" : text.trim());
        if (!matcher.find()) return text == null ? "" : text.trim();
        // Punctuation can be part of a query or fragment. Never silently rewrite it.
        return matcher.group();
    }

    private void sendFromFields() {
        String url = urlInput.getText().toString().trim();
        if (!LinkItem.isHttpUrl(url)) {
            status.setText("Enter a complete http:// or https:// address.");
            return;
        }
        if (url.getBytes(StandardCharsets.UTF_8).length > LinkItem.MAX_URL_BYTES) {
            status.setText("This URL is too long for the current Bluetooth format.");
            return;
        }
        String cleanedTitle = LinkItem.cleanTitle(titleInput.getText().toString(), url);
        LinkItem latest = outbox.latest();
        LinkItem item = latest != null && latest.url.equals(url) && latest.title.equals(cleanedTitle)
            ? latest
            : LinkItem.create(url, cleanedTitle);
        if (latest == null || !latest.id.equals(item.id)) {
            if (!outbox.enqueue(item)) {
                status.setText(outbox.full() ? "Outbox full (100 links). Send or discard one first." : "Could not save this link to the phone outbox.");
                return;
            }
        }
        updateOutboxStatus();
        prepareSending(item);
    }

    private void prepareSending(LinkItem item) {
        prepareSending(item, false);
    }

    private void prepareSending(LinkItem item, boolean enrichShare) {
        prepareSending(item, enrichShare, false);
    }

    private void prepareSending(LinkItem item, boolean enrichShare, boolean keepTransport) {
        if (keepTransport && gattServer != null) {
            cancelTitleLookup();
            pendingPermissionItem = null;
            activeItem = null;
            continueOnOpenTransport = true;
        } else {
            stopSending(null);
        }
        showItem(item);
        if ((!enrichShare && !ArticleTitles.useful(item.title, item.url).isEmpty()) ||
            !fetchTitles.isChecked() || !ArticleTitleFetcher.canFetch(item.url)) {
            finishTitleLookup(item, "", titleGeneration);
            return;
        }
        long generation = titleGeneration;
        status.setText("Looking up author and title… You can edit the label yourself.");
        titleTimeout = () -> finishTitleLookup(item, "", generation, enrichShare);
        status.postDelayed(titleTimeout, ArticleTitleFetcher.TIMEOUT_MS);
        titleTask = titleExecutor.submit(() -> {
            String title = new ArticleTitleFetcher().fetch(item.url);
            runOnUiThread(() -> finishTitleLookup(item, title, generation, enrichShare));
        });
    }

    private void finishTitleLookup(LinkItem item, String fetched, long generation) {
        finishTitleLookup(item, fetched, generation, false);
    }

    private void finishTitleLookup(LinkItem item, String fetched, long generation, boolean enrichShare) {
        if (generation != titleGeneration || isDestroyed()) return;
        cancelTitleLookup();
        // Never overwrite an edit, resurrect a discarded item, or send stale metadata.
        if (!urlInput.getText().toString().trim().equals(item.url) ||
            !titleInput.getText().toString().equals(item.title)) {
            status.setText("Title or URL edited. Tap Send when ready.");
            return;
        }
        String title = ArticleTitles.useful(item.title, item.url);
        if (enrichShare && !fetched.isEmpty()) title = fetched;
        if (title.isEmpty()) title = fetched.isEmpty() ? ArticleTitles.fallback(item.url) : fetched;
        LinkItem ready = new LinkItem(item.id, item.url, title, item.createdAt);
        if (!outbox.enqueue(ready)) {
            status.setText("Could not save the updated title. The link remains queued.");
            return;
        }
        showItem(ready);
        startSending(ready);
    }

    private void cancelTitleLookup() {
        titleGeneration++;
        if (titleTimeout != null) status.removeCallbacks(titleTimeout);
        titleTimeout = null;
        if (titleTask != null) titleTask.cancel(true);
        titleTask = null;
    }

    private boolean hasBluetoothPermission() {
        return Build.VERSION.SDK_INT < 31 ||
            (checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED &&
             checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED);
    }

    private void startSending(LinkItem item) {
        if (!pairing.configured()) {
            status.setText("Pair once first: tap Pair a Supernote, then enter its code in Inkhop on the Supernote. Your link is queued.");
            return;
        }
        if (continueOnOpenTransport && gattServer != null && pairingSecret != null) {
            continueOnOpenTransport = false;
            activeItem = item;
            status.setText("Sending the next link…");
            // Re-advertise for receivers that disconnect after each link and scan again.
            // A failure here must not drop a receiver that is still connected.
            if (adapter != null && adapter.getBluetoothLeAdvertiser() != null) {
                stopAdvertising();
                startAdvertising(transportGeneration, true);
            }
            return;
        }
        continueOnOpenTransport = false;
        try {
            pairingSecret = pairing.load();
            startBluetoothSending(item);
        } catch (Exception error) {
            stopSending("Could not start secure Bluetooth. Check Bluetooth and pairing. The link remains in the outbox.");
        }
    }

    private void showPairing() {
        stopSending("Pairing setup. The link remains queued.");
        try {
            if (!pairing.configured()) pairing.save(SecureChannel.randomBytes(16));
            TextView code = new TextView(this);
            code.setText("Enter this code once in Inkhop on your Supernote. Keep it private.\n\n" + SecureChannel.formatCode(pairing.load()));
            code.setTextSize(20);
            code.setPadding(dp(24), dp(12), dp(24), dp(12));
            code.setTypeface(android.graphics.Typeface.MONOSPACE);
            AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Pair your Supernote")
                .setView(code).setPositiveButton("Done", (d, which) -> {
                    LinkItem latest = outbox.latest();
                    if (latest != null) prepareSending(latest);
                }).setNeutralButton("Replace code", (d, which) -> new AlertDialog.Builder(this)
                    .setTitle("Replace pairing code?")
                    .setMessage("Previously paired Supernotes will stop connecting until you enter the new code. Queued links will be kept.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Replace", (confirmation, button) -> {
                        try { pairing.save(SecureChannel.randomBytes(16)); showPairing(); }
                        catch (Exception error) { status.setText("Could not replace the pairing code."); }
                    }).show()).create();
            if (dialog.getWindow() != null) dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
            dialog.show();
        } catch (Exception error) {
            status.setText("Could not access the device's secure pairing storage. No link was removed.");
        }
    }

    @android.annotation.SuppressLint("MissingPermission") // Checked below; caller handles revocation races.
    private void startBluetoothSending(LinkItem item) {
        stopBluetoothTransport();
        activeItem = null;
        if (!hasBluetoothPermission()) {
            pendingPermissionItem = item;
            requestPermissions(new String[]{
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            }, PERMISSION_REQUEST);
            return;
        }
        if (adapter == null || !adapter.isEnabled()) {
            status.setText("Turn on Bluetooth, then try again. The link remains in the outbox.");
            return;
        }
        if (!adapter.isMultipleAdvertisementSupported() || adapter.getBluetoothLeAdvertiser() == null) {
            status.setText("This phone cannot advertise the Inkhop Bluetooth service.");
            return;
        }

        activeItem = item;
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        gattServer = manager.openGattServer(this, createGattCallback(transportGeneration));
        if (gattServer == null) {
            activeItem = null;
            status.setText("Could not start Bluetooth. The link remains in the outbox.");
            return;
        }

        BluetoothGattService service = new BluetoothGattService(
            SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY);
        service.addCharacteristic(new BluetoothGattCharacteristic(
            URL_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ));
        service.addCharacteristic(new BluetoothGattCharacteristic(
            METADATA_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ));
        service.addCharacteristic(new BluetoothGattCharacteristic(
            ACK_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE,
            BluetoothGattCharacteristic.PERMISSION_WRITE));
        service.addCharacteristic(new BluetoothGattCharacteristic(SecureChannel.CHALLENGE,
            BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ));
        service.addCharacteristic(new BluetoothGattCharacteristic(SecureChannel.AUTH,
            BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE));
        service.addCharacteristic(new BluetoothGattCharacteristic(SecureChannel.URL_LAST,
            BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ));
        if (!gattServer.addService(service)) {
            stopSending("Could not publish the link. It remains in the outbox.");
            return;
        }
        status.setText("Preparing Bluetooth…");
    }

    private void startAdvertising(long generation) {
        startAdvertising(generation, false);
    }

    /** {@code optional}: a failure leaves the current connections running. */
    private void startAdvertising(long generation, boolean optional) {
        if (generation != transportGeneration) return;
        if (activeItem == null || gattServer == null) return;
        advertiser = adapter.getBluetoothLeAdvertiser();
        if (advertiser == null) {
            if (!optional) stopSending("Bluetooth is unavailable. The link remains queued.");
            return;
        }
        AdvertiseSettings settings = new AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .setTimeout(0)
            .build();
        AdvertiseData data = new AdvertiseData.Builder()
            .addServiceUuid(new ParcelUuid(SERVICE_UUID))
            .setIncludeDeviceName(false)
            .build();
        advertiseCallback = createAdvertiseCallback(generation, optional);
        try {
            AdvertiseData scanResponse = new AdvertiseData.Builder()
                .addServiceData(new ParcelUuid(SERVICE_UUID), SecureChannel.pairingId(pairingSecret)).build();
            advertiser.startAdvertising(settings, data, scanResponse, advertiseCallback);
        } catch (SecurityException error) {
            if (!optional) stopSending("Bluetooth permission is unavailable. The link remains queued.");
        } catch (Exception error) {
            if (!optional) stopSending("Bluetooth became unavailable. The link remains queued.");
        }
    }

    private AdvertiseCallback createAdvertiseCallback(long generation) {
        return createAdvertiseCallback(generation, false);
    }

    private AdvertiseCallback createAdvertiseCallback(long generation, boolean optional) {
        return new AdvertiseCallback() {
            @Override
            public void onStartSuccess(AdvertiseSettings settings) {
                runOnUiThread(() -> {
                    if (generation != transportGeneration || optional) return;
                    status.setText("Ready. Open Inkhop in the destination note.");
                });
            }

            @Override
            public void onStartFailure(int errorCode) {
                runOnUiThread(() -> {
                    if (generation != transportGeneration || optional) return;
                    stopSending("Bluetooth sender failed to start (code " + errorCode + "). The link remains queued.");
                });
            }
        };
    }

    private BluetoothGattServerCallback createGattCallback(long generation) {
        return new BluetoothGattServerCallback() {
            @Override
            public void onServiceAdded(int statusCode, BluetoothGattService service) {
                runOnUiThread(() -> {
                    if (generation != transportGeneration) return;
                    if (statusCode == BluetoothGatt.GATT_SUCCESS && SERVICE_UUID.equals(service.getUuid())) {
                        startAdvertising(generation);
                    } else {
                        stopSending("Could not publish the Bluetooth service. The link remains queued.");
                    }
                });
            }

            @Override
            public void onConnectionStateChange(BluetoothDevice device, int statusCode, int newState) {
                runOnUiThread(() -> {
                    if (generation != transportGeneration) return;
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        status.setText("Authenticating Supernote…");
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED && activeItem != null) {
                        PeerSession ended = peers.remove(device.getAddress());
                        // A receiver that disconnects between links has no session left here.
                        if (ended != null) status.setText("Connection ended before save confirmation. Ready to retry.");
                    }
                });
            }

            @Override
            public void onCharacteristicReadRequest(
                BluetoothDevice device,
                int requestId,
                int offset,
                BluetoothGattCharacteristic characteristic) {
                runOnUiThread(() -> {
                    if (generation != transportGeneration) return;
                    LinkItem item = activeItem;
                    if (gattServer == null) return;
                    if (item == null) {
                        // Always answer, so the Supernote fails fast instead of waiting for its timeout.
                        sendGattResponse(device, requestId, BluetoothGatt.GATT_FAILURE, offset, null);
                        return;
                    }
                    byte[] value;
                    try {
                        String address = device.getAddress();
                        PeerSession peer = peers.get(address);
                        if (SecureChannel.CHALLENGE.equals(characteristic.getUuid())) {
                            if (peer == null) {
                                if (peers.size() >= 4) throw new IllegalStateException("Too many connections");
                                peer = new PeerSession();
                                peers.put(address, peer);
                                PeerSession created = peer;
                                status.postDelayed(() -> {
                                    if (generation == transportGeneration && peers.get(address) == created) {
                                        peers.remove(address);
                                        try { if (gattServer != null) gattServer.cancelConnection(device); }
                                        catch (SecurityException ignored) { }
                                    }
                                }, 60000);
                            }
                            value = peer.handshake.challengeBytes();
                        } else if (peer != null && peer.channel != null && peer.records.containsKey(characteristic.getUuid())) {
                            value = peer.records.get(characteristic.getUuid());
                        } else {
                            sendGattResponse(
                                device, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, offset, null);
                            return;
                        }
                    } catch (Exception error) {
                        sendGattResponse(device, requestId, BluetoothGatt.GATT_FAILURE, offset, null);
                        return;
                    }
                    if (offset < 0 || offset > value.length) {
                        sendGattResponse(device, requestId, BluetoothGatt.GATT_INVALID_OFFSET, offset, null);
                        return;
                    }
                    sendGattResponse(
                        device,
                        requestId,
                        BluetoothGatt.GATT_SUCCESS,
                        offset,
                        Arrays.copyOfRange(value, offset, value.length));
                    status.setText(SecureChannel.CHALLENGE.equals(characteristic.getUuid())
                        ? "Checking the paired Supernote…" : "Sending securely. Waiting for the note to save…");
                });
            }

            @Override
            public void onCharacteristicWriteRequest(
                BluetoothDevice device,
                int requestId,
                BluetoothGattCharacteristic characteristic,
                boolean preparedWrite,
                boolean responseNeeded,
                int offset,
                byte[] value) {
                runOnUiThread(() -> {
                    if (generation != transportGeneration) return;
                    int result = BluetoothGatt.GATT_FAILURE;
                    String acknowledgedId = null;
                    LinkItem item = activeItem;
                    PeerSession peer = null;
                    try { peer = peers.get(device.getAddress()); } catch (SecurityException ignored) { }
                    if (item != null && peer != null && SecureChannel.AUTH.equals(characteristic.getUuid()) && !preparedWrite && offset == 0) {
                        try {
                            peer.channel = peer.handshake.accept(pairingSecret, value);
                            peer.records.put(METADATA_UUID, peer.channel.seal("phone/metadata", item.metadataJson(Math.max(0, outbox.count() - 1)).getBytes(StandardCharsets.UTF_8)));
                            byte[] url = item.url.getBytes(StandardCharsets.UTF_8);
                            int split = Math.min(250, url.length);
                            peer.records.put(URL_UUID, peer.channel.seal("phone/url-0", Arrays.copyOfRange(url, 0, split)));
                            peer.records.put(SecureChannel.URL_LAST, peer.channel.seal("phone/url-1", Arrays.copyOfRange(url, split, url.length)));
                            result = BluetoothGatt.GATT_SUCCESS;
                        } catch (Exception error) {
                            peer.channel = null;
                            peer.records.clear();
                        }
                    } else if (item != null && peer != null && peer.channel != null && ACK_UUID.equals(characteristic.getUuid()) && !preparedWrite && offset == 0) {
                        try {
                            JSONObject ack = new JSONObject(new String(peer.channel.open("supernote/ack", value), StandardCharsets.UTF_8));
                            boolean valid = ack.optInt("v", 0) == LinkItem.PROTOCOL_VERSION &&
                                "saved".equals(ack.optString("status")) &&
                                item.id.equals(ack.optString("id"));
                            if (valid && outbox.remove(item.id)) {
                                result = BluetoothGatt.GATT_SUCCESS;
                                acknowledgedId = item.id;
                            }
                        } catch (Exception ignored) {
                        }
                    } else if (!ACK_UUID.equals(characteristic.getUuid())) {
                        result = BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED;
                    }

                    if (responseNeeded && gattServer != null) {
                        sendGattResponse(device, requestId, result, offset, null);
                    }
                    if (result == BluetoothGatt.GATT_SUCCESS && acknowledgedId != null) {
                        LinkItem next = outbox.latest();
                        if (next != null) {
                            // Keep this connection open. The receiver starts a fresh secure
                            // session for the next link on it instead of reconnecting.
                            continueWithNext(next, device.getAddress());
                        } else {
                            // Stop advertising at once so the Supernote cannot reconnect to
                            // this finished item.
                            stopAdvertising();
                            status.postDelayed(() -> {
                                if (generation == transportGeneration) finishAcknowledgedItem();
                            }, 250);
                        }
                    }
                });
            }
        };
    }

    private void finishAcknowledgedItem() {
        stopBluetoothTransport();
        activeItem = null;
        LinkItem next = outbox.latest();
        updateOutboxStatus();
        if (next == null) {
            status.setText("Saved to the Supernote.");
            long generation = transportGeneration;
            status.postDelayed(() -> {
                if (generation == transportGeneration && outbox.count() == 0) finishAndRemoveTask();
            }, 900);
        } else {
            // Keep going: the Supernote receives every waiting link while Inkhop is open there.
            prepareSending(next);
        }
    }

    /** Moves to the next queued link while the GATT server and its connections stay open. */
    private void continueWithNext(LinkItem next, String address) {
        // The finished session must not be reused: the next link needs a new handshake.
        peers.remove(address);
        activeItem = null;
        updateOutboxStatus();
        prepareSending(next, false, true);
    }

    private void sendGattResponse(BluetoothDevice device, int requestId, int result, int offset, byte[] value) {
        try {
            if (gattServer != null) gattServer.sendResponse(device, requestId, result, offset, value);
        } catch (SecurityException | IllegalStateException error) {
            stopSending("Bluetooth became unavailable. Reopen Inkhop to retry.");
        }
    }

    private void discardLatest() {
        stopSending(null);
        LinkItem latest = outbox.latest();
        if (latest == null) {
            status.setText("The outbox is already empty.");
            return;
        }
        if (activeItem != null && latest.id.equals(activeItem.id)) stopBluetoothTransport();
        if (!outbox.remove(latest.id)) {
            status.setText("Could not update the outbox.");
            return;
        }
        activeItem = null;
        showLatestItem();
        status.setText(outbox.count() == 0 ? "Outbox cleared." : "Link discarded.");
    }

    private void showLatestItem() {
        LinkItem latest = outbox.latest();
        if (latest != null) showItem(latest);
        else {
            titleInput.setText("");
            urlInput.setText("");
        }
        updateOutboxStatus();
    }

    private void showItem(LinkItem item) {
        titleInput.setText(item.title);
        urlInput.setText(item.url);
    }

    private void updateOutboxStatus() {
        int count = outbox.count();
        outboxStatus.setText(count == 0 ? "Outbox empty" : count + (count == 1 ? " link waiting" : " links waiting"));
    }

    private void stopSending(String message) {
        cancelTitleLookup();
        pendingPermissionItem = null;
        stopBluetoothTransport();
        activeItem = null;
        if (message != null && status != null) status.setText(message);
        updateOutboxStatus();
    }

    private void stopAdvertising() {
        // Cancel a pending start too, not just one whose success callback arrived.
        if (advertiser != null && advertiseCallback != null) {
            try {
                advertiser.stopAdvertising(advertiseCallback);
            } catch (SecurityException ignored) {
            } catch (Exception ignored) {
            }
        }
        advertiser = null;
        advertiseCallback = null;
    }

    private void stopBluetoothTransport() {
        transportGeneration++;
        continueOnOpenTransport = false;
        peers.clear();
        stopAdvertising();
        if (gattServer != null) {
            try {
                gattServer.close();
            } catch (SecurityException ignored) {
            } catch (Exception ignored) {
            }
            gattServer = null;
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != PERMISSION_REQUEST) return;
        LinkItem item = pendingPermissionItem;
        pendingPermissionItem = null;
        if (hasBluetoothPermission() && item != null) {
            startSending(item);
        } else {
            status.setText("Nearby devices permission is required. The link remains in the outbox.");
        }
    }

    @Override
    protected void onDestroy() {
        cancelTitleLookup();
        titleExecutor.shutdownNow();
        stopBluetoothTransport();
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
