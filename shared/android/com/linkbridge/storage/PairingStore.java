package com.linkbridge.storage;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import com.linkbridge.protocol.SecureChannel;

/** Device-local wrapping key; pairing secrets never live as plaintext preferences. */
public final class PairingStore {
    private static final String ALIAS = "linkbridge-pairing-v2";
    private final SharedPreferences preferences;
    public PairingStore(Context context) {
        preferences = context.getSharedPreferences(ALIAS, Context.MODE_PRIVATE);
    }
    public boolean configured() { return preferences.contains("wrapped"); }

    private SecretKey wrappingKey(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(ALIAS)) {
            if (!create) throw new IllegalStateException("Pairing key is unavailable. Pair this device again.");
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
            generator.generateKey();
        }
        return (SecretKey) store.getKey(ALIAS, null);
    }

    public synchronized void save(byte[] secret) throws Exception {
        if (secret.length != 16) throw new IllegalArgumentException("Invalid pairing key");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey(true));
        byte[] wrapped = SecureChannel.join(cipher.getIV(), cipher.doFinal(secret));
        if (!preferences.edit().putString("wrapped", Base64.encodeToString(wrapped, Base64.NO_WRAP)).commit()) {
            throw new IllegalStateException("Could not save pairing. Try again.");
        }
    }

    public synchronized byte[] load() throws Exception {
        if (!configured()) throw new IllegalStateException("Pair the phone and Supernote first.");
        byte[] wrapped = Base64.decode(preferences.getString("wrapped", ""), Base64.NO_WRAP);
        if (wrapped.length != 44) throw new IllegalStateException("Pairing is damaged. Pair this device again.");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey(false), new GCMParameterSpec(128, Arrays.copyOfRange(wrapped, 0, 12)));
        return cipher.doFinal(wrapped, 12, wrapped.length - 12);
    }
}
