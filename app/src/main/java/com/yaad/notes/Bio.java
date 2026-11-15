package com.yaad.notes;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Fingerprint unlock. The vault key is encrypted with an AES key that lives in the
 * Android Keystore and can only be used after a successful strong-biometric check.
 */
final class Bio {
    interface Cb { void done(boolean ok, String value); }

    private static final String ALIAS = "yaad_bio_key";
    private static final String PREFS = "yaad_bio";

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    @SuppressWarnings("deprecation")
    static boolean available(Context c) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                BiometricManager bm = c.getSystemService(BiometricManager.class);
                return bm != null && bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS;
            } else if (Build.VERSION.SDK_INT == 29) {
                BiometricManager bm = c.getSystemService(BiometricManager.class);
                return bm != null && bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS;
            } else {
                android.hardware.fingerprint.FingerprintManager fm = c.getSystemService(android.hardware.fingerprint.FingerprintManager.class);
                return fm != null && fm.isHardwareDetected() && fm.hasEnrolledFingerprints();
            }
        } catch (Exception e) {
            return false;
        }
    }

    static boolean enrolled(Context c) { return prefs(c).contains("ct"); }

    static void remove(Context c) {
        prefs(c).edit().clear().apply();
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            ks.deleteEntry(ALIAS);
        } catch (Exception ignored) { }
    }

    private static SecretKey createKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS);
        KeyGenParameterSpec.Builder b = new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true);
        if (Build.VERSION.SDK_INT >= 30) b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG);
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(b.build());
        return kg.generateKey();
    }

    private static SecretKey loadKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        return (SecretKey) ks.getKey(ALIAS, null);
    }

    static void enroll(Activity act, String rawB64, Cb cb) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, createKey());
            prompt(act, c, "Set up fingerprint", "Touch the sensor to turn on fingerprint unlock", (ok, err, cipher) -> {
                if (!ok) { cb.done(false, err); return; }
                try {
                    byte[] ct = cipher.doFinal(Base64.decode(rawB64, Base64.NO_WRAP));
                    prefs(act).edit()
                            .putString("ct", Base64.encodeToString(ct, Base64.NO_WRAP))
                            .putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                            .apply();
                    cb.done(true, "ok");
                } catch (Exception e) {
                    cb.done(false, "fail");
                }
            });
        } catch (Exception e) {
            cb.done(false, "fail");
        }
    }

    static void unlock(Activity act, Cb cb) {
        try {
            SharedPreferences p = prefs(act);
            String ct = p.getString("ct", null), iv = p.getString("iv", null);
            SecretKey key = loadKey();
            if (ct == null || iv == null || key == null) { cb.done(false, "none"); return; }
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            try {
                c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            } catch (KeyPermanentlyInvalidatedException e) {
                remove(act);
                cb.done(false, "invalidated");
                return;
            }
            prompt(act, c, "Unlock Yaad", "Use your fingerprint", (ok, err, cipher) -> {
                if (!ok) { cb.done(false, err); return; }
                try {
                    byte[] raw = cipher.doFinal(Base64.decode(ct, Base64.NO_WRAP));
                    cb.done(true, Base64.encodeToString(raw, Base64.NO_WRAP));
                } catch (Exception e) {
                    cb.done(false, "fail");
                }
            });
        } catch (Exception e) {
            cb.done(false, "fail");
        }
    }

    private interface PromptCb { void done(boolean ok, String err, Cipher cipher); }

    private static void prompt(Activity act, Cipher cipher, String title, String subtitle, PromptCb cb) {
        BiometricPrompt.Builder b = new BiometricPrompt.Builder(act)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setNegativeButton("Use PIN", act.getMainExecutor(), (d, w) -> cb.done(false, "cancel", null));
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG);
        b.build().authenticate(new BiometricPrompt.CryptoObject(cipher), new CancellationSignal(), act.getMainExecutor(),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        cb.done(true, null, result.getCryptoObject().getCipher());
                    }

                    @Override
                    public void onAuthenticationError(int code, CharSequence msg) {
                        cb.done(false, code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED ? "cancel" : "fail", null);
                    }
                });
    }
}
