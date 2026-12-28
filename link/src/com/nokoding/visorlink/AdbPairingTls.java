package com.nokoding.visorlink;

import android.net.ssl.SSLSockets;
import android.os.Build;

import com.nokoding.visorlink.adb.PairingClient;

import java.io.IOException;

import javax.net.ssl.SSLSocket;

/**
 * The one Android only call that pairing needs: exporting key material from the finished TLS 1.3 handshake
 * (RFC 5705, what adb pair uses to tie the code to this connection). It is public API from Android 12 (API 31),
 * so phone side pairing needs Android 12 or newer. Connecting to an already paired TV needs only Android 10.
 */
final class AdbPairingTls {
    static final int MIN_SDK = 31;

    private AdbPairingTls() {}

    static boolean available() {
        return Build.VERSION.SDK_INT >= MIN_SDK;
    }

    static byte[] export(SSLSocket socket) throws IOException {
        if (Build.VERSION.SDK_INT < MIN_SDK) throw new IOException("PAIRING NEEDS ANDROID 12 OR NEWER ON THE PHONE");
        if (!SSLSockets.isSupportedSocket(socket)) throw new IOException("THIS PHONE'S TLS CANNOT EXPORT KEY MATERIAL");
        return SSLSockets.exportKeyingMaterial(socket, PairingClient.EXPORT_LABEL, null, PairingClient.EXPORT_SIZE);
    }
}
