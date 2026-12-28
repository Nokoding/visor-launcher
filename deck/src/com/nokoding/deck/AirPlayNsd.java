package com.nokoding.deck;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;

import java.util.ArrayList;
import java.util.Map;

/** Announces the receiver on the home network (mDNS) through Android's own NsdManager. */
final class AirPlayNsd {
    private final NsdManager manager;
    private final AirPlayVideo.Log log;
    private final ArrayList<NsdManager.RegistrationListener> live = new ArrayList<>();

    AirPlayNsd(Context c, AirPlayVideo.Log log) {
        manager = (NsdManager) c.getSystemService(Context.NSD_SERVICE);
        this.log = log;
    }

    void register(String serviceName, String type, int port, Map<String, String> txt) {
        if (manager == null) return;
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName(serviceName);
        info.setServiceType(type);
        info.setPort(port);
        for (Map.Entry<String, String> e : txt.entrySet()) info.setAttribute(e.getKey(), e.getValue());
        NsdManager.RegistrationListener l = new NsdManager.RegistrationListener() {
            @Override
            public void onServiceRegistered(NsdServiceInfo s) {
                log.line("announced " + type + " as " + s.getServiceName());
            }

            @Override
            public void onRegistrationFailed(NsdServiceInfo s, int error) {
                log.line("could not announce " + type + " (error " + error + ")");
            }

            @Override
            public void onServiceUnregistered(NsdServiceInfo s) {
            }

            @Override
            public void onUnregistrationFailed(NsdServiceInfo s, int error) {
            }
        };
        try {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, l);
            live.add(l);
        } catch (Throwable t) {
            log.line("could not announce " + type + ": " + t.getClass().getSimpleName());
        }
    }

    void unregisterAll() {
        for (NsdManager.RegistrationListener l : live) {
            try {
                manager.unregisterService(l);
            } catch (Throwable ignored) {
                // it never registered
            }
        }
        live.clear();
    }
}
