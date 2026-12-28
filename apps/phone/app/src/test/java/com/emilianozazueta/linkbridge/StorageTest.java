package com.emilianozazueta.linkbridge;

import android.app.Application;
import android.content.Context;
import com.linkbridge.storage.DeliveryStore;
import org.json.JSONObject;
import org.json.JSONException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class StorageTest {
    @Test public void fullOutboxRejectsNewItemButAllowsUpdates() {
        LinkOutbox outbox = new LinkOutbox(RuntimeEnvironment.getApplication());
        for (int i = 0; i < 100; i++) assertTrue(outbox.enqueue(new LinkItem("id-" + i, "https://example.com/" + i, "Title", i)));
        assertTrue(outbox.full());
        assertFalse(outbox.enqueue(new LinkItem("new", "https://example.com/new", "New", 0)));
        assertEquals("id-0", outbox.all().get(0).id);
        assertTrue(outbox.enqueue(new LinkItem("id-99", "https://example.com/99", "Author, Title", 99)));
        assertEquals(100, outbox.count());
        assertEquals("Author, Title", outbox.all().get(99).title);
        // A new title keeps the link's place in the queue.
        assertTrue(outbox.enqueue(new LinkItem("id-0", "https://example.com/0", "Renamed", 0)));
        assertEquals("id-0", outbox.next().id);
        assertEquals("Renamed", outbox.next().title);
    }
    @Test public void emptyPreferenceIsMutable() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("linkbridge_outbox", 0).edit().putString("items", "").commit();
        assertTrue(new LinkOutbox(context).enqueue(LinkItem.create("https://example.com", "Title")));
    }
    @Test public void journalSurvivesRestartAndCompletesAtomically() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        DeliveryStore store = new DeliveryStore(context);
        String journal = "{\"phase\":\"pending\",\"id\":\"one\",\"url\":\"https://example.com\",\"filePath\":\"/Note/Test.note\",\"page\":0,\"linkIds\":[]}";
        assertTrue(store.begin(journal));
        DeliveryStore reopened = new DeliveryStore(context);
        assertEquals("pending", new JSONObject(reopened.read("one")).getString("phase"));
        assertThrows(JSONException.class, () -> reopened.begin(journal));
        assertTrue(reopened.complete("one"));
        assertTrue(reopened.complete("one"));
        assertEquals("saved", new JSONObject(store.read("one")).getString("phase"));
        assertFalse(store.read("one").contains("filePath"));
        assertEquals("{}", context.getSharedPreferences("linkbridge_receipts", 0).getString("pending_deliveries", ""));
    }
    @Test public void abandonedDeliveryCanStartOverButAReceiptCannot() throws Exception {
        DeliveryStore store = new DeliveryStore(RuntimeEnvironment.getApplication());
        String journal = "{\"phase\":\"pending\",\"id\":\"one\",\"url\":\"https://example.com\",\"filePath\":\"/Note/Test.note\",\"page\":0,\"linkIds\":[]}";
        assertTrue(store.begin(journal));
        assertTrue(store.abandon("one"));
        assertNull(store.read("one"));
        assertTrue(store.abandon("one"));
        assertTrue(store.begin(journal));
        assertTrue(store.complete("one"));
        assertTrue(store.abandon("one"));
        assertEquals("saved", new JSONObject(store.read("one")).getString("phase"));
    }
    @Test public void legacyReceiptsRemainRecognizedAndCorruptionFailsClosed() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("linkbridge_receipts", 0).edit().putString("saved_item_ids", "[\"legacy-id\"]").commit();
        DeliveryStore store = new DeliveryStore(context);
        assertEquals("saved", new JSONObject(store.read("legacy-id")).getString("phase"));
        context.getSharedPreferences("linkbridge_receipts", 0).edit().putString("saved_item_ids", "corrupt").commit();
        assertThrows(JSONException.class, () -> store.read("legacy-id"));
    }
}
