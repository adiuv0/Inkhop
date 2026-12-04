package com.emilianozazueta.linkbridge;

import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.le.AdvertiseCallback;
import android.content.Intent;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static android.os.Looper.getMainLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
@LooperMode(LooperMode.Mode.PAUSED)
public final class MainActivityTest {
    private ActivityController<MainActivity> controller;
    private MainActivity activity;
    private LinkOutbox outbox;

    @Before public void create() {
        controller = Robolectric.buildActivity(MainActivity.class).create();
        activity = controller.get();
        outbox = new LinkOutbox(activity);
    }
    @After public void destroy() {
        if (controller != null) controller.destroy();
    }
    private Object get(String name) throws Exception {
        Field field = MainActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(activity);
    }
    private Object invoke(String name, Class<?>[] types, Object... args) throws Exception {
        Method method = MainActivity.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(activity, args);
    }
    private LinkItem queue() throws Exception {
        LinkItem item = LinkItem.create("https://open.substack.com/pub/example/p/real-headline?x=%2B#Frag", "");
        assertTrue(outbox.enqueue(item));
        invoke("showItem", new Class<?>[]{LinkItem.class}, item);
        return item;
    }
    private void resolve(LinkItem item, String title, long generation) throws Exception {
        invoke("finishTitleLookup", new Class<?>[]{LinkItem.class, String.class, long.class}, item, title, generation);
    }
    @Test public void fetchedTitlePersistsWithSameIdAndExactUrl() throws Exception {
        LinkItem item = queue();
        resolve(item, "Real headline", (long)get("titleGeneration"));
        assertEquals(item.id, outbox.latest().id);
        assertEquals(item.url, outbox.latest().url);
        assertEquals("Real headline", outbox.latest().title);
        assertEquals(1, outbox.count());
    }
    @Test public void automaticShareAddsAuthorEvenWhenShareAlreadySuppliesTitle() throws Exception {
        LinkItem item = LinkItem.create("https://substack.com/home/post/p-215868474", "Insects Matter More Than People");
        assertTrue(outbox.enqueue(item));
        invoke("showItem", new Class<?>[]{LinkItem.class}, item);
        invoke("finishTitleLookup", new Class<?>[]{LinkItem.class, String.class, long.class, boolean.class},
            item, "Bentham's Bulldog, Insects Matter More Than People", (long)get("titleGeneration"), true);
        assertEquals("Bentham's Bulldog, Insects Matter More Than People", outbox.latest().title);
        assertEquals(item.url, outbox.latest().url);
        assertEquals(item.id, outbox.latest().id);
    }
    @Test public void timeoutUsesSlugAndLateResultCannotOverwriteIt() throws Exception {
        LinkItem item = queue();
        long generation = (long)get("titleGeneration");
        resolve(item, "", generation);
        resolve(item, "Late title", generation);
        assertEquals("real headline", outbox.latest().title);
    }
    @Test public void titleEditsAreNeverOverwrittenOrSentAutomatically() throws Exception {
        LinkItem item = queue();
        ((EditText)get("titleInput")).setText("My label");
        resolve(item, "Fetched title", (long)get("titleGeneration"));
        assertEquals("My label", ((EditText)get("titleInput")).getText().toString());
        assertNull(get("activeItem"));
        assertEquals("open.substack.com", outbox.latest().title);
    }
    @Test public void urlEditsCancelAutomaticSend() throws Exception {
        LinkItem item = queue();
        ((EditText)get("urlInput")).setText("https://other.test/");
        resolve(item, "Fetched title", (long)get("titleGeneration"));
        assertNull(get("activeItem"));
        assertEquals(item.url, outbox.latest().url);
    }
    @Test public void discardPreventsLateLookupFromResurrectingItem() throws Exception {
        LinkItem item = queue();
        long generation = (long)get("titleGeneration");
        invoke("discardLatest", new Class<?>[]{});
        resolve(item, "Late title", generation);
        assertEquals(0, outbox.count());
    }
    @Test public void stopPreventsLateLookupFromStartingBluetooth() throws Exception {
        LinkItem item = queue();
        long generation = (long)get("titleGeneration");
        invoke("stopSending", new Class<?>[]{String.class}, "Stopped");
        resolve(item, "Late title", generation);
        assertNull(get("activeItem"));
        assertEquals(item.title, outbox.latest().title);
    }
    @Test public void staleBluetoothCallbacksDoNotChangeCurrentState() throws Exception {
        long generation = (long)get("transportGeneration");
        AdvertiseCallback advertise = (AdvertiseCallback)invoke("createAdvertiseCallback", new Class<?>[]{long.class}, generation);
        BluetoothGattServerCallback gatt = (BluetoothGattServerCallback)invoke("createGattCallback", new Class<?>[]{long.class}, generation);
        invoke("stopSending", new Class<?>[]{String.class}, "Stopped");
        advertise.onStartFailure(1);
        gatt.onServiceAdded(BluetoothGatt.GATT_FAILURE, new BluetoothGattService(MainActivity.SERVICE_UUID, 0));
        shadowOf(getMainLooper()).idle();
        assertEquals("Stopped", ((TextView)get("status")).getText().toString());
    }
    @Test public void oldSuccessTimerDoesNotCloseANewShare() throws Exception {
        invoke("finishAcknowledgedItem", new Class<?>[]{});
        queue();
        invoke("stopSending", new Class<?>[]{String.class}, "New link");
        shadowOf(getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertFalse(activity.isFinishing());
    }
    @Test public void recreationDoesNotEnqueueTheOriginalShareAgain() throws Exception {
        LinkItem item = queue();
        Intent shared = new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, item.url).putExtra(Intent.EXTRA_SUBJECT, "Headline");
        controller.destroy();
        controller = Robolectric.buildActivity(MainActivity.class, shared).create(new Bundle());
        activity = controller.get();
        assertEquals(1, new LinkOutbox(activity).count());
    }
    @Test public void savedLinkAdvancesToTheNextWaitingLink() throws Exception {
        LinkItem waiting = LinkItem.create("https://example.com/waiting", "Waiting headline");
        assertTrue(outbox.enqueue(waiting));
        // The link that was just confirmed has already left the outbox.
        invoke("finishAcknowledgedItem", new Class<?>[]{});
        assertEquals("Waiting headline", ((EditText)get("titleInput")).getText().toString());
        assertEquals(waiting.url, ((EditText)get("urlInput")).getText().toString());
        String shown = ((TextView)get("status")).getText().toString();
        // It went straight on to sending, which stops here only because the test device is unpaired.
        assertTrue(shown, shown.startsWith("Pair once first"));
        assertEquals(1, outbox.count());
        shadowOf(getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertFalse(activity.isFinishing());
    }
    @Test public void freshShareIsQueuedOnceButRelaunchFromRecentsIsNot() {
        // Turn the online lookup off so the share goes straight to the outbox without network access.
        activity.getPreferences(0).edit().putBoolean("fetch_titles", false).commit();
        controller.destroy();
        Intent shared = new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "https://example.com/shared").putExtra(Intent.EXTRA_SUBJECT, "Shared headline");
        controller = Robolectric.buildActivity(MainActivity.class, shared).create();
        activity = controller.get();
        assertEquals(1, new LinkOutbox(activity).count());
        controller.destroy();
        Intent replayed = new Intent(shared).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY);
        controller = Robolectric.buildActivity(MainActivity.class, replayed).create();
        activity = controller.get();
        assertEquals(1, new LinkOutbox(activity).count());
    }
    @Test public void recreationResumesTheLinkThatWasBeingSent() throws Exception {
        LinkItem item = LinkItem.create("https://example.com/resume", "Resumed headline");
        assertTrue(outbox.enqueue(item));
        assertTrue(outbox.enqueue(LinkItem.create("https://example.com/newer", "Newer headline")));
        Field active = MainActivity.class.getDeclaredField("activeItem");
        active.setAccessible(true);
        active.set(activity, item);
        Bundle saved = new Bundle();
        controller.saveInstanceState(saved);
        assertEquals(item.id, saved.getString("activeItemId"));
        controller.destroy();
        controller = Robolectric.buildActivity(MainActivity.class).create(saved);
        activity = controller.get();
        assertEquals("Resumed headline", ((EditText)get("titleInput")).getText().toString());
        assertTrue(((TextView)get("status")).getText().toString().startsWith("Pair once first"));
        assertEquals(2, new LinkOutbox(activity).count());
    }
    @Test public void sharingPreservesSignificantTrailingUrlPunctuation() {
        for (String suffix : new String[]{"?", "!", ";", ",", "."}) {
            String url = "https://site.test/article?value=ends-in" + suffix;
            assertEquals(url, MainActivity.extractUrl("Headline\n" + url));
        }
    }
}
